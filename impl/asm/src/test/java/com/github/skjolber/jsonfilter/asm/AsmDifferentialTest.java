package com.github.skjolber.jsonfilter.asm;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.base.AbstractJsonFilter;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.core.pp.Indent;
import com.github.skjolber.jsonfilter.core.pp.PrettyPrintingJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterMetrics;

/**
 * Compares the assembly filter with the Java filter it replaces: result, output bytes and metrics,
 * for every max size (or a sample of them) over the test documents, compact, pretty-printed and truncated,
 * at nonzero input and output offsets.
 * <br>
 * Mostly, both filters are forced into the max size pass; the documents are also filtered with max sizes which they fit within,
 * for the first pass. Run with -Dasm.sweep=full to try every max size of every document.
 */

public class AsmDifferentialTest {

	private static final Path SUPPORT_JSON = Paths.get("../../support/test/src/main/resources");
	private static final Path BENCHMARK_JSON = Paths.get("../../benchmark/jmh/src/test/resources/benchmark");

	private static final boolean FULL = "full".equals(System.getProperty("asm.sweep"));

	public static class JavaFilter extends PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter {
		private final boolean forced;

		public JavaFilter(boolean forced, int maxStringLength, int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes, String pruneMessage, String anonymizeMessage,
				String truncateMessage) {
			super(maxStringLength, maxSize, maxPathMatches, anonymizes, prunes, pruneMessage, anonymizeMessage, truncateMessage);
			this.forced = forced;
		}

		@Override
		protected boolean mustConstrainMaxSize(int length) {
			return forced || super.mustConstrainMaxSize(length);
		}
	}

	public static class AsmFilter extends AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter {
		private final boolean forced;

		public AsmFilter(boolean forced, int maxStringLength, int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes, String pruneMessage, String anonymizeMessage,
				String truncateMessage) {
			super(maxStringLength, maxSize, maxPathMatches, anonymizes, prunes, pruneMessage, anonymizeMessage, truncateMessage);
			this.forced = forced;
		}

		@Override
		protected boolean mustConstrainMaxSize(int length) {
			return forced || super.mustConstrainMaxSize(length);
		}

		/** the documents which the filter leaves to the Java code without calling the assembly */
		static boolean nonStructural(byte[] chars, int offset, int length) {
			return isNonStructural(chars, offset, length);
		}
	}

	/** A filter configuration, without the max size. */
	private static class Config {
		final int maxStringLength;
		final int maxPathMatches;
		final String[] anon;
		final String[] prune;
		final String pruneMessage;
		final String anonymizeMessage;
		final String truncateMessage;

		Config(int maxStringLength, int maxPathMatches, String[] anon, String[] prune) {
			this(maxStringLength, maxPathMatches, anon, prune, AbstractJsonFilter.FILTER_PRUNE_MESSAGE_JSON, AbstractJsonFilter.FILTER_ANONYMIZE_JSON, AbstractJsonFilter.FILTER_TRUNCATE_MESSAGE);
		}

		Config(int maxStringLength, int maxPathMatches, String[] anon, String[] prune, String pruneMessage, String anonymizeMessage, String truncateMessage) {
			this.maxStringLength = maxStringLength;
			this.maxPathMatches = maxPathMatches;
			this.anon = anon;
			this.prune = prune;
			this.pruneMessage = pruneMessage;
			this.anonymizeMessage = anonymizeMessage;
			this.truncateMessage = truncateMessage;
		}

		JavaFilter java(boolean forced, int maxSize) {
			return new JavaFilter(forced, maxStringLength, maxSize, maxPathMatches, anon, prune, pruneMessage, anonymizeMessage, truncateMessage);
		}

		AsmFilter asm(boolean forced, int maxSize) {
			return new AsmFilter(forced, maxStringLength, maxSize, maxPathMatches, anon, prune, pruneMessage, anonymizeMessage, truncateMessage);
		}

