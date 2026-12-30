package com.github.skjolber.jsonfilter.jmh;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
import com.github.skjolber.jsonfilter.core.CompositeMaxSizeJsonFilter;

/**
 * The String API, process(String), with the default max size filter, for large documents of different kinds.
 * The documents are about 200 KB, so they are scanned from the start for the smaller max size, and from the end for the larger.
 */

@State(Scope.Thread)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 3, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(1)
public class ProcessStringMaxSizeFilterBenchmark {

	@Param(value={"cves/200KB","entur/200KB","fda/206KB","shopify/201KB","usgs/200KB"})
	private String fileName;

	@Param(value={"16384","131072"})
	private int maxSize;

	private String document;
	private JsonFilter filter;

	@Setup
	public void init() throws Exception {
		File[] files = new File("./src/test/resources/benchmark/" + fileName).listFiles();
		if(files.length != 1) {
			throw new IllegalStateException("Expected one document");
		}
		document = new String(Files.readAllBytes(files[0].toPath()), StandardCharsets.UTF_8);
		filter = new CompositeMaxSizeJsonFilter(maxSize);

		int length = filter.process(document).length();
		if(length > maxSize || length < maxSize / 2) {
			throw new IllegalStateException("Expected output close to max size, not " + length);
		}
	}

	@Benchmark
	public String composite() {
		return filter.process(document);
	}
}
