package com.github.skjolber.jsonfilter.jmh.cve;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.core.AnyPathJsonFilter;
import com.github.skjolber.jsonfilter.core.FullPathJsonFilter;
import com.github.skjolber.jsonfilter.core.PathJsonFilter;
import com.github.skjolber.jsonfilter.core.PathMaxStringLengthJsonFilter;
import com.github.skjolber.jsonfilter.jmh.BenchmarkRunner;

/**
 * Path filters which skip most of the document, on the same documents as compact and as pretty-printed. The loops which
 * skip an object or array see each character between the strings, so what they do for whitespace is paid for by compact
 * documents too.
 */

@State(Scope.Thread)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(1)
public class CveSkippedSubtreeBenchmark {

	private static final String[] ANONYMIZE = new String[] {"/CVE_Items/cve/affects/vendor/vendor_data/vendor_name"};
	private static final String[] ANONYMIZE_TWO = new String[] {"/CVE_Items/cve/affects/vendor/vendor_data/vendor_name", "/CVE_Items/cve/CVE_data_meta/ID"};
	private static final String[] PRUNE = new String[] {"//references"};

	@Param(value={"2KB","8KB","14KB","22KB","30KB","50KB","70KB","100KB","200KB"})
	private String fileName;

	@Param(value={"compact","pretty-printed"})
	private String whitespace;

	private BenchmarkRunner<JsonFilter> fullPath;
	private BenchmarkRunner<JsonFilter> twoPaths;
	private BenchmarkRunner<JsonFilter> pathMaxStringLength;
	private BenchmarkRunner<JsonFilter> pruneAnyPath;

	@Setup
	public void init() throws IOException {
		File file = new File("./src/test/resources/benchmark/cves/" + fileName);
		if(whitespace.equals("pretty-printed")) {
			File prettyPrinted = new File("./target/cves-pretty-printed/" + fileName);
			CvePrettyPrintedRemoveWhitespaceBenchmark.prettyPrint(file, prettyPrinted);
			file = prettyPrinted;
		}

		// skips objects which no path can match
		fullPath = new BenchmarkRunner<>(file, true, new FullPathJsonFilter(-1, ANONYMIZE, null), true, false);
		twoPaths = new BenchmarkRunner<>(file, true, new PathJsonFilter(-1, ANONYMIZE_TWO, null), true, false);
		// as above, and truncates the strings within them
		pathMaxStringLength = new BenchmarkRunner<>(file, true, new PathMaxStringLengthJsonFilter(64, -1, ANONYMIZE, null), true, false);
		// skips the pruned arrays
		pruneAnyPath = new BenchmarkRunner<>(file, true, new AnyPathJsonFilter(-1, null, PRUNE), true, false);
	}

	@Benchmark
	public long full_path_char() throws IOException {
		return fullPath.benchmarkCharacters();
	}

	@Benchmark
	public long full_path_bytes() throws IOException {
		return fullPath.benchmarkBytes();
	}

	@Benchmark
	public long two_paths_char() throws IOException {
		return twoPaths.benchmarkCharacters();
	}

	@Benchmark
	public long two_paths_bytes() throws IOException {
		return twoPaths.benchmarkBytes();
	}

	@Benchmark
	public long path_max_string_length_char() throws IOException {
		return pathMaxStringLength.benchmarkCharacters();
	}

	@Benchmark
	public long path_max_string_length_bytes() throws IOException {
		return pathMaxStringLength.benchmarkBytes();
	}

	@Benchmark
	public long prune_any_path_char() throws IOException {
		return pruneAnyPath.benchmarkCharacters();
	}

	@Benchmark
	public long prune_any_path_bytes() throws IOException {
		return pruneAnyPath.benchmarkBytes();
	}
}
