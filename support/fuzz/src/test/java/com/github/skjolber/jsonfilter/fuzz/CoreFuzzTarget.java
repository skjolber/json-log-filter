package com.github.skjolber.jsonfilter.fuzz;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.AbstractJsonFilter;
import com.github.skjolber.jsonfilter.base.AbstractJsonLogFilterBuilder;
import com.github.skjolber.jsonfilter.core.DefaultJsonLogFilterBuilder;
import com.github.skjolber.jsonfilter.core.PathMaxSizeMaxStringLengthJsonFilter;
import com.github.skjolber.jsonfilter.core.pp.Indent;
import com.github.skjolber.jsonfilter.core.pp.PrettyPrintingJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.jackson.JacksonJsonLogFilterBuilder;

/**
 * Differential fuzz target for the core filters, for Jazzer (run-fuzz.sh) and for {@link CoreFuzzInputs} (random inputs, without Jazzer).
 * It does not depend on Jazzer.
 * <br>
 * An input is a {@value #HEADER} byte header, which any bytes decode to a configuration of the builder (see {@link #decode(byte[])}), followed
 * by the document, or by bytes which choose a document ({@link StructuredDocument}). The core filter comes from
 * {@link DefaultJsonLogFilterBuilder}, so that the choice of filter class is fuzzed too. The checks, each counted in {@link #STATISTICS}:
 * <ol>
 * <li>{@code bytes-throws}, {@code chars-throws}, {@code bytes-false-wrote}, {@code chars-false-wrote}: on any input, no exception escapes,
 * and when the filter returns false the output is unaffected (the {@link JsonFilter} contract).</li>
 * <li>On valid JSON only (a single value which Jackson reads), the core filter against itself:
 * <ul>
 * <li>{@code valid-rejected}: the filter returns a result.</li>
 * <li>{@code bytes-chars}: byte[] and char[] input give the same output, if the document and the truncate message are ASCII; otherwise the same
 * tokens, except that strings may be truncated at other points (byte[] input counts bytes, char[] input chars), see {@link #truncationCompatible}.</li>
 * <li>{@code general-class}: the filter class which the builder picks gives the same output as the most general class for the
 * configuration, byte for byte.</li>
 * <li>{@code max-size}: the output with max size follows the rules of the directory tests ({@link MaxSizeRules}), against the output
 * without max size.</li>
 * <li>{@code whitespace}: removing whitespace or not gives the same tokens (without max size).</li>
 * <li>{@code pretty-printed}: the pretty-printed document gives the same tokens as the document (without max size); and the pretty
 * printer keeps the tokens ({@code pretty-printer}).</li>
 * </ul>
 * </li>
 * <li>{@code jackson}: on valid JSON, without max size, the same tokens as the Jackson filter for the configuration, after normalization.</li>
 * </ol>
 * Before a known difference is tolerated, it gets a narrow rule here, which is counted and documented in AGENTS.md.
 */

public class CoreFuzzTarget {

	public static final int HEADER = 24;

	static final String[] PATHS = {"/key", "/key1", "/key2", "/key3", "//key", "//key3", "/*", "/*/*", "//a", "//b", "//c", "/a/b", "/a/c", "/a/*/d",
			"/key/*", "/grandparent/parent/child1", "/grandparent/*/child2", "/grandparent/parent/child3", "//child1", "//version", "//firstName",
			"/address/*", "//value", "//name", "$.key", "$..key", "$.key1", "$..key3", "$.*", "$.a.b", "$..child1", "$.grandparent.parent.child2",
			"/f0/f1", "//f1", "/no/match", "//noMatch"};

	static final String[] PRUNE_MESSAGES = {AbstractJsonFilter.FILTER_PRUNE_MESSAGE_JSON, "\"x\"", "\"pruned value which is long\"", "null", "\"\""};
	static final String[] ANONYMIZE_MESSAGES = {AbstractJsonFilter.FILTER_ANONYMIZE_JSON, "\"a long anonymize message, longer than most values\"", "\"*\"", "0"};
	/** raw (escaped) truncate messages, each with a distinct end, so that the counts which follow them can be masked */
	static final String[] TRUNCATE_MESSAGES = {AbstractJsonFilter.FILTER_TRUNCATE_MESSAGE, "…+", " [truncated "};

	private static final PrettyPrintingJsonFilter PRETTY_PRINTER = new PrettyPrintingJsonFilter(Indent.newBuilder().build());