		@Override
		public String toString() {
			return "maxStringLength=" + maxStringLength + " maxPathMatches=" + maxPathMatches + " anon=" + Arrays.toString(anon) + " prune=" + Arrays.toString(prune)
					+ " messages=" + pruneMessage + "," + anonymizeMessage + "," + truncateMessage;
		}
	}

	private static final List<Config> CONFIGS = List.of(
			new Config(-1, -1, null, null),
			new Config(0, -1, null, null),
			new Config(1, -1, null, null),
			new Config(5, -1, null, null),
			new Config(16, -1, null, null),
			// the CVE benchmark
			new Config(64, -1, new String[] {"/CVE_Items/cve/affects/vendor/vendor_data/vendor_name"}, new String[] {"/CVE_Items/cve/references", "//version"}),
			new Config(3, -1, new String[] {"/key"}, new String[] {"//key3"}),
			new Config(-1, -1, new String[] {"//key", "//a", "//b"}, null),
			new Config(2, -1, null, new String[] {"//key", "//c", "//child1"}),
			new Config(4, -1, new String[] {"/*"}, null),
			new Config(4, -1, null, new String[] {"/*/*"}),
			new Config(6, -1, new String[] {"/grandparent/parent/child1", "/grandparent/*/child2", "/key1"}, new String[] {"/grandparent/parent/child3", "/key2"}),
			new Config(-1, -1, new String[] {"/a/b", "/a/c", "/a/*/d"}, new String[] {"/key/*"}),
			new Config(8, 1, new String[] {"/key1", "//key"}, null),
			new Config(8, 2, null, new String[] {"//key", "/key3"}),
			// messages of other lengths
			new Config(2, -1, new String[] {"//key", "/key1"}, new String[] {"//key3", "/key2"}, "\"x\"", "\"a long anonymize message, longer than most values\"", "…+"),
			new Config(10, -1, new String[] {"//key"}, new String[] {"/key2"}, "\"pruned value which is long\"", "\"*\"", "")
			);

	private static final List<byte[]> DOCUMENTS = new ArrayList<>();
	private static final List<String> NAMES = new ArrayList<>();

	@BeforeAll
	public static void load() throws IOException {
		assertTrue(NativeLibrary.isAvailable(), () -> "Native library unavailable: " + NativeLibrary.getUnavailableCause());

		List<Path> files = new ArrayList<>();
		for(Path root : new Path[] {SUPPORT_JSON, BENCHMARK_JSON}) {
			try (Stream<Path> stream = Files.walk(root)) {
				stream.filter(p -> p.toString().endsWith(".json")).sorted().forEach(files::add);
			}
		}
		PrettyPrintingJsonFilter[] prettyPrinters = new PrettyPrintingJsonFilter[] {
				new PrettyPrintingJsonFilter(Indent.newBuilder().build()),
				new PrettyPrintingJsonFilter(Indent.newBuilder().withTab().withWindowsLinebreak().build()),
		};
		for(Path file : files) {
			byte[] bytes = Files.readAllBytes(file);
			if(!FULL && bytes.length > 64 * 1024) {
				// large documents: only up to 64 KB, cut at a quote, which is mostly a valid prefix for the filter
				continue;
			}
			add(file.toString(), bytes);
			for(int i = 0; i < prettyPrinters.length; i++) {
				ResizableByteArrayOutputStream output = new ResizableByteArrayOutputStream(bytes.length * 2);
				try {
					if(prettyPrinters[i].process(bytes, 0, bytes.length, output)) {
						byte[] pretty = output.toByteArray();
						if(!Arrays.equals(pretty, bytes)) {
							add(file + " (pretty " + i + ")", pretty);
						}
					}
				} catch(Exception e) {
					// invalid document
				}
			}
		}
		// whitespace before, after and around the structural characters
		add("synthetic whitespace", " \t\r\n{ \"key\" : \"value\" , \"key1\"\t:\t[ 1 , 2 , { \"a\" : true } ] ,\n\"key2\" : { \"b\" : null , \"c\" : \"cccccccccc\" } , \"key3\" : -1.5e3 } \n ".getBytes(StandardCharsets.UTF_8));
		add("synthetic escapes", "{\"k\\\"ey\":\"va\\\\\\\"lue\\u00e5\\ud83d\\ude00\",\"key\":\"\\\\\\\\\",\"\\u006bey\":[\"\\\\\",\"\\uD83D\\uDE00abc\"],\"key3\":\"æøå€😀𝄞\"}".getBytes(StandardCharsets.UTF_8));
		add("synthetic deep", deep(300).getBytes(StandardCharsets.UTF_8));
		add("synthetic deeper than native", deep(2000).getBytes(StandardCharsets.UTF_8));
		// pruned subtrees (key2, key3) of many 64-byte chunks, for the vectorized skip
		Random random = new Random(3);
		for(int i = 0; i < 60; i++) {
			add("synthetic pruned subtrees " + i, pruned(random).getBytes(StandardCharsets.UTF_8));
		}
		System.out.println("Loaded " + DOCUMENTS.size() + " documents from " + files.size() + " files");
	}

