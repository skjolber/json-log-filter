package com.github.skjolber.jsonfilter.asm;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.asm.AsmDifferentialTest.AsmFilter;
import com.github.skjolber.jsonfilter.asm.AsmDifferentialTest.JavaFilter;
import com.github.skjolber.jsonfilter.base.AbstractJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterMetrics;

/**
 * Differential fuzz target: the assembly filter against the original Java filter
 * ({@link PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter} in impl/core), for Jazzer (tools/fuzz.sh) and
 * for {@link AsmFuzzInputs} (random inputs, without Jazzer). It does not depend on Jazzer.
 * <br>
 * An input is a {@value #HEADER} byte header, which any byte values decode to a filter configuration (see {@link #decode(byte[])}),
 * followed by the document. Each input:
 * <ul>
 * <li>calls the assembly directly on a copy of the document which ends at an inaccessible page, and on one which starts
 * after one, with the output buffer ending at one: reading or writing beyond the arrays crashes the JVM, where on the
 * Java heap it would go unnoticed.</li>
 * <li>filters the document with both filters, within a larger array and after some output: the result, the output bytes and
 * the metrics must be equal, or an {@link AssertionError} is thrown.</li>
 * </ul>
 * Coverage guidance (Jazzer) comes from the Java code only: the Java filter, which the assembly mostly follows statement by statement.
 * <br>
 * Before each input, it is written to a memory-mapped file which survives a crash, or a hang (a critical downcall which does
 * not return cannot be interrupted): see {@link #previousInFlight(Path)}.
 */

public class AsmFuzzTarget {

	public static final int HEADER = 24;

	public static final String IN_FLIGHT_PROPERTY = "asm.fuzz.inflight";

	static final String[] PATHS = {"/key", "/key1", "/key2", "/key3", "//key", "//key3", "/*", "/*/*", "//a", "//b", "//c", "/a/b", "/a/c", "/a/*/d",
			"/key/*", "/grandparent/parent/child1", "/grandparent/*/child2", "/grandparent/parent/child3", "//child1", "/CVE_Items/cve/references", "//version",
			"/CVE_Items/cve/affects/vendor/vendor_data/vendor_name", "//firstName", "/address/*", "//value", "//name"};

	static final String[] PRUNE_MESSAGES = {AbstractJsonFilter.FILTER_PRUNE_MESSAGE_JSON, "\"x\"", "\"pruned value which is long\"", "null", "\"\""};
	static final String[] ANONYMIZE_MESSAGES = {AbstractJsonFilter.FILTER_ANONYMIZE_JSON, "\"a long anonymize message, longer than most values\"", "\"*\"", "0"};
	static final String[] TRUNCATE_MESSAGES = {AbstractJsonFilter.FILTER_TRUNCATE_MESSAGE, "…+", "", " [truncated ", "\\u2026"};

	/** A filter configuration and a document, decoded from an input. */
	public static final class Case {
		int maxStringLength;
		int maxSize;
		int maxPathMatches;
		boolean forced;
		String[] anonymizes;
		String[] prunes;
		String pruneMessage;
		String anonymizeMessage;
		String truncateMessage;
		/** the document, with bytes before and after it */
		byte[] chars;
		int offset;
		int length;
		/** bytes in the output before the document is written */
		int outputOffset;
		/** for the calls in guarded memory: the output capacity and the bytes already in the output */
		int guardedCapacity;
		int guardedOutputOffset;

		byte[] document() {
			return Arrays.copyOfRange(chars, offset, offset + length);
		}

		String configuration() {
			return maxStringLength + " " + maxSize + " " + maxPathMatches + " " + forced + " " + Arrays.toString(anonymizes) + " " + Arrays.toString(prunes) + " "
					+ pruneMessage + " " + anonymizeMessage + " " + truncateMessage;
		}

		@Override
		public String toString() {
			return "maxStringLength=" + maxStringLength + " maxSize=" + maxSize + " maxPathMatches=" + maxPathMatches + (forced ? " forced" : "") + " anonymize="
					+ Arrays.toString(anonymizes) + " prune=" + Arrays.toString(prunes) + " messages=" + pruneMessage + "," + anonymizeMessage + "," + truncateMessage
					+ " offset=" + offset + " length=" + length + " array=" + chars.length + " outputOffset=" + outputOffset + " guarded capacity="
					+ guardedCapacity + " guarded outputOffset=" + guardedOutputOffset + "\ndocument: " + new String(document(), StandardCharsets.UTF_8);
		}
	}