	/** A configuration and a document, decoded from an input. */
	public static final class Case {
		int maxStringLength;
		int maxSize;
		int maxPathMatches;
		boolean removeWhitespace;
		boolean structured;
		boolean complete;
		List<String> anonymizes;
		List<String> prunes;
		String pruneMessage;
		String anonymizeMessage;
		String truncateMessage;
		/** the document, with bytes before and after it */
		byte[] chars;
		int offset;
		int length;
		/** bytes in the output before the document is written */
		int outputOffset;

		byte[] document() {
			return Arrays.copyOfRange(chars, offset, offset + length);
		}

		String configuration() {
			return maxStringLength + " " + maxSize + " " + maxPathMatches + " " + removeWhitespace + " " + anonymizes + " " + prunes + " " + pruneMessage + " "
					+ anonymizeMessage + " " + truncateMessage;
		}

		@Override
		public String toString() {
			return "maxStringLength=" + maxStringLength + " maxSize=" + maxSize + " maxPathMatches=" + maxPathMatches + " removeWhitespace=" + removeWhitespace
					+ " anonymize=" + anonymizes + " prune=" + prunes + " messages=" + pruneMessage + "," + anonymizeMessage + "," + truncateMessage
					+ (structured ? " structured" : "") + " offset=" + offset + " length=" + length + " outputOffset=" + outputOffset + "\ndocument: "
					+ new String(document(), StandardCharsets.UTF_8);
		}
	}

	/** A difference: the check, a signature to group findings by, and a description. */
	public static final class Finding {
		final String check;
		final String signature;
		final String description;

		Finding(String check, String filterClass, String description) {
			this.check = check;
			this.signature = check + " " + filterClass;
			this.description = description;
		}

		@Override
		public String toString() {
			return signature + ": " + description;
		}
	}

	/** Counts per check: how often it ran, and how often it found a difference. Single threaded. */
	public static final class Statistics {
		long inputs;
		long invalidConfiguration;
		long valid;
		/** a single JSON value for Jackson, but not valid UTF-8 */
		long invalidUtf8;
		/** valid documents which the filter changed */
		long changed;
		final Map<String, long[]> checks = new TreeMap<>();
		final Map<String, Long> filterClasses = new TreeMap<>();
		/** differences which a rule tolerates */
		final Map<String, Long> tolerated = new TreeMap<>();

		void tolerated(String rule) {
			tolerated.merge(rule, 1L, Long::sum);
		}

		void ran(String check) {
			checks.computeIfAbsent(check, k -> new long[2])[0]++;
		}

		void found(String check) {
			checks.computeIfAbsent(check, k -> new long[2])[1]++;
		}

		@Override
		public String toString() {
			StringBuilder builder = new StringBuilder();
			builder.append(inputs).append(" inputs, ").append(valid).append(" valid JSON (").append(pct(valid)).append("), ").append(invalidUtf8)
					.append(" not valid UTF-8, ").append(changed)
					.append(" of them changed by the filter, ").append(invalidConfiguration).append(" invalid configurations\n");
			for(Map.Entry<String, long[]> entry : checks.entrySet()) {
				builder.append(String.format("  %-20s %10d ran %8d differed%n", entry.getKey(), entry.getValue()[0], entry.getValue()[1]));
			}
			for(Map.Entry<String, Long> entry : tolerated.entrySet()) {
				builder.append(String.format("  tolerated %8d: %s%n", entry.getValue(), entry.getKey()));
			}
			builder.append("  filter classes: ").append(filterClasses);
			return builder.toString();
		}

		private String pct(long count) {
			return inputs == 0 ? "-" : String.format("%.1f %%", count * 100.0 / inputs);
		}
	}

	public static final Statistics STATISTICS = new Statistics();

	private static final Map<String, JsonFilter> FILTERS = new LinkedHashMap<>(1024, 0.75f, true) {
		private static final long serialVersionUID = 1L;

		@Override
		protected boolean removeEldestEntry(Map.Entry<String, JsonFilter> eldest) {
			return size() > 2048;
		}
	};