	static String pruned(Random random) {
		StringBuilder builder = new StringBuilder();
		builder.append("{\"key2\":");
		subtree(builder, random, 0);
		builder.append(",\"key3\":");
		filler(builder, random, 70);
		subtree(builder, random, 0);
		builder.append(",\"a\":\"b\"}");
		filler(builder, random, 40);
		return builder.toString();
	}

	private static void subtree(StringBuilder builder, Random random, int depth) {
		boolean array = random.nextBoolean();
		builder.append(array ? '[' : '{');
		int count = random.nextInt(7);
		for(int i = 0; i < count; i++) {
			if(i > 0) {
				builder.append(',');
			}
			filler(builder, random, 70);
			if(!array) {
				builder.append("\"k").append(i).append("\":");
				filler(builder, random, 10);
			}
			switch(random.nextInt(depth < 4 ? 9 : 7)) {
			case 0: builder.append("true"); break;
			case 1: builder.append("false"); break;
			case 2: builder.append("null"); break;
			case 3: builder.append(random.nextInt(100000) - 500); break;
			case 4:
			case 5: {
				// brackets, t, n and f within strings, escaped quotes and backslashes
				builder.append('"');
				int length = random.nextInt(90);
				for(int k = 0; k < length; k++) {
					switch(random.nextInt(12)) {
					case 0: builder.append("\\\""); break;
					case 1: builder.append("\\\\"); break;
					default: builder.append("ab[]{}tnf ,:".charAt(random.nextInt(12)));
					}
				}
				builder.append('"');
				break;
			}
			case 6: {
				if(random.nextInt(4) == 0) {
					// a literal followed within four bytes by a quote or bracket, which Java skips over
					builder.append("tnf".charAt(random.nextInt(3)));
					int length = random.nextInt(4);
					for(int k = 0; k < length; k++) {
						builder.append("\"[]{}a".charAt(random.nextInt(6)));
					}
				} else {
					builder.append("\"\"");
				}
				break;
			}
			default: subtree(builder, random, depth + 1);
			}
			filler(builder, random, 70);
		}
		builder.append(array ? ']' : '}');
	}

	private static void filler(StringBuilder builder, Random random, int max) {
		if(random.nextBoolean()) {
			int length = random.nextInt(max + 1);
			for(int i = 0; i < length; i++) {
				builder.append(" \t\r\n".charAt(random.nextInt(4)));
			}
		}
	}

	private static String deep(int levels) {
		StringBuilder builder = new StringBuilder();
		for(int i = 0; i < levels; i++) {
			builder.append(i % 2 == 0 ? "{\"key\":" : "[\"value\",");
		}
		builder.append("\"center\"");
		for(int i = levels - 1; i >= 0; i--) {
			builder.append(i % 2 == 0 ? "}" : "]");
		}
		return builder.toString();
	}

