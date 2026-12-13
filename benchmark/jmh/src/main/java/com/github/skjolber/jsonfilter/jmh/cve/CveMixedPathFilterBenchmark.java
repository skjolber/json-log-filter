package com.github.skjolber.jsonfilter.jmh.cve;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.core.DefaultJsonLogFilterBuilder;
import com.github.skjolber.jsonfilter.jmh.BenchmarkRunner;

/**
 * Path filters with 1, 5 and 20 keys on documents of all sizes, in one JVM.
 * <br><br>
 * The other benchmarks run one filter on one document size per JVM, so HotSpot compiles the filter for exactly that
 * workload, and a small change to the code can move a result by 10-30 % in either direction. A service runs filters
 * with different numbers of keys on documents of different sizes in the same JVM, so HotSpot sees them all. This
 * benchmark does the same: an operation runs each filter on each document size, a small document as many times as it
 * takes to add up to the size of the largest, so that every size counts about the same.
 */

@State(Scope.Thread)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 3, time = 3, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 3, timeUnit = TimeUnit.SECONDS)
@Fork(1)
public class CveMixedPathFilterBenchmark {

	private static final String[] SIZES = {"2KB", "8KB", "14KB", "22KB", "30KB", "50KB", "70KB", "100KB", "200KB"};
	private static final int LARGEST = 200;

	private static final int[] COUNTS = {1, 5, 20};

	/** Field names, anonymized at any depth. */
	private static final String[] KEYS = {
		"vendor_name", "product_name", "version_value", "url", "refsource",
		"name", "version_affected", "tags", "lang", "value",
		"ID", "ASSIGNER", "cpe23Uri", "vulnerable", "operator",
		"vectorString", "accessVector", "severity", "baseScore", "publishedDate"
	};

	/** Full paths, anonymized. */
	private static final String[] PATHS = {
		"/CVE_Items/cve/affects/vendor/vendor_data/vendor_name",
		"/CVE_Items/cve/affects/vendor/vendor_data/product/product_data/product_name",
		"/CVE_Items/cve/affects/vendor/vendor_data/product/product_data/version/version_data/version_value",
		"/CVE_Items/cve/references/reference_data/url",
		"/CVE_Items/cve/references/reference_data/refsource",
		"/CVE_Items/cve/references/reference_data/name",
		"/CVE_Items/cve/CVE_data_meta/ID",
		"/CVE_Items/cve/CVE_data_meta/ASSIGNER",
		"/CVE_Items/cve/problemtype/problemtype_data/description/value",
		"/CVE_Items/cve/description/description_data/value",
		"/CVE_Items/cve/data_type",
		"/CVE_Items/cve/data_format",
		"/CVE_Items/cve/data_version",
		"/CVE_Items/configurations/nodes/cpe_match/cpe23Uri",
		"/CVE_Items/configurations/nodes/operator",
		"/CVE_Items/impact/baseMetricV2/cvssV2/vectorString",
		"/CVE_Items/impact/baseMetricV2/cvssV2/accessVector",
		"/CVE_Items/impact/baseMetricV2/cvssV2/baseScore",
		"/CVE_Items/impact/baseMetricV2/severity",
		"/CVE_Items/publishedDate"
	};

	/** A filter on the document of one size, and the number of times to run it per operation. */
	private static class Run {
		private final BenchmarkRunner<JsonFilter> runner;
		private final int times;

		private Run(BenchmarkRunner<JsonFilter> runner, int times) {
			this.runner = runner;
			this.times = times;
		}
	}

	private Run[] fullPath;
	private Run[] anyPath;

	@Setup
	public void init() throws Exception {
		List<Run> fullPath = new ArrayList<>();
		List<Run> anyPath = new ArrayList<>();
		for(int count : COUNTS) {
			JsonFilter fullPathFilter = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths(Arrays.copyOf(PATHS, count)).build();
			JsonFilter anyPathFilter = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizeKeys(Arrays.copyOf(KEYS, count)).build();

			for(String size : SIZES) {
				File file = new File("./src/test/resources/benchmark/cves/" + size);
				int times = LARGEST / Integer.parseInt(size.substring(0, size.length() - 2));

				fullPath.add(new Run(new BenchmarkRunner<JsonFilter>(file, true, fullPathFilter, false), times));
				anyPath.add(new Run(new BenchmarkRunner<JsonFilter>(file, true, anyPathFilter, false), times));
			}
		}
		this.fullPath = fullPath.toArray(new Run[0]);
		this.anyPath = anyPath.toArray(new Run[0]);
	}

	private static long bytes(Run[] runs) throws IOException {
		long sum = 0;
		for(Run run : runs) {
			for(int i = 0; i < run.times; i++) {
				sum += run.runner.benchmarkBytes();
			}
		}
		return sum;
	}

	private static long chars(Run[] runs) {
		long sum = 0;
		for(Run run : runs) {
			for(int i = 0; i < run.times; i++) {
				sum += run.runner.benchmarkCharacters();
			}
		}
		return sum;
	}

	@Benchmark
	public long full_path_bytes() throws IOException {
		return bytes(fullPath);
	}

	@Benchmark
	public long full_path_char() {
		return chars(fullPath);
	}

	@Benchmark
	public long any_path_bytes() throws IOException {
		return bytes(anyPath);
	}

	@Benchmark
	public long any_path_char() {
		return chars(anyPath);
	}

	/** Full paths and field names at any depth, so that both kinds of filter share the JVM. */
	@Benchmark
	public long full_and_any_path_bytes() throws IOException {
		return bytes(fullPath) + bytes(anyPath);
	}

	@Benchmark
	public long full_and_any_path_char() {
		return chars(fullPath) + chars(anyPath);
	}
}