	/** Called by Jazzer once, before the inputs. */
	public static void fuzzerInitialize() {
		Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("Fuzz target: " + STATISTICS)));
	}

	/** Called by Jazzer for each input: throws on the first difference, from a method per check, so that Jazzer tells them apart. */
	public static void fuzzerTestOneInput(byte[] data) {
		Finding finding = check(data);
		if(finding != null) {
			String message = finding + "\n" + decode(data);
			switch(finding.check) {
			case "bytes-throws": throw new BytesThrows(message);
			case "chars-throws": throw new CharsThrows(message);
			case "bytes-false-wrote": throw new BytesFalseWrote(message);
			case "chars-false-wrote": throw new CharsFalseWrote(message);
			case "valid-rejected": throw new ValidRejected(message);
			case "invalid-output": throw new InvalidOutput(message);
			case "encoding": throw new Encoding(message);
			case "bytes-chars": throw new BytesChars(message);
			case "general-class": throw new GeneralClass(message);
			case "max-size": throw new MaxSize(message);
			case "whitespace": throw new Whitespace(message);
			case "pretty-printer": throw new PrettyPrinter(message);
			case "pretty-printed": throw new PrettyPrinted(message);
			case "jackson": throw new Jackson(message);
			default: throw new AssertionError(message);
			}
		}
	}

	/** @return the first difference, or null */
	public static Finding check(byte[] data) {
		Case c = decode(data);
		STATISTICS.inputs++;

		JsonFilter filter = core(c, c.maxSize, c.removeWhitespace);
		if(filter == null) {
			STATISTICS.invalidConfiguration++;
			return null;
		}
		String filterClass = filter.getClass().getSimpleName();
		STATISTICS.filterClasses.merge(filterClass, 1L, Long::sum);

		// 1. any input
		byte[] prefix = new byte[c.outputOffset];
		Arrays.fill(prefix, (byte)'x');
		ResizableByteArrayOutputStream bytesOutput = new ResizableByteArrayOutputStream(1 + c.outputOffset * 2);
		bytesOutput.write(prefix, 0, prefix.length);
		boolean bytesResult;
		STATISTICS.ran("bytes-throws");
		try {
			bytesResult = filter.process(c.chars, c.offset, c.length, bytesOutput);
		} catch(Throwable e) {
			if(knownThrow(e, c)) {
				STATISTICS.tolerated("KNOWN BUG throws: an invalid \\u escape, with max string length, " + filterClass);
				return null;
			}
			return found("bytes-throws", filterClass, String.valueOf(e) + at(e));
		}
		STATISTICS.ran("bytes-false-wrote");
		if(!bytesResult && !Arrays.equals(bytesOutput.toByteArray(), prefix)) {
			return found("bytes-false-wrote", filterClass, "returned false, output " + bytesOutput.size() + " bytes instead of " + prefix.length);
		}

		String documentString = new String(c.chars, c.offset, c.length, StandardCharsets.UTF_8);
		char[] chars = (new String(c.chars, 0, c.offset, StandardCharsets.ISO_8859_1) + documentString
				+ new String(c.chars, c.offset + c.length, c.chars.length - c.offset - c.length, StandardCharsets.ISO_8859_1)).toCharArray();
		StringBuilder charsOutput = new StringBuilder();
		charsOutput.append("x".repeat(c.outputOffset));
		boolean charsResult;
		STATISTICS.ran("chars-throws");
		try {
			charsResult = filter.process(chars, c.offset, documentString.length(), charsOutput);
		} catch(Throwable e) {
			if(knownThrow(e, c)) {
				STATISTICS.tolerated("KNOWN BUG throws: an invalid \\u escape, with max string length, " + filterClass);
				return null;
			}
			return found("chars-throws", filterClass, String.valueOf(e) + at(e));
		}
		STATISTICS.ran("chars-false-wrote");
		if(!charsResult && charsOutput.length() != c.outputOffset) {
			return found("chars-false-wrote", filterClass, "returned false, output " + charsOutput.length() + " chars instead of " + c.outputOffset);
		}

		// 2. valid JSON: a single value which Jackson reads, in valid UTF-8 (which JSON requires, and Jackson does not check within strings)
		byte[] document = c.document();
		List<String> documentTokens = MaxSizeRules.tokens(document);
		if(documentTokens == null) {
			return null;
		}
		if(!isUtf8(document)) {
			STATISTICS.invalidUtf8++;
			return null;
		}
		if(!documentTokens.equals(MaxSizeRules.tokens(new String(document, StandardCharsets.UTF_8)))) {
			// Jackson's byte parser accepts NUL in some places, which its char parser rejects (and JSON does not allow)
			STATISTICS.tolerated("not valid: the byte and char parsers of Jackson disagree");
			return null;
		}
		int first = 0;
		while(first < document.length && (document[first] & 0xFF) <= 0x20) {
			first++;
		}
		if(c.maxStringLength == 0 && documentTokens.size() == 1 && documentTokens.get(0).startsWith("VALUE_STRING ") && first + 1 < document.length
				&& isHex(document[first + 1])) {
			// a known bug (see AGENTS.md): with max string length 0, a cut at the first character of a string, which is a hex digit, reads
			// before the string, and with a single string, before the range: an exception at offset 0
			STATISTICS.tolerated("KNOWN BUG max string length 0: a single string which starts with a hex digit");
			return null;
		}
		STATISTICS.valid++;

		STATISTICS.ran("valid-rejected");
		if(!bytesResult || !charsResult) {
			return found("valid-rejected", filterClass, "byte[] " + bytesResult + ", char[] " + charsResult);
		}
		byte[] bytesOut = Arrays.copyOfRange(bytesOutput.getBuffer(), c.outputOffset, bytesOutput.size());
		String charsOut = charsOutput.substring(c.outputOffset);
		if(!Arrays.equals(bytesOut, document)) {
			STATISTICS.changed++;
		}
		// "A cut never splits an escape sequence, a surrogate pair or a multi-byte UTF-8 character" (README), with or without max size
		STATISTICS.ran("encoding");
		if(!isUtf8(bytesOut) || hasUnpairedSurrogate(List.of(charsOut))) {
			return found("encoding", filterClass, "\nbyte[]: " + new String(bytesOut, StandardCharsets.UTF_8) + "\nchar[]: " + charsOut);
		}
		if(c.maxSize == -1) {
			// with max size, see the max size rules
			STATISTICS.ran("invalid-output");
			if(MaxSizeRules.tokens(bytesOut) == null || MaxSizeRules.tokens(charsOut) == null) {
				return found("invalid-output", filterClass, "\nbyte[]: " + new String(bytesOut, StandardCharsets.UTF_8) + "\nchar[]: " + charsOut);
			}
		}

		String bytesOutString = new String(bytesOut, StandardCharsets.UTF_8);
		if(!bytesOutString.equals(charsOut)) {
			if(isAscii(document) && isAscii(c.truncateMessage)) {
				// then bytes and chars are the same
				STATISTICS.ran("bytes-chars");
				return found("bytes-chars", filterClass, "\nbyte[]: " + bytesOutString + "\nchar[]: " + charsOut);
			}
			// byte[] input counts the max string length and max size in bytes, char[] input in chars
			if(c.maxSize != -1) {
				STATISTICS.tolerated("bytes-chars: max size counted in bytes and chars");
			} else {
				STATISTICS.ran("bytes-chars");
				if(!truncationCompatible(maskedTokens(bytesOut, c), maskedTokens(charsOut.getBytes(StandardCharsets.UTF_8), c), c.truncateMessage)) {
					return found("bytes-chars", filterClass, "\nbyte[]: " + bytesOutString + "\nchar[]: " + charsOut);
				}
				STATISTICS.tolerated("bytes-chars: strings truncated in bytes and chars");
			}
		} else {
			STATISTICS.ran("bytes-chars");
		}

		// with max size, classes may leave out different values at the end (max size is not exact), see the max size rules
		JsonFilter general = c.maxSize == -1 ? general(c) : null;
		if(general != null && general.getClass() != filter.getClass()) {
			STATISTICS.ran("general-class");
			byte[] generalOut = general.process(document);
			if(!Arrays.equals(bytesOut, generalOut)) {
				return found("general-class", filterClass, "against " + general.getClass().getSimpleName() + "\n" + filterClass + ": " + bytesOutString + "\n"
						+ general.getClass().getSimpleName() + ": " + (generalOut == null ? null : new String(generalOut, StandardCharsets.UTF_8)));
			}
		}

		if(c.maxSize != -1) {
			JsonFilter unlimited = core(c, -1, c.removeWhitespace);
			byte[] unlimitedBytes = unlimited.process(document);
			String unlimitedChars = unlimited.process(documentString);
			if(unlimitedBytes != null && unlimitedChars != null) {
				STATISTICS.ran("invalid-output");
				if(MaxSizeRules.tokens(unlimitedBytes) == null || MaxSizeRules.tokens(unlimitedChars) == null) {
					return found("invalid-output", unlimited.getClass().getSimpleName(), "without max size\nbyte[]: " + new String(unlimitedBytes, StandardCharsets.UTF_8)
							+ "\nchar[]: " + unlimitedChars);
				}
				STATISTICS.ran("max-size");
				List<String> expectedBytes = MaxSizeRules.tokens(unlimitedBytes);
				String failure = MaxSizeRules.failure(bytesOut, c.maxSize, document, expectedBytes, false);
				if(failure != null && KNOWN_BUG_CLASS.equals(filterClass) && lastStringUntruncated(MaxSizeRules.tokens(bytesOut), expectedBytes, c)) {
					STATISTICS.tolerated("KNOWN BUG max-size: the last string is not truncated, " + filterClass);
					failure = null;
				}
				if(failure == null) {
					List<String> expectedChars = MaxSizeRules.tokens(unlimitedChars);
					failure = MaxSizeRules.failure(charsOut, c.maxSize, documentString, expectedChars, false);
					if(failure != null && KNOWN_BUG_CLASS.equals(filterClass) && lastStringUntruncated(MaxSizeRules.tokens(charsOut), expectedChars, c)) {
						STATISTICS.tolerated("KNOWN BUG max-size: the last string is not truncated, " + filterClass);
						failure = null;
					}
				}
				if(failure == null && c.complete) {
					int size = document.length + unlimitedBytes.length;
					failure = MaxSizeRules.failure(core(c, size, c.removeWhitespace).process(document), size, document, expectedBytes, true);
				}
				if(failure != null) {
					return found("max-size", filterClass, failure + "\nwith max size:    " + bytesOutString + "\nwithout max size: "
							+ new String(unlimitedBytes, StandardCharsets.UTF_8));
				}
			}
			return null;
		}

		List<String> outputTokens = MaxSizeRules.tokens(bytesOut);

		JsonFilter other = core(c, -1, !c.removeWhitespace);
		STATISTICS.ran("whitespace");
		byte[] otherOut = other.process(document);
		if(!Objects.equals(outputTokens, otherOut == null ? null : MaxSizeRules.tokens(otherOut))) {
			return found("whitespace", filterClass, "against " + other.getClass().getSimpleName() + "\n" + bytesOutString + "\n"
					+ (otherOut == null ? null : new String(otherOut, StandardCharsets.UTF_8)));
		}

		STATISTICS.ran("pretty-printer");
		byte[] pretty = PRETTY_PRINTER.process(document);
		if(pretty == null || !documentTokens.equals(MaxSizeRules.tokens(pretty))) {
			return found("pretty-printer", PRETTY_PRINTER.getClass().getSimpleName(), pretty == null ? "no output" : new String(pretty, StandardCharsets.UTF_8));
		}
		STATISTICS.ran("pretty-printed");
		byte[] prettyOut = filter.process(pretty);
		if(!Objects.equals(outputTokens, prettyOut == null ? null : MaxSizeRules.tokens(prettyOut))) {
			return found("pretty-printed", filterClass, "\ndocument:        " + bytesOutString + "\npretty-printed:  "
					+ (prettyOut == null ? null : new String(prettyOut, StandardCharsets.UTF_8)));
		}

		// 3. the Jackson filter
		// the Jackson filters ignore max path matches (as documented)
		JsonFilter jackson = c.maxPathMatches == -1 ? jackson(c) : null;
		if(jackson != null && hasUnpairedSurrogate(documentTokens)) {
			// Jackson writes an unpaired surrogate (which an escape can give) as a replacement character
			STATISTICS.tolerated("jackson: not run, unpaired surrogate");
			jackson = null;
		}
		if(jackson != null) {
			byte[] jacksonOut = jackson.process(document);
			if(jacksonOut != null) {
				STATISTICS.ran("jackson");
				// the core filters count the truncated characters of the input, escapes included, the Jackson filters the decoded characters:
				// the same for an ASCII document without escapes
				boolean sameUnits = isAscii(document) && !contains(document, (byte)'\\') && isAscii(c.truncateMessage);
				List<String> coreTokens = sameUnits ? outputTokens : maskedTokens(bytesOut, c);
				List<String> jacksonTokens = sameUnits ? MaxSizeRules.tokens(jacksonOut) : maskedTokens(jacksonOut, c);
				if(!Objects.equals(coreTokens, jacksonTokens) && c.maxStringLength != -1 && !sameUnits
						&& truncationCompatible(coreTokens, jacksonTokens, c.truncateMessage)) {
					// the core filters count the max string length in the characters (or bytes) of the input, escapes included,
					// the Jackson filters in decoded characters
					STATISTICS.tolerated("jackson: strings with escapes or non-ASCII, or a non-ASCII message, truncated differently");
					jacksonTokens = coreTokens;
				}
				if(!Objects.equals(coreTokens, jacksonTokens)) {
					return found("jackson", filterClass, "against " + jackson.getClass().getSimpleName() + "\ncore:    " + bytesOutString + "\njackson: "
							+ new String(jacksonOut, StandardCharsets.UTF_8));
				}
			}
		}
		return null;
	}

	/**
	 * A known bug (see AGENTS.md): with max string length, the cut of a string can be aligned to a \\u escape without its four hex
	 * digits, before the string, which is not valid JSON: then the filters throw an IndexOutOfBoundsException instead of returning false.
	 */
	static boolean knownThrow(Throwable e, Case c) {
		return e instanceof IndexOutOfBoundsException && c.maxStringLength != -1 && hasInvalidUnicodeEscape(c.document());
	}

	/** a backslash which is not escaped, followed by u and not by four hex digits */
	static boolean hasInvalidUnicodeEscape(byte[] document) {
		for(int i = 0; i < document.length - 1; i++) {
			if(document[i] == '\\') {
				if(document[i + 1] == 'u') {
					for(int k = 2; k < 6; k++) {
						if(i + k >= document.length || !isHex(document[i + k])) {
							return true;
						}
					}
				}
				i++;
			}
		}
		return false;
	}

	static boolean isHex(byte b) {
		return (b >= '0' && b <= '9') || (b >= 'a' && b <= 'f') || (b >= 'A' && b <= 'F');
	}

	static boolean isAscii(byte[] bytes) {
		for(byte b : bytes) {
			if(b < 0) {
				return false;
			}
		}
		return true;
	}

	static boolean isAscii(String string) {
		return isAscii(string.getBytes(StandardCharsets.UTF_8));
	}

	static boolean contains(byte[] bytes, byte value) {
		for(byte b : bytes) {
			if(b == value) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The same tokens, except that a string may be truncated in one and not the other, or at another point: then the part
	 * which is kept of one must start the other.
	 */
	static boolean truncationCompatible(List<String> a, List<String> b, String truncateMessage) {
		if(a == null || b == null || a.size() != b.size()) {
			return false;
		}
		String suffix = truncateMessage + "XX";
		for(int i = 0; i < a.size(); i++) {
			String x = a.get(i);
			String y = b.get(i);
			if(x.equals(y)) {
				continue;
			}
			if(!x.startsWith("VALUE_STRING ") || !y.startsWith("VALUE_STRING ")) {
				return false;
			}
			boolean xTruncated = x.endsWith(suffix);
			boolean yTruncated = y.endsWith(suffix);
			if(!xTruncated && !yTruncated) {
				return false;
			}
			String xKept = xTruncated ? x.substring(0, x.length() - suffix.length()) : x;
			String yKept = yTruncated ? y.substring(0, y.length() - suffix.length()) : y;
			if(!xKept.startsWith(yKept) && !yKept.startsWith(xKept)) {
				return false;
			}
		}
		return true;
	}

	static boolean isUtf8(byte[] bytes) {
		try {
			StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
					.onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes));
			return true;
		} catch(java.nio.charset.CharacterCodingException e) {
			return false;
		}
	}

	private static Finding found(String check, String filterClass, String description) {
		STATISTICS.found(check);
		return new Finding(check, filterClass, description);
	}

	private static String at(Throwable e) {
		StackTraceElement[] trace = e.getStackTrace();
		return trace.length == 0 ? "" : " at " + trace[0];
	}

	/**
	 * The tokens, with the count of a truncated string masked: what follows the truncate message at the end of a string value.
	 * byte[] and char[] input count characters differently, as does Jackson.
	 */
	static List<String> maskedTokens(byte[] json, Case c) {
		List<String> tokens = MaxSizeRules.tokens(json);
		if(tokens == null) {
			return null;
		}
		Pattern count = Pattern.compile(Pattern.quote(c.truncateMessage) + "[0-9]+$");
		List<String> masked = new ArrayList<>(tokens.size());
		for(String token : tokens) {
			if(token.startsWith("VALUE_STRING ")) {
				token = count.matcher(token).replaceFirst(Matcher.quoteReplacement(c.truncateMessage) + "XX");
			}
			masked.add(token);
		}
		return masked;
	}

	/**
	 * A known bug (see AGENTS.md): with max size, a string which is too long, which the filter does not truncate because the truncated
	 * string followed by whitespace would not fit, but which ends before the max size, is written whole by
	 * {@code MaxSizeJsonFilter.markToLimit(..)}. Then the output is a prefix of the output without max size, except that its last value is
	 * that string, not truncated.
	 */
	static final String KNOWN_BUG_CLASS = "PathMaxSizeMaxStringLengthJsonFilter";

	static boolean lastStringUntruncated(List<String> actual, List<String> expected, Case c) {
		if(actual == null || expected == null || c.maxStringLength == -1) {
			return false;
		}
		int n = 0;
		while(n < actual.size() && n < expected.size() && actual.get(n).equals(expected.get(n))) {
			n++;
		}
		if(n >= actual.size() || n >= expected.size()) {
			return false;
		}
		String value = actual.get(n);
		String truncated = expected.get(n);
		if(!value.startsWith("VALUE_STRING ") || !truncated.startsWith("VALUE_STRING ")) {
			return false;
		}
		for(int i = n + 1; i < actual.size(); i++) {
			if(!actual.get(i).startsWith("END_")) {
				return false;
			}
		}
		Matcher matcher = Pattern.compile(Pattern.quote(c.truncateMessage) + "[0-9]+$").matcher(truncated);
		if(!matcher.find()) {
			return false;
		}
		String kept = truncated.substring(0, matcher.start());
		return value.length() > kept.length() && value.startsWith(kept);
	}

	static boolean hasUnpairedSurrogate(List<String> tokens) {
		for(String token : tokens) {
			for(int i = 0; i < token.length(); i++) {
				char ch = token.charAt(i);
				if(Character.isHighSurrogate(ch)) {
					if(i + 1 < token.length() && Character.isLowSurrogate(token.charAt(i + 1))) {
						i++;
					} else {
						return true;
					}
				} else if(Character.isLowSurrogate(ch)) {
					return true;
				}
			}
		}
		return false;
	}

	private static <B extends AbstractJsonLogFilterBuilder<B>> B configure(B builder, Case c, int maxSize, boolean removeWhitespace) {
		builder.withMaxStringLength(c.maxStringLength);
		builder.withMaxSize(maxSize);
		builder.withRemoveWhitespace(removeWhitespace);
		if(c.anonymizes != null) {
			builder.withAnonymizePaths(c.anonymizes);
		}
		if(c.prunes != null) {
			builder.withPrunePaths(c.prunes);
		}
		if(c.maxPathMatches != -1) {
			builder.withMaxPathMatches(c.maxPathMatches);
		}
		builder.withPruneRawJsonValue(c.pruneMessage);
		builder.withAnonymizeRawJsonValue(c.anonymizeMessage);
		builder.withTruncateRawJsonStringValue(c.truncateMessage);
		return builder;
	}

	/** @return the core filter from the builder, or null if the builder does not take the configuration */
	static JsonFilter core(Case c, int maxSize, boolean removeWhitespace) {
		return FILTERS.computeIfAbsent("core " + maxSize + " " + removeWhitespace + " " + c.configuration(), k -> {
			try {
				return configure(DefaultJsonLogFilterBuilder.createInstance(), c, maxSize, removeWhitespace).build();
			} catch(IllegalArgumentException e) {
				return null;
			}
		});
	}

	/** the most general core filter class for the configuration, constructed directly */
	static JsonFilter general(Case c) {
		return FILTERS.computeIfAbsent("general " + c.configuration(), k -> {
			String[] anonymizes = c.anonymizes == null ? null : c.anonymizes.toArray(new String[0]);
			String[] prunes = c.prunes == null ? null : c.prunes.toArray(new String[0]);
			try {
				if(c.removeWhitespace) {
					return new PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(c.maxStringLength, c.maxSize, c.maxPathMatches, anonymizes, prunes, c.pruneMessage,
							c.anonymizeMessage, c.truncateMessage);
				}
				return new PathMaxSizeMaxStringLengthJsonFilter(c.maxStringLength, c.maxSize, c.maxPathMatches, anonymizes, prunes, c.pruneMessage, c.anonymizeMessage,
						c.truncateMessage);
			} catch(RuntimeException e) {
				// not a configuration for the class: no check
				return null;
			}
		});
	}

	static JsonFilter jackson(Case c) {
		return FILTERS.computeIfAbsent("jackson " + c.configuration(), k -> {
			try {
				return configure(JacksonJsonLogFilterBuilder.createInstance(), c, -1, c.removeWhitespace).build();
			} catch(IllegalArgumentException e) {
				return null;
			}
		});
	}

	/** Any bytes give a case. */
	public static Case decode(byte[] data) {
		int[] h = new int[HEADER];
		for(int i = 0; i < HEADER && i < data.length; i++) {
			h[i] = data[i] & 0xFF;
		}
		byte[] rest = data.length > HEADER ? Arrays.copyOfRange(data, HEADER, data.length) : new byte[0];

		Case c = new Case();
		c.structured = (h[4] & 2) != 0;
		byte[] document = c.structured ? StructuredDocument.decode(rest).getBytes(StandardCharsets.UTF_8) : rest;
		int n = document.length;

		c.maxStringLength = h[0] >= 160 ? -1 : h[0] < 128 ? h[0] & 31 : h[0] - 128;
		switch(h[1] >> 6) {
		case 0:
		case 1: c.maxSize = -1; break;
		case 2: c.maxSize = n + (h[2] & 63); break;
		default: c.maxSize = 1 + ((h[1] & 63) << 8 | h[2]) % (n + 70);
		}
		c.removeWhitespace = (h[4] & 1) != 0;
		c.complete = (h[4] & 4) != 0;
		c.pruneMessage = PRUNE_MESSAGES[h[5] % PRUNE_MESSAGES.length];
		c.anonymizeMessage = ANONYMIZE_MESSAGES[h[6] % ANONYMIZE_MESSAGES.length];
		c.truncateMessage = TRUNCATE_MESSAGES[h[7] % TRUNCATE_MESSAGES.length];
		c.anonymizes = paths(h, 8, document);
		c.prunes = paths(h, 12, document);
		// only with paths, which the builder requires
		c.maxPathMatches = (c.anonymizes != null || c.prunes != null) && (h[3] & 3) == 0 ? 1 + (h[3] >> 2) % 3 : -1;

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
		return c;
	}

	/** up to three paths: from a list, or a key of the document near a position */
	private static List<String> paths(int[] h, int index, byte[] document) {
		int count = h[index] % 4;
		if(count == 0) {
			return null;
		}
		List<String> paths = new ArrayList<>(count);
		for(int i = 0; i < count; i++) {
			int p = h[index + 1 + i];
			String key = p >= 128 ? keyOf(document, (p & 31) * document.length / 32) : null;
			if(key != null) {
				switch((p >> 5) & 3) {
				case 0: paths.add("//" + key); break;
				case 1: paths.add("/" + key); break;
				case 2: paths.add("/*/" + key); break;
				default: paths.add("$.." + key);
				}
			} else {
				paths.add(PATHS[p % PATHS.length]);
			}
		}
		return paths;
	}

	/** the first key from a position, if it is short and without escapes, whitespace or path syntax */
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
					if(ch == '\\' || ch == '/' || ch == '*' || ch == '"' || ch == '[' || ch == ']' || ch == '.' || ch <= 0x20 || ch == '?' || ch == '='
							|| ch == '$' || ch == '|' || ch == 0xFFFD) {
						return null;
					}
				}
				return key;
			}
		}
		return null;
	}

	// one exception class per check, thrown from its own line, so that Jazzer keeps the findings of each check apart

	static class BytesThrows extends AssertionError { BytesThrows(String m) { super(m); } }
	static class CharsThrows extends AssertionError { CharsThrows(String m) { super(m); } }
	static class BytesFalseWrote extends AssertionError { BytesFalseWrote(String m) { super(m); } }
	static class CharsFalseWrote extends AssertionError { CharsFalseWrote(String m) { super(m); } }
	static class ValidRejected extends AssertionError { ValidRejected(String m) { super(m); } }
	static class InvalidOutput extends AssertionError { InvalidOutput(String m) { super(m); } }
	static class Encoding extends AssertionError { Encoding(String m) { super(m); } }
	static class BytesChars extends AssertionError { BytesChars(String m) { super(m); } }
	static class GeneralClass extends AssertionError { GeneralClass(String m) { super(m); } }
	static class MaxSize extends AssertionError { MaxSize(String m) { super(m); } }
	static class Whitespace extends AssertionError { Whitespace(String m) { super(m); } }
	static class PrettyPrinter extends AssertionError { PrettyPrinter(String m) { super(m); } }
	static class PrettyPrinted extends AssertionError { PrettyPrinted(String m) { super(m); } }
	static class Jackson extends AssertionError { Jackson(String m) { super(m); } }
}