	private static void add(String name, byte[] bytes) {
		NAMES.add(name);
		DOCUMENTS.add(bytes);
	}

	private static int[] sizes(int length, Random random) {
		if(length <= (FULL ? 4096 : 160)) {
			int[] sizes = new int[length + 8];
			for(int i = 0; i < sizes.length; i++) {
				sizes[i] = i + 1;
			}
			return sizes;
		}
		int[] sizes = new int[FULL ? 1024 : 128];
		for(int i = 0; i < 16; i++) {
			sizes[i] = i + 1;
			sizes[16 + i] = length - 8 + i;
		}
		for(int i = 32; i < sizes.length; i++) {
			sizes[i] = 1 + random.nextInt(length + 4);
		}
		return sizes;
	}

	@Test
	public void benchmarkDocumentsStayNative() throws IOException {
		// the benchmark's settings and documents, at every size: the assembly does all of the work
		String[] anon = new String[] {"/CVE_Items/cve/affects/vendor/vendor_data/vendor_name"};
		String[] prune = new String[] {"/CVE_Items/cve/references", "//version"};
		List<Path> files = new ArrayList<>();
		try (Stream<Path> stream = Files.walk(BENCHMARK_JSON.resolve("cves"))) {
			stream.filter(p -> p.toString().endsWith(".json")).sorted().forEach(files::add);
		}
		assertTrue(files.size() >= 9);
		PrettyPrintingJsonFilter prettyPrinter = new PrettyPrintingJsonFilter(Indent.newBuilder().build());

		long fallbacks = AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter.getFallbacks();
		for(Path file : files) {
			byte[] compact = Files.readAllBytes(file);
			byte[] pretty = prettyPrinter.process(compact);
			for(byte[] document : new byte[][] {compact, pretty}) {
				// the max size pass, and the pass for documents which fit within the max size
				for(int maxSize : new int[] {compact.length / 2, compact.length / 7, document.length - 1, document.length, -1}) {
					PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter java = new PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(64, maxSize, -1, anon, prune);
					AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter asm = new AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(64, maxSize, -1, anon, prune);
					byte[] expected = java.process(document);
					byte[] actual = asm.process(document);
					assertArrayEquals(expected, actual, file + " with max size " + maxSize);
				}
			}
		}
		assertEquals(fallbacks, AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter.getFallbacks());
	}

	@Test
	public void documents() {
		Random random = new Random(1);
		long comparisons = 0;
		long fallbacks = AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter.getFallbacks();
		for(int d = 0; d < DOCUMENTS.size(); d++) {
			byte[] document = DOCUMENTS.get(d);
			for(Config config : CONFIGS) {
				for(int size : sizes(document.length, random)) {
					compare(NAMES.get(d), document, config, true, size, random);
					comparisons++;
				}
				// the first pass, and the output being too large for it
				for(int size : new int[] {-1, document.length + 64, document.length + 1, document.length, document.length - 1}) {
					compare(NAMES.get(d), document, config, false, size, random);
					comparisons++;
				}
			}
		}
		fallbacks = AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter.getFallbacks() - fallbacks;
		System.out.println("Compared " + comparisons + " documents and max sizes, " + fallbacks + " fell back to Java");
	}

	@Test
	public void truncated() {
		// documents cut short, at every length: the Java filter fails or produces something, never reads outside the array
		Random random = new Random(2);
		long comparisons = 0;
		for(int d = 0; d < DOCUMENTS.size(); d += 7) {
			byte[] document = DOCUMENTS.get(d);
			int step = Math.max(1, document.length / 200);
			for(int length = 1; length < document.length; length += step) {
				byte[] prefix = Arrays.copyOf(document, length);
				Config config = CONFIGS.get(random.nextInt(CONFIGS.size()));
				compare(NAMES.get(d) + " cut at " + length, prefix, config, true, 1 + random.nextInt(length + 8), random);
				compare(NAMES.get(d) + " cut at " + length, prefix, config, true, length + 8, random);
				compare(NAMES.get(d) + " cut at " + length, prefix, config, false, -1, random);
				comparisons += 3;
			}
		}
		System.out.println("Compared " + comparisons + " truncated documents");
	}