	/** The two filters of a configuration. */
	private static final class Filters {
		final PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter java;
		final AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter asm;
		final MemorySegment config;
		final RuntimeException failure;

		Filters(Case c) {
			PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter java = null;
			AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter asm = null;
			RuntimeException failure = null;
			try {
				if(c.forced) {
					java = new JavaFilter(true, c.maxStringLength, c.maxSize, c.maxPathMatches, c.anonymizes, c.prunes, c.pruneMessage, c.anonymizeMessage, c.truncateMessage);
					asm = new AsmFilter(true, c.maxStringLength, c.maxSize, c.maxPathMatches, c.anonymizes, c.prunes, c.pruneMessage, c.anonymizeMessage, c.truncateMessage);
				} else {
					// the classes themselves
					java = new PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(c.maxStringLength, c.maxSize, c.maxPathMatches, c.anonymizes, c.prunes, c.pruneMessage,
							c.anonymizeMessage, c.truncateMessage);
					asm = new AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(c.maxStringLength, c.maxSize, c.maxPathMatches, c.anonymizes, c.prunes, c.pruneMessage,
							c.anonymizeMessage, c.truncateMessage);
				}
			} catch(RuntimeException e) {
				failure = e;
			}
			this.java = java;
			this.asm = asm;
			this.failure = failure;
			this.config = asm == null ? null : config(asm);
		}
	}

	/** Counts, to tell whether the inputs reach the assembly. Single threaded. */
	public static final class Statistics {
		long inputs;
		/** a filter constructor threw, with both filters */
		long invalidConfiguration;
		/** the assembly could not take the configuration, so both filters were the Java code */
		long notNative;
		/** both returned false */
		long rejected;
		/** both threw the same error */
		long bothThrew;
		/** the assembly left (a pass of) the document to the Java code */
		long fellBack;
		/** both returned true, and the assembly did not fall back */
		long accepted;
		/** the document was also filtered by the assembly directly, in guarded memory */
		long guarded;

		@Override
		public String toString() {
			return inputs + " inputs: " + accepted + " filtered by the assembly (" + pct(accepted) + "), " + fellBack + " fell back to Java (" + pct(fellBack) + "), "
					+ rejected + " rejected by both (" + pct(rejected) + "), " + notNative + " configurations not native, " + invalidConfiguration
					+ " invalid configurations, " + bothThrew + " threw in both; " + guarded + " also run in guarded memory";
		}

		private String pct(long count) {
			return inputs == 0 ? "-" : String.format("%.1f %%", count * 100.0 / inputs);
		}
	}

	private static Field configField;

	public static final Statistics STATISTICS = new Statistics();

