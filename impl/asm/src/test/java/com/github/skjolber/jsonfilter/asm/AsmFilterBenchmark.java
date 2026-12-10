package com.github.skjolber.jsonfilter.asm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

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
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.core.pp.Indent;
import com.github.skjolber.jsonfilter.core.pp.PrettyPrintingJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;

/**
 * The settings of CvePathMaxSizeMaxStringLengthFilterBenchmark (core_remove_whitespace_bytes in benchmark/jmh):
 * the Java filter against the assembly filter, on the same documents, compact as in that benchmark, and also pretty-printed.
 * <br>
 * With max size {@code half}, as in that benchmark, the max size is half the compact document, so the documents are filtered
 * by the max size pass, and both formats give the same output. With {@code fits}, the max size is the document length,
 * so the documents are filtered by the first pass, as most log statements would be.
 */

@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(value = 3, jvmArgsAppend = {"--enable-native-access=ALL-UNNAMED", "-Xms512m", "-Xmx512m"})
public class AsmFilterBenchmark {

	private static final Path CVES = Paths.get("../../benchmark/jmh/src/test/resources/benchmark/cves");

	private static final String[] ANON = new String[] {"/CVE_Items/cve/affects/vendor/vendor_data/vendor_name"};
	private static final String[] PRUNE = new String[] {"/CVE_Items/cve/references", "//version"};

	@Param(value = {"2KB", "8KB", "14KB", "22KB", "30KB", "50KB", "70KB", "100KB", "200KB"})
	private String fileName;

	@Param(value = {"compact", "pretty"})
	private String format;

	@Param(value = {"half", "fits"})
	private String maxSize;

	private byte[] document;

	private PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter java;
	private AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter asm;

	private long fallbacks;

	@Setup
	public void init() throws IOException {
		List<Path> files;
		try (Stream<Path> stream = Files.list(CVES.resolve(fileName))) {
			files = stream.filter(p -> p.toString().endsWith(".json")).toList();
		}
		if(files.size() != 1) {
			throw new IllegalStateException("Expected one file in " + fileName + ", got " + files);
		}
		byte[] compact = Files.readAllBytes(files.get(0));

		if(format.equals("pretty")) {
			document = new PrettyPrintingJsonFilter(Indent.newBuilder().build()).process(compact);
		} else {
			document = compact;
		}
		int maxSize = this.maxSize.equals("half") ? compact.length / 2 : document.length;

		java = new PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(64, maxSize, -1, ANON, PRUNE);
		asm = new AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(64, maxSize, -1, ANON, PRUNE);
		if(!asm.isNative()) {
			throw new IllegalStateException("Native library unavailable", NativeLibrary.getUnavailableCause());
		}
		byte[] expected = java.process(document);
		byte[] actual = asm.process(document);
		if(!Arrays.equals(expected, actual)) {
			throw new IllegalStateException("Different output");
		}
		if(this.maxSize.equals("fits") && expected.length >= document.length) {
			// then the filters would also run the max size pass
			throw new IllegalStateException("Output does not fit");
		}
		fallbacks = AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter.getFallbacks();
	}

	@TearDown
	public void check() {
		if(fallbacks != AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter.getFallbacks()) {
			throw new IllegalStateException("The assembly fell back to Java");
		}
	}

	@Benchmark
	public long java_bytes() {
		// a new output stream per document, like BenchmarkRunner with newBuilder
		ResizableByteArrayOutputStream output = new ResizableByteArrayOutputStream(document.length);
		if(!java.process(document, 0, document.length, output)) {
			throw new IllegalStateException();
		}
		return output.size();
	}

	@Benchmark
	public long asm_bytes() {
		ResizableByteArrayOutputStream output = new ResizableByteArrayOutputStream(document.length);
		if(!asm.process(document, 0, document.length, output)) {
			throw new IllegalStateException();
		}
		return output.size();
	}
}