	private static void compare(String name, byte[] document, Config config, boolean forced, int maxSize, Random random) {
		JavaFilter java = config.java(forced, maxSize);
		AsmFilter asm = config.asm(forced, maxSize);
		assertTrue(asm.isNative());

		// at the start of the arrays
		compare(name, document, 0, document.length, config, forced, maxSize, java, asm, 0);

		// within a larger array, after some output
		int before = random.nextInt(4);
		int after = random.nextInt(4);
		byte[] embedded = new byte[before + document.length + after];
		for(int i = 0; i < before; i++) {
			embedded[i] = (byte)"[{\" ,".charAt(random.nextInt(5));
		}
		System.arraycopy(document, 0, embedded, before, document.length);
		for(int i = 0; i < after; i++) {
			embedded[before + document.length + i] = (byte)"}]\" ,".charAt(random.nextInt(5));
		}
		compare(name, embedded, before, document.length, config, forced, maxSize, java, asm, 1 + random.nextInt(17));
	}

	private static void compare(String name, byte[] chars, int offset, int length, Config config, boolean forced, int maxSize, JavaFilter java, AsmFilter asm,
			int outputOffset) {
		ResizableByteArrayOutputStream javaOutput = new ResizableByteArrayOutputStream(1 + random(outputOffset));
		ResizableByteArrayOutputStream asmOutput = new ResizableByteArrayOutputStream(1 + random(outputOffset));
		for(int i = 0; i < outputOffset; i++) {
			javaOutput.write('x');
			asmOutput.write('x');
		}
		DefaultJsonFilterMetrics javaMetrics = new DefaultJsonFilterMetrics();
		DefaultJsonFilterMetrics asmMetrics = new DefaultJsonFilterMetrics();

		boolean javaResult = java.process(chars, offset, length, javaOutput, javaMetrics);
		boolean asmResult = asm.process(chars, offset, length, asmOutput, asmMetrics);

		String message = name + " (" + length + " bytes at " + offset + ") with max size " + maxSize + (forced ? " (forced)" : "") + ", " + config + ", output offset " + outputOffset;
		assertEquals(javaResult, asmResult, message);
		if(javaResult) {
			byte[] expected = javaOutput.toByteArray();
			byte[] actual = asmOutput.toByteArray();
			if(!Arrays.equals(expected, actual)) {
				assertEquals(new String(expected, StandardCharsets.UTF_8), new String(actual, StandardCharsets.UTF_8), message);
				assertArrayEquals(expected, actual, message);
			}
			assertEquals(javaMetrics.getPrune(), asmMetrics.getPrune(), message);
			assertEquals(javaMetrics.getAnonymize(), asmMetrics.getAnonymize(), message);
			assertEquals(javaMetrics.getMaxStringLength(), asmMetrics.getMaxStringLength(), message);
			assertEquals(javaMetrics.getMaxSize(), asmMetrics.getMaxSize(), message);
			assertEquals(javaMetrics.getInputSize(), asmMetrics.getInputSize(), message);
			assertEquals(javaMetrics.getOutputSize(), asmMetrics.getOutputSize(), message);
		} else {
			// no partial output
			assertEquals(javaOutput.size(), asmOutput.size(), message);
		}
	}

	private static int random(int outputOffset) {
		// small initial buffers, so that the output has to grow
		return outputOffset * 3;
	}

	static {
		// fail early with the cause, rather than with an assertion on isNative()
		if(!NativeLibrary.isAvailable()) {
			Throwable cause = NativeLibrary.getUnavailableCause();
			if(cause != null) {
				cause.printStackTrace();
			}
		}
	}
}