	private static final Map<String, Filters> FILTERS = new LinkedHashMap<>(1024, 0.75f, true) {
		private static final long serialVersionUID = 1L;

		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Filters> eldest) {
			return size() > 512;
		}
	};

	private static MappedByteBuffer inFlight;
	private static GuardedMemory input;
	private static GuardedMemory output;
	private static long nextReport;

	/** Called by Jazzer once, before the first input. */
	public static void fuzzerInitialize() {
		if(!NativeLibrary.isAvailable()) {
			// fuzzing the Java code against itself would find nothing
			throw new IllegalStateException("Native library unavailable", NativeLibrary.getUnavailableCause());
		}
		try {
			Path file = Paths.get(System.getProperty(IN_FLIGHT_PROPERTY, "target/fuzz/inflight"));
			byte[] previous = previousInFlight(file);
			if(previous != null) {
				Path saved = file.resolveSibling("inflight-" + System.currentTimeMillis());
				Files.write(saved, previous);
				System.out.println("The previous run did not finish an input (crash or hang): saved to " + saved);
			}
			openInFlight(file, 16 * 1024 * 1024);
		} catch(IOException e) {
			throw new IllegalStateException(e);
		}
		Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("Fuzz target: " + STATISTICS)));
	}

	/** Called by Jazzer for each input. */
	public static void fuzzerTestOneInput(byte[] data) {
		String difference = check(data);
		if(difference != null) {
			throw new AssertionError(difference + "\n" + decode(data));
		}
	}

	/**
	 * @return a description of how the filters differ, or null
	 */

	public static String check(byte[] data) {
		markInFlight(data);
		try {
			Case c = decode(data);
			Filters filters = filters(c);
			STATISTICS.inputs++;
			report();
			if(filters.failure != null) {
				STATISTICS.invalidConfiguration++;
				return null;
			}
			if(filters.config == null) {
				STATISTICS.notNative++;
				return null;
			}
			guarded(c, filters);
			return difference(c, filters);
		} finally {
			clearInFlight();
		}
	}

	private static void report() {
		if((STATISTICS.inputs & 1023) == 0) {
			long now = System.currentTimeMillis();
			if(now >= nextReport) {
				if(nextReport != 0) {
					System.out.println("Fuzz target: " + STATISTICS);
				}
				nextReport = now + 60_000;
			}
		}
	}

	/** Any bytes give a case. */
	public static Case decode(byte[] data) {
		int[] h = new int[HEADER];
		for(int i = 0; i < HEADER && i < data.length; i++) {
			h[i] = data[i] & 0xFF;
		}
		byte[] document = data.length > HEADER ? Arrays.copyOfRange(data, HEADER, data.length) : new byte[0];
		int n = document.length;

		Case c = new Case();
		c.maxStringLength = h[0] >= 192 ? -1 : h[0] < 128 ? h[0] & 31 : h[0] - 128;
		switch(h[1] >> 6) {
		case 0: c.maxSize = -1; break;
		case 1: c.maxSize = n + (h[2] & 63); break;
		default: c.maxSize = ((h[1] & 63) << 8 | h[2]) % (n + 70);
		}
		c.maxPathMatches = (h[3] & 3) == 0 ? 1 + (h[3] >> 2) % 3 : -1;
		c.forced = (h[4] & 1) != 0;
		c.pruneMessage = PRUNE_MESSAGES[h[5] % PRUNE_MESSAGES.length];
		c.anonymizeMessage = ANONYMIZE_MESSAGES[h[6] % ANONYMIZE_MESSAGES.length];
		c.truncateMessage = TRUNCATE_MESSAGES[h[7] % TRUNCATE_MESSAGES.length];
		c.anonymizes = paths(h, 8, document);
		c.prunes = paths(h, 12, document);

		int before = h[16] % 5;
		int after = (h[16] / 5) % 5;
		c.chars = new byte[before + n + after];
		for(int i = 0; i < before; i++) {
			c.chars[i] = (byte)"[{\" ,\\:".charAt((h[17] + i) % 7);
		}
		System.arraycopy(document, 0, c.chars, before, n);
		for(int i = 0; i < after; i++) {
			c.chars[before + n + i] = (byte)"}]\" ,\\:".charAt((h[17] + i) % 7);
		}
		c.offset = before;
		c.length = n;
		c.outputOffset = h[18] % 3 == 0 ? 0 : h[18] % 18;
		c.guardedCapacity = (h[19] & 3) == 0 ? ((h[20] << 8) | h[21]) % (n + 1) : n + h[20] % 64;
		c.guardedOutputOffset = c.guardedCapacity == 0 ? 0 : h[22] % (Math.min(c.guardedCapacity, 18) + 1);
		return c;
	}

	/** up to three paths: from a list, or a key of the document near a position */
	private static String[] paths(int[] h, int index, byte[] document) {
		int count = h[index] % 4;
		if(count == 0) {
			return null;
		}
		String[] paths = new String[count];
		for(int i = 0; i < count; i++) {
			int p = h[index + 1 + i];
			String key = p >= 128 ? keyOf(document, (p & 31) * document.length / 32) : null;
			if(key != null) {
				switch((p >> 5) & 3) {
				case 1: paths[i] = "/" + key; break;
				case 2: paths[i] = "/*/" + key; break;
				default: paths[i] = "//" + key;
				}
			} else {
				paths[i] = PATHS[p % PATHS.length];
			}
		}
		return paths;
	}

	/** the first key from a position, if it is short and without escapes or path syntax */
	static String keyOf(byte[] document, int start) {
		for(int i = start; i < document.length - 1; i++) {
			if(document[i] == '"' && document[i + 1] == ':') {
				int begin = i - 1;
				while(begin >= 0 && begin > i - 40 && document[begin] != '"') {
					begin--;
				}
				if(begin < 0 || document[begin] != '"' || begin + 1 == i) {
					return null;
				}
				String key = new String(document, begin + 1, i - begin - 1, StandardCharsets.UTF_8);
				for(int k = 0; k < key.length(); k++) {
					char ch = key.charAt(k);
					if(ch == '\\' || ch == '/' || ch == '*' || ch == '"' || ch == '[' || ch == ']' || ch == '.' || ch < 0x20 || ch == '?' || ch == '=' || ch == 0xFFFD) {
						return null;
					}
				}
				return key;
			}
		}
		return null;
	}

	private static Filters filters(Case c) {
		return FILTERS.computeIfAbsent(c.configuration(), k -> new Filters(c));
	}

	/** @return a description of how the two filters differ, or null */
	static String difference(Case c, Filters filters) {
		ResizableByteArrayOutputStream javaOutput = new ResizableByteArrayOutputStream(1 + c.outputOffset * 3);
		ResizableByteArrayOutputStream asmOutput = new ResizableByteArrayOutputStream(1 + c.outputOffset * 3);
		for(int i = 0; i < c.outputOffset; i++) {
			javaOutput.write('x');
			asmOutput.write('x');
		}
		DefaultJsonFilterMetrics javaMetrics = new DefaultJsonFilterMetrics();
		DefaultJsonFilterMetrics asmMetrics = new DefaultJsonFilterMetrics();

		boolean javaResult = false;
		Throwable javaThrown = null;
		try {
			javaResult = filters.java.process(c.chars, c.offset, c.length, javaOutput, javaMetrics);
		} catch(Throwable e) {
			javaThrown = e;
		}
		long fallbacks = AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter.getFallbacks();
		boolean asmResult = false;
		Throwable asmThrown = null;
		try {
			asmResult = filters.asm.process(c.chars, c.offset, c.length, asmOutput, asmMetrics);
		} catch(Throwable e) {
			asmThrown = e;
		}
		boolean fellBack = AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter.getFallbacks() != fallbacks;

		if(javaThrown != null || asmThrown != null) {
			if(javaThrown != null && asmThrown != null && javaThrown.getClass() == asmThrown.getClass()) {
				// a problem of the Java code, which the assembly follows
				STATISTICS.bothThrew++;
				return null;
			}
			return "java " + (javaThrown != null ? "threw " + javaThrown : "returned " + javaResult) + ", asm " + (asmThrown != null ? "threw " + asmThrown : "returned " + asmResult);
		}
		if(javaResult != asmResult) {
			return "result differs: java " + javaResult + ", asm " + asmResult;
		}
		if(fellBack) {
			STATISTICS.fellBack++;
		}
		if(!javaResult) {
			if(!fellBack) {
				STATISTICS.rejected++;
			}
			if(javaOutput.size() != asmOutput.size()) {
				return "output size after failure differs: java " + javaOutput.size() + ", asm " + asmOutput.size();
			}
			return null;
		}
		if(!fellBack) {
			STATISTICS.accepted++;
		}
		byte[] expected = javaOutput.toByteArray();
		byte[] actual = asmOutput.toByteArray();
		if(!Arrays.equals(expected, actual)) {
			return "output differs:\njava: " + new String(expected, StandardCharsets.UTF_8) + "\nasm:  " + new String(actual, StandardCharsets.UTF_8);
		}
		long[] j = {javaMetrics.getPrune(), javaMetrics.getAnonymize(), javaMetrics.getMaxStringLength(), javaMetrics.getMaxSize(), javaMetrics.getInputSize(), javaMetrics.getOutputSize()};
		long[] a = {asmMetrics.getPrune(), asmMetrics.getAnonymize(), asmMetrics.getMaxStringLength(), asmMetrics.getMaxSize(), asmMetrics.getInputSize(), asmMetrics.getOutputSize()};
		if(!Arrays.equals(j, a)) {
			return "metrics differ (prune, anonymize, max string length, max size, input, output): java " + Arrays.toString(j) + ", asm " + Arrays.toString(a);
		}
		return null;
	}

	/**
	 * Both passes of the assembly on the document alone in guarded memory, at the end and at the start, with the state the filter
	 * starts them with. The results are not checked: only that nothing beyond the arrays is read or written.
	 */
	static void guarded(Case c, Filters filters) {
		int n = c.length;
		if(n == 0) {
			return;
		}
		byte[] document = c.document();
		if(AsmFilter.nonStructural(document, 0, n)) {
			return;
		}
		// as the filter: whitespace at the end is not read, whitespace only is left to the Java code
		int limit = n;
		do {
			limit--;
		} while(limit >= 0 && document[limit] <= 0x20);
		if(limit < 0) {
			return;
		}
		limit++;

		if(input == null || input.size() < n || output.size() < c.guardedCapacity) {
			if(input != null) {
				input.close();
				output.close();
			}
			int size = Math.max(n, 64 * 1024) + 64;
			input = new GuardedMemory(size);
			output = new GuardedMemory(size + 64);
		}
		MemorySegment out = output.atEnd(c.guardedCapacity);
		for(MemorySegment in : new MemorySegment[] {input.atEnd(n), input.atStart(n)}) {
			MemorySegment.copy(document, 0, in, JAVA_BYTE, 0, n);

			int[] state = new int[16];
			state[0] = 0;                        // offset
			state[1] = limit;                    // maxReadLimit
			state[8] = c.maxPathMatches;         // path matches
			state[9] = c.guardedOutputOffset;    // output size
			invoke(true, filters.config, in, n, out, c.guardedCapacity, state);

			state = new int[16];
			state[0] = 0;
			state[1] = limit;
			state[2] = filters.asm.getMaxSize(); // maxSizeLimit = offset + maxSize
			state[3] = 0;                        // flush offset = offset
			state[4] = 0;                        // mark = offset
			state[5] = c.guardedOutputOffset;    // written mark = output size
			state[8] = c.maxPathMatches;
			state[9] = c.guardedOutputOffset;
			invoke(false, filters.config, in, n, out, c.guardedCapacity, state);
		}
		STATISTICS.guarded++;
	}

	private static void invoke(boolean fits, MemorySegment config, MemorySegment in, int n, MemorySegment out, int capacity, int[] state) {
		try {
			int status;
			if(fits) {
				status = (int)NativeLibrary.PROCESS_FITS.invokeExact(config, in, (long)n, out, (long)capacity, MemorySegment.ofArray(state));
			} else {
				status = (int)NativeLibrary.PROCESS_MAX_SIZE.invokeExact(config, in, (long)n, out, (long)capacity, MemorySegment.ofArray(state));
			}
			if(status == 0 && (state[9] < 0 || state[9] > capacity)) {
				throw new AssertionError("Output size " + state[9] + " beyond capacity " + capacity);
			}
		} catch(RuntimeException | Error e) {
			throw e;
		} catch(Throwable e) {
			throw new IllegalStateException(e);
		}
	}

	private static MemorySegment config(AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter filter) {
		try {
			if(configField == null) {
				Field field = AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter.class.getDeclaredField("config");
				field.setAccessible(true);
				configField = field;
			}
			return (MemorySegment)configField.get(filter);
		} catch(ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	// the input in flight: a flag, the length and the bytes

	static void openInFlight(Path file, int maxLength) throws IOException {
		Files.createDirectories(file.toAbsolutePath().getParent());
		try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
			inFlight = channel.map(FileChannel.MapMode.READ_WRITE, 0, 8 + (long)maxLength);
		}
		inFlight.putInt(0, 0);
	}

	private static void markInFlight(byte[] data) {
		MappedByteBuffer inFlight = AsmFuzzTarget.inFlight;
		if(inFlight != null && 8 + data.length <= inFlight.capacity()) {
			inFlight.putInt(4, data.length);
			inFlight.put(8, data);
			inFlight.putInt(0, 1);
		}
	}

	private static void clearInFlight() {
		MappedByteBuffer inFlight = AsmFuzzTarget.inFlight;
		if(inFlight != null) {
			inFlight.putInt(0, 0);
		}
	}

	/**
	 * @return the input which was being run when a previous run ended (by a crash or a kill), or null
	 */

	public static byte[] previousInFlight(Path file) throws IOException {
		if(!Files.exists(file) || Files.size(file) < 8) {
			return null;
		}
		try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
			ByteBuffer header = ByteBuffer.allocate(8);
			channel.read(header, 0);
			if(header.getInt(0) != 1) {
				return null;
			}
			ByteBuffer data = ByteBuffer.allocate(header.getInt(4));
			channel.read(data, 8);
			return data.array();
		}
	}
}
