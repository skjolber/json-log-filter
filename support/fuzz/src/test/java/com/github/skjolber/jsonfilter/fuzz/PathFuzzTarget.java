package com.github.skjolber.jsonfilter.fuzz;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.AbstractJsonFilter;
import com.github.skjolber.jsonfilter.base.AbstractJsonLogFilterBuilder;
import com.github.skjolber.jsonfilter.core.DefaultJsonLogFilterBuilder;
import com.github.skjolber.jsonfilter.fuzz.CoreFuzzTarget.Case;
import com.github.skjolber.jsonfilter.fuzz.CoreFuzzTarget.Finding;
import com.github.skjolber.jsonfilter.fuzz.CoreFuzzTarget.Statistics;
import com.github.skjolber.jsonfilter.jackson.JacksonJsonLogFilterBuilder;
import com.github.skjolber.jsonfilter.path.RequestResponseJsonFilter;
import com.github.skjolber.jsonfilter.path.RequestResponseJsonFilterFactory;
import com.github.skjolber.jsonfilter.path.matcher.DefaultJsonFilterPathMatcherFactory;
import com.github.skjolber.jsonfilter.path.properties.JsonFilterPathProperties;
import com.github.skjolber.jsonfilter.path.properties.JsonFilterProperties;
import com.github.skjolber.jsonfilter.path.properties.JsonFiltersProperties;
import com.github.skjolber.jsonfilter.path.properties.ProcessingProperties;
import com.github.skjolber.jsonfilter.path.properties.WhitespaceStrategy;

import tools.jackson.core.io.JsonStringEncoder;

/**
 * Differential fuzz target for the path module (impl/path), for Jazzer ({@link PathFuzzTest}) and for {@link CoreFuzzInputs} (random inputs,
 * without Jazzer, {@link PathFuzzRandomTest}).
 * <br>
 * An input is the same as for {@link CoreFuzzTarget}: its header and document give the configuration of the filter which should be
 * chosen, and the document. The header bytes which {@link CoreFuzzTarget} does not read give the path configuration: request or
 * response, validate or not, the whitespace strategy, where the max size is set, and (with a random generator seeded from them) the path
 * entries, their matchers and the path which is looked up. The entry which should be chosen gets the configuration of the input, all
 * other entries a decoy configuration. The messages are plain strings, which the path module escapes.
 * <br>
 * The filter which the path module returns is checked, each check counted in {@link #STATISTICS}:
 * <ol>
 * <li>{@code selection}: a filter only if an enabled entry for the direction matches the path, validating if asked to, removing whitespace
 * as the strategy says.</li>
 * <li>{@code configuration}: the same output as the filter which the builders make for the entry, with the messages escaped by Jackson.</li>
 * <li>{@code bytes-throws}, {@code chars-throws}, {@code bytes-false-wrote}, {@code chars-false-wrote}: on any input.</li>
 * <li>{@code validated-output}: when a validating filter returns true, the output is a single JSON value in valid UTF-8.</li>
 * <li>{@code validated-invalid}: a validating filter does not accept a document which is not a single JSON value (without max size).</li>
 * <li>On valid JSON: {@code valid-rejected}, {@code encoding}, {@code invalid-output}, {@code bytes-chars}, {@code max-size} (against the
 * filter which the module returns for a size below the max size), and {@code validating-nonvalidating}: the validating and the
 * non-validating filter for the path give the same tokens (without max size), with the rules of the {@code jackson} check of
 * {@link CoreFuzzTarget}.</li>
 * </ol>
 */

public class PathFuzzTarget {

	static final String[] MATCHERS = {null, "", "/api", "/api/v1", "/other"};
	static final String[] LOOKUP_PATHS = {"/api/v1/orders", "/api/v2", "/other/x", "/", null};

	/** plain strings, which the path module escapes; null for the default message */
	static final String[] PRUNE_STRINGS = {null, "pruned \"quoted\"", "line\nbreak", "é and 😀", "", "back\\slash/"};
	static final String[] ANONYMIZE_STRINGS = {null, "\"", "tab\t\u0001\u007f", "✓", " "};
	/** each with a distinct end, so that the counts which follow them can be masked */
	static final String[] TRUNCATE_STRINGS = {null, " [\"truncated\" ", "…+", "\\ "};

	/** the configuration of the entries which should not be chosen */
	static final List<String> DECOY_PRUNES = List.of("/*");
	static final int DECOY_MAX_STRING_LENGTH = 1;

	public static final Statistics STATISTICS = new Statistics();

	private static final Map<String, Object> FILTERS = new LinkedHashMap<>(1024, 0.75f, true) {
		private static final long serialVersionUID = 1L;

		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Object> eldest) {
			return size() > 2048;
		}
	};

	private static final Object INVALID = new Object();

	/** A path configuration, with the case of {@link CoreFuzzTarget} for the entry which should be chosen. */
	public static final class PathCase {
		Case c;
		boolean response;
		boolean validate;
		/** null if not set */
		WhitespaceStrategy strategy;
		/** max size of the entry, and of the processing (request or response) */
		int entryMaxSize;
		int processingMaxSize;
		String[] matchers;
		/** per entry: 0 no configuration for the direction, 1 disabled, 2 enabled */
		int[] states;
		/** the same for the other direction */
		int[] otherStates;
		String path;
		String pruneString;
		String anonymizeString;
		String truncateString;
		/** the entry which should be chosen, or -1 */
		int target;

		/** the size which is passed to the module: the length of the document in bytes */
		int size() {
			return c.length;
		}

		int maxSize() {
			return entryMaxSize != -1 ? entryMaxSize : processingMaxSize;
		}

		boolean maxSizeActive() {
			return maxSize() != -1 && size() > maxSize();
		}

		WhitespaceStrategy effectiveStrategy() {
			return strategy == null ? WhitespaceStrategy.NEVER : strategy;
		}

		/** the whitespace strategy: always, or with on demand when the max size is exceeded */
		boolean removeWhitespace() {
			WhitespaceStrategy s = effectiveStrategy();
			return s == WhitespaceStrategy.ALWAYS || (s == WhitespaceStrategy.ON_DEMAND && maxSizeActive());
		}

		/** the truncate message as it is in the tokens */
		String truncateMessage() {
			return truncateString == null ? AbstractJsonFilter.FILTER_TRUNCATE_MESSAGE : truncateString;
		}

		String configuration() {
			return response + " " + strategy + " " + entryMaxSize + " " + processingMaxSize + " " + Arrays.toString(matchers) + " " + Arrays.toString(states) + " "
					+ Arrays.toString(otherStates) + " " + target + " " + c.maxStringLength + " " + c.maxPathMatches + " " + c.anonymizes + " " + c.prunes + " "
					+ Arrays.asList(pruneString, anonymizeString, truncateString);
		}

		@Override
		public String toString() {
			return (response ? "response" : "request") + " validate=" + validate + " strategy=" + strategy + " entryMaxSize=" + entryMaxSize + " processingMaxSize="
					+ processingMaxSize + " matchers=" + Arrays.toString(matchers) + " states=" + Arrays.toString(states) + " other=" + Arrays.toString(otherStates)
					+ " path=" + path + " target=" + target + " messages=" + Arrays.asList(pruneString, anonymizeString, truncateString) + "\n" + c;
		}
	}

	/** Called by Jazzer for each input: throws on the first difference, from a line per check, so that Jazzer tells them apart. */
	public static void fuzzerTestOneInput(byte[] data) {
		Finding finding = check(data);
		if(finding != null) {
			String message = finding + "\n" + decode(data);
			switch(finding.check) {
			case "selection": throw new Selection(message);
			case "configuration": throw new Configuration(message);
			case "bytes-throws": throw new CoreFuzzTarget.BytesThrows(message);
			case "chars-throws": throw new CoreFuzzTarget.CharsThrows(message);
			case "bytes-false-wrote": throw new CoreFuzzTarget.BytesFalseWrote(message);
			case "chars-false-wrote": throw new CoreFuzzTarget.CharsFalseWrote(message);
			case "validated-output": throw new ValidatedOutput(message);
			case "validated-invalid": throw new ValidatedInvalid(message);
			case "valid-rejected": throw new CoreFuzzTarget.ValidRejected(message);
			case "encoding": throw new CoreFuzzTarget.Encoding(message);
			case "invalid-output": throw new CoreFuzzTarget.InvalidOutput(message);
			case "bytes-chars": throw new CoreFuzzTarget.BytesChars(message);
			case "max-size": throw new CoreFuzzTarget.MaxSize(message);
			case "validating-nonvalidating": throw new ValidatingNonvalidating(message);
			default: throw new AssertionError(message);
			}
		}
	}

	/** Any bytes give a case. */
	public static PathCase decode(byte[] data) {
		Case c = CoreFuzzTarget.decode(data);
		int[] h = new int[CoreFuzzTarget.HEADER];
		for(int i = 0; i < CoreFuzzTarget.HEADER && i < data.length; i++) {
			h[i] = data[i] & 0xFF;
		}
		PathCase p = new PathCase();
		p.c = c;
		p.response = (h[19] & 1) != 0;
		p.validate = (h[19] & 2) != 0;
		switch((h[19] >> 2) & 3) {
		case 0: p.strategy = null; break;
		case 1: p.strategy = WhitespaceStrategy.NEVER; break;
		case 2: p.strategy = WhitespaceStrategy.ON_DEMAND; break;
		default: p.strategy = WhitespaceStrategy.ALWAYS;
		}
		// where the max size of the case is set: on the entry, on the processing, or on both (the entry wins)
		switch((h[19] >> 4) & 3) {
		case 0:
		case 1:
			p.entryMaxSize = c.maxSize;
			p.processingMaxSize = -1;
			break;
		case 2:
			p.entryMaxSize = -1;
			p.processingMaxSize = c.maxSize;
			break;
		default:
			p.entryMaxSize = c.maxSize;
			p.processingMaxSize = c.maxSize == -1 ? -1 : 1;
		}
		// the messages from the bytes of the raw messages of the core case, mostly the defaults
		p.pruneString = h[5] == 0 ? null : PRUNE_STRINGS[h[5] % PRUNE_STRINGS.length];
		p.anonymizeString = h[6] == 0 ? null : ANONYMIZE_STRINGS[h[6] % ANONYMIZE_STRINGS.length];
		p.truncateString = h[7] == 0 ? null : TRUNCATE_STRINGS[h[7] % TRUNCATE_STRINGS.length];

		Random r = new Random(h[20] << 24 | h[21] << 16 | h[22] << 8 | h[23]);
		int count = 1 + r.nextInt(3);
		// half of them end with an entry for all paths, as a configuration often does
		boolean catchAll = r.nextBoolean();
		p.matchers = new String[count];
		p.states = new int[count];
		p.otherStates = new int[count];
		for(int i = 0; i < count; i++) {
			if(catchAll && i == count - 1) {
				p.matchers[i] = MATCHERS[r.nextInt(2)];
				p.states[i] = 2;
			} else {
				p.matchers[i] = MATCHERS[r.nextInt(MATCHERS.length)];
				p.states[i] = state(r);
			}
			p.otherStates[i] = state(r);
		}
		p.path = LOOKUP_PATHS[r.nextInt(LOOKUP_PATHS.length)];
		p.target = -1;
		for(int i = 0; i < count; i++) {
			if(p.states[i] == 2 && matches(p.matchers[i], p.path)) {
				p.target = i;
				break;
			}
		}
		return p;
	}

	private static int state(Random r) {
		int n = r.nextInt(10);
		return n < 2 ? 0 : n < 3 ? 1 : 2;
	}

	/** a matcher which is empty matches any path, else the path must start with it */
	static boolean matches(String matcher, String path) {
		return matcher == null || matcher.isEmpty() || (path != null && path.startsWith(matcher));
	}

	static JsonFiltersProperties properties(PathCase p) {
		Case c = p.c;
		JsonFiltersProperties properties = new JsonFiltersProperties();
		properties.getReplacements().setPrune(p.pruneString);
		properties.getReplacements().setAnonymize(p.anonymizeString);
		properties.getReplacements().setTruncate(p.truncateString);

		ProcessingProperties processing = new ProcessingProperties(p.validate, p.strategy);
		processing.setMaxSize(p.processingMaxSize);
		// the other direction: a decoy
		ProcessingProperties other = new ProcessingProperties(!p.validate, WhitespaceStrategy.ALWAYS);
		other.setMaxSize(1);
		if(p.response) {
			properties.setResponses(processing);
			properties.setRequests(other);
		} else {
			properties.setRequests(processing);
			properties.setResponses(other);
		}

		List<JsonFilterPathProperties> paths = new ArrayList<>();
		for(int i = 0; i < p.matchers.length; i++) {
			JsonFilterPathProperties path = new JsonFilterPathProperties();
			path.setMatcher(p.matchers[i]);
			JsonFilterProperties filter = filterProperties(p.states[i], i == p.target ? c : null, p.entryMaxSize);
			JsonFilterProperties otherFilter = filterProperties(p.otherStates[i], null, -1);
			if(p.response) {
				path.setResponse(filter);
				path.setRequest(otherFilter);
			} else {
				path.setRequest(filter);
				path.setResponse(otherFilter);
			}
			paths.add(path);
		}
		properties.setPaths(paths);
		return properties;
	}

	/** @param c the case, or null for a decoy */
	private static JsonFilterProperties filterProperties(int state, Case c, int maxSize) {
		if(state == 0) {
			return null;
		}
		JsonFilterProperties properties = new JsonFilterProperties();
		properties.setEnabled(state == 2);
		if(c == null) {
			properties.setPrunes(new ArrayList<>(DECOY_PRUNES));
			properties.setMaxStringLength(DECOY_MAX_STRING_LENGTH);
			return properties;
		}
		properties.setMaxStringLength(c.maxStringLength);
		properties.setMaxPathMatches(c.maxPathMatches);
		properties.setMaxSize(maxSize);
		properties.setAnonymizes(c.anonymizes == null ? new ArrayList<>() : new ArrayList<>(c.anonymizes));
		properties.setPrunes(c.prunes == null ? new ArrayList<>() : new ArrayList<>(c.prunes));
		return properties;
	}

	/** @return the filter of the path module, or null if the factory does not take the configuration */
	static RequestResponseJsonFilter requestResponse(PathCase p) {
		Object filter = FILTERS.computeIfAbsent("path " + p.configuration(), k -> {
			try {
				return new RequestResponseJsonFilterFactory(new DefaultJsonFilterPathMatcherFactory()).requestResponseJsonFilter(properties(p));
			} catch(IllegalArgumentException e) {
				return INVALID;
			}
		});
		return filter == INVALID ? null : (RequestResponseJsonFilter)filter;
	}

	static JsonFilter lookup(RequestResponseJsonFilter filter, PathCase p, boolean validate, int size) {
		return p.response ? filter.getResponseFilter(p.path, validate, size) : filter.getRequestFilter(p.path, validate, size);
	}

	private static String quote(String string) {
		StringBuilder builder = new StringBuilder();
		JsonStringEncoder.getInstance().quoteAsString(string, builder);
		return builder.toString();
	}

	/** @return the filter which the builders make for the configuration of the chosen entry, with the messages escaped by Jackson */
	static JsonFilter expected(PathCase p) {
		Object filter = FILTERS.computeIfAbsent("expected " + p.validate + " " + p.maxSizeActive() + " " + p.removeWhitespace() + " " + p.configuration(), k -> {
			try {
				if(p.validate) {
					return configure(JacksonJsonLogFilterBuilder.createInstance(), p).build();
				}
				return configure(DefaultJsonLogFilterBuilder.createInstance(), p).build();
			} catch(IllegalArgumentException e) {
				return INVALID;
			}
		});
		return filter == INVALID ? null : (JsonFilter)filter;
	}

	private static <B extends AbstractJsonLogFilterBuilder<B>> B configure(B builder, PathCase p) {
		Case c = p.c;
		builder.withMaxStringLength(c.maxStringLength);
		builder.withMaxSize(p.maxSizeActive() ? p.maxSize() : -1);
		builder.withRemoveWhitespace(p.removeWhitespace());
		if(c.anonymizes != null) {
			builder.withAnonymizePaths(c.anonymizes);
		}
		if(c.prunes != null) {
			builder.withPrunePaths(c.prunes);
		}
		if(c.maxPathMatches != -1) {
			builder.withMaxPathMatches(c.maxPathMatches);
		}
		if(p.pruneString != null) {
			builder.withPruneRawJsonValue('"' + quote(p.pruneString) + '"');
		}
		if(p.anonymizeString != null) {
			builder.withAnonymizeRawJsonValue('"' + quote(p.anonymizeString) + '"');
		}
		if(p.truncateString != null) {
			builder.withTruncateRawJsonStringValue(quote(p.truncateString));
		}
		return builder;
	}

	/** @return the first difference, or null */
	public static Finding check(byte[] data) {
		PathCase p = decode(data);
		Case c = p.c;
		STATISTICS.inputs++;

		RequestResponseJsonFilter requestResponse = requestResponse(p);
		if(requestResponse == null) {
			STATISTICS.invalidConfiguration++;
			return null;
		}
		JsonFilter filter = lookup(requestResponse, p, p.validate, p.size());

		// 1. which filter
		STATISTICS.ran("selection");
		if(filter == null) {
			if(p.target != -1) {
				return found("selection", "null", "no filter, but entry " + p.target + " matches");
			}
			STATISTICS.tolerated("selection: no entry matches");
			return null;
		}
		String filterClass = filter.getClass().getSimpleName();
		if(p.target == -1) {
			return found("selection", filterClass, "a filter, but no entry matches");
		}
		STATISTICS.filterClasses.merge((p.validate ? "validating " : "") + (p.maxSizeActive() ? "max size " : "") + filterClass, 1L, Long::sum);
		if(filter.isValidating() != p.validate) {
			return found("selection", filterClass, "validating " + filter.isValidating() + " instead of " + p.validate);
		}
		// the Jackson filters which write with a generator remove whitespace anyway
		if(p.removeWhitespace() && !filter.isRemovingWhitespace()) {
			return found("selection", filterClass, "not removing whitespace");
		}

		// 2. any input
		byte[] prefix = new byte[c.outputOffset];
		Arrays.fill(prefix, (byte)'x');
		ResizableByteArrayOutputStream bytesOutput = new ResizableByteArrayOutputStream(1 + c.outputOffset * 2);
		bytesOutput.write(prefix, 0, prefix.length);
		boolean bytesResult;
		STATISTICS.ran("bytes-throws");
		try {
			bytesResult = filter.process(c.chars, c.offset, c.length, bytesOutput);
		} catch(Throwable e) {
			return found("bytes-throws", filterClass, String.valueOf(e) + CoreFuzzTarget.at(e));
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
			return found("chars-throws", filterClass, String.valueOf(e) + CoreFuzzTarget.at(e));
		}
		STATISTICS.ran("chars-false-wrote");
		if(!charsResult && charsOutput.length() != c.outputOffset) {
			return found("chars-false-wrote", filterClass, "returned false, output " + charsOutput.length() + " chars instead of " + c.outputOffset);
		}
		byte[] bytesOut = Arrays.copyOfRange(bytesOutput.getBuffer(), c.outputOffset, bytesOutput.size());
		String charsOut = charsOutput.substring(c.outputOffset);
		String bytesOutString = new String(bytesOut, StandardCharsets.UTF_8);

		JsonFilter expected = expected(p);
		STATISTICS.ran("configuration");
		if(expected == null) {
			return found("configuration", filterClass, "the builder does not take the configuration");
		}
		// the same output buffer: on invalid input, a non-validating filter can read beyond the document, and then the size of the
		// buffer decides whether it fails
		ResizableByteArrayOutputStream expectedOutput = new ResizableByteArrayOutputStream(1 + c.outputOffset * 2);
		expectedOutput.write(prefix, 0, prefix.length);
		boolean expectedResult = expected.process(c.chars, c.offset, c.length, expectedOutput);
		byte[] expectedOut = Arrays.copyOfRange(expectedOutput.getBuffer(), c.outputOffset, expectedOutput.size());
		if(expectedResult != bytesResult || !Arrays.equals(expectedOut, bytesOut)) {
			return found("configuration", filterClass, "against " + expected.getClass().getSimpleName() + "\npath:    " + bytesResult + " " + bytesOutString
					+ "\nbuilder: " + expectedResult + " " + new String(expectedOut, StandardCharsets.UTF_8));
		}

		// a single value which Jackson reads, in valid UTF-8; the char[] input is the document decoded, so it can be valid when the bytes are not
		byte[] document = c.document();
		List<String> documentTokens = MaxSizeRules.tokens(document);
		List<String> charsTokens = MaxSizeRules.tokens(documentString);
		boolean valid = documentTokens != null && CoreFuzzTarget.isUtf8(document) && documentTokens.equals(charsTokens);

		// 3. a validating filter
		if(p.validate) {
			// Jackson's byte parser accepts NUL in some places, which its char parser rejects (and JSON does not allow), and it does not
			// check all of UTF-8 (such as overlong encodings, or within a string which it does not decode)
			String jacksonLeniency = CoreFuzzTarget.contains(document, (byte)0) ? "NUL" : !CoreFuzzTarget.isUtf8(document) ? "invalid UTF-8" : null;
			STATISTICS.ran("validated-output");
			if(bytesResult && !isValidatedOutput(bytesOut, bytesOutString, document, p)) {
				if(jacksonLeniency == null) {
					return found("validated-output", filterClass, "byte[]: " + bytesOutString);
				}
				STATISTICS.tolerated("validated-output: Jackson accepts " + jacksonLeniency + " in byte[], and the output keeps it");
			}
			if(charsResult && !isValidatedOutput(null, charsOut, document, p)) {
				return found("validated-output", filterClass, "char[]: " + charsOut);
			}
			STATISTICS.ran("validated-invalid");
			boolean bytesInvalid = bytesResult && !valid;
			boolean charsInvalid = charsResult && charsTokens == null;
			if(bytesInvalid || charsInvalid) {
				if(p.maxSizeActive()) {
					// a validating filter with max size reads the document up to the max size
					STATISTICS.tolerated("validated-invalid: read up to the max size");
				} else if(isBlank(document)) {
					// no value: an empty body
					STATISTICS.tolerated("validated-invalid: an empty document is accepted");
				} else if(!charsInvalid && jacksonLeniency != null) {
					STATISTICS.tolerated("validated-invalid: Jackson accepts " + jacksonLeniency + " in byte[]");
				} else {
					return found("validated-invalid", filterClass, "byte[] " + bytesResult + (bytesInvalid ? " (invalid)" : "") + ", char[] " + charsResult
							+ (charsInvalid ? " (invalid)" : ""));
				}
			}
		}
		if(!valid) {
			return null;
		}
		STATISTICS.valid++;

		// 4. valid JSON
		STATISTICS.ran("valid-rejected");
		if(!bytesResult || !charsResult) {
			if(p.validate && !bytesResult && charsResult && c.maxStringLength != -1 && CoreFuzzTarget.hasUnpairedSurrogate(documentTokens)) {
				// known bug, until the fix is merged: a truncated string with an unpaired surrogate is written as a raw value, which
				// the UTF-8 generator rejects
				STATISTICS.tolerated("valid-rejected: known bug, a truncated string with an unpaired surrogate");
				return null;
			}
			return found("valid-rejected", filterClass, "byte[] " + bytesResult + ", char[] " + charsResult);
		}
		if(!Arrays.equals(bytesOut, document)) {
			STATISTICS.changed++;
		}
		STATISTICS.ran("encoding");
		if(!CoreFuzzTarget.isUtf8(bytesOut)) {
			return found("encoding", filterClass, "\nbyte[]: " + bytesOutString);
		}
		if(CoreFuzzTarget.hasUnpairedSurrogate(List.of(charsOut))) {
			if(!p.validate || !CoreFuzzTarget.hasUnpairedSurrogate(documentTokens)) {
				return found("encoding", filterClass, "\nchar[]: " + charsOut);
			}
			// Jackson's char generator writes an unpaired surrogate (which an escape can give) as it is, its byte generator escapes it
			STATISTICS.tolerated("encoding: Jackson writes an escaped unpaired surrogate unescaped to char[]");
		}
		if(!p.maxSizeActive()) {
			STATISTICS.ran("invalid-output");
			if(MaxSizeRules.tokens(bytesOut) == null || MaxSizeRules.tokens(charsOut) == null) {
				return found("invalid-output", filterClass, "\nbyte[]: " + bytesOutString + "\nchar[]: " + charsOut);
			}
			if(CoreFuzzTarget.isAscii(document) && (p.truncateString == null || CoreFuzzTarget.isAscii(p.truncateString))) {
				// then bytes and chars are the same
				STATISTICS.ran("bytes-chars");
				if(!bytesOutString.equals(charsOut)) {
					if(!p.validate || !CoreFuzzTarget.hasUnpairedSurrogate(documentTokens)) {
						return found("bytes-chars", filterClass, "\nbyte[]: " + bytesOutString + "\nchar[]: " + charsOut);
					}
					// see the encoding rule
					STATISTICS.tolerated("bytes-chars: Jackson writes an escaped unpaired surrogate unescaped to char[]");
				}
			}
		}

		if(p.maxSizeActive()) {
			// below the max size: the filter without max size
			JsonFilter unlimited = lookup(requestResponse, p, p.validate, 0);
			byte[] unlimitedBytes = unlimited.process(document);
			String unlimitedChars = unlimited.process(documentString);
			if(unlimitedBytes != null && unlimitedChars != null) {
				STATISTICS.ran("max-size");
				String failure = MaxSizeRules.failure(bytesOut, p.maxSize(), document, MaxSizeRules.tokens(unlimitedBytes), false);
				if(failure == null) {
					failure = MaxSizeRules.failure(charsOut, p.maxSize(), documentString, MaxSizeRules.tokens(unlimitedChars), false);
				}
				if(failure != null) {
					return found("max-size", filterClass, failure + " against " + unlimited.getClass().getSimpleName() + "\nwith max size:    byte[] " + bytesOutString
							+ "\n                  char[] " + charsOut + "\nwithout max size: " + new String(unlimitedBytes, StandardCharsets.UTF_8));
				}
			}
			return null;
		}

		// 5. the validating and the non-validating filter
		if(c.maxPathMatches != -1) {
			// the Jackson filters ignore max path matches (as documented)
			return null;
		}
		if(CoreFuzzTarget.hasUnpairedSurrogate(documentTokens)) {
			// Jackson writes an unpaired surrogate (which an escape can give) as a replacement character
			STATISTICS.tolerated("validating-nonvalidating: not run, unpaired surrogate");
			return null;
		}
		JsonFilter other = lookup(requestResponse, p, !p.validate, p.size());
		byte[] otherOut = other.process(document);
		if(otherOut == null) {
			return found("valid-rejected", other.getClass().getSimpleName(), "the " + (p.validate ? "non-validating" : "validating") + " filter");
		}
		JsonFilter jackson = p.validate ? filter : other;
		JsonFilter core = p.validate ? other : filter;
		byte[] jacksonOut = p.validate ? bytesOut : otherOut;
		byte[] coreOut = p.validate ? otherOut : bytesOut;
		STATISTICS.ran("validating-nonvalidating");
		String truncateMessage = p.truncateMessage();
		// the core filters count the truncated characters of the input, escapes included, the Jackson filters the decoded characters:
		// the same for an ASCII document without escapes
		boolean sameUnits = CoreFuzzTarget.isAscii(document) && !CoreFuzzTarget.contains(document, (byte)'\\') && CoreFuzzTarget.isAscii(truncateMessage);
		List<String> coreTokens = sameUnits ? MaxSizeRules.tokens(coreOut) : CoreFuzzTarget.maskedTokens(coreOut, truncateMessage);
		List<String> jacksonTokens = sameUnits ? MaxSizeRules.tokens(jacksonOut) : CoreFuzzTarget.maskedTokens(jacksonOut, truncateMessage);
		if(!Objects.equals(coreTokens, jacksonTokens) && c.maxStringLength != -1 && !sameUnits
				&& CoreFuzzTarget.truncationCompatible(coreTokens, jacksonTokens, truncateMessage)) {
			STATISTICS.tolerated("validating-nonvalidating: strings with escapes or non-ASCII, or a non-ASCII message, truncated differently");
			jacksonTokens = coreTokens;
		}
		if(!Objects.equals(coreTokens, jacksonTokens)) {
			return found("validating-nonvalidating", filterClass, core.getClass().getSimpleName() + " against " + jackson.getClass().getSimpleName() + "\ncore:    "
					+ new String(coreOut, StandardCharsets.UTF_8) + "\njackson: " + new String(jacksonOut, StandardCharsets.UTF_8));
		}
		return null;
	}

	/**
	 * The output of a validating filter which returned true: a single JSON value (in valid UTF-8 for byte[]), or nothing for an empty document
	 * or a max size below the minimum (as in {@link MaxSizeRules}).
	 *
	 * @param bytes the output for byte[], or null for char[]
	 */
	private static boolean isValidatedOutput(byte[] bytes, String output, byte[] document, PathCase p) {
		if(output.isBlank()) {
			if(isBlank(document)) {
				STATISTICS.tolerated("validated-output: nothing for an empty document");
				return true;
			}
			if(p.maxSizeActive() && p.maxSize() < MaxSizeRules.minimumSize(document)) {
				STATISTICS.tolerated("validated-output: nothing for a max size below the minimum");
				return true;
			}
			return false;
		}
		List<String> tokens = MaxSizeRules.tokens(output);
		if(tokens == null) {
			return false;
		}
		return bytes == null || (CoreFuzzTarget.isUtf8(bytes) && tokens.equals(MaxSizeRules.tokens(bytes)));
	}

	/** only JSON whitespace */
	static boolean isBlank(byte[] document) {
		for(byte b : document) {
			if(b != ' ' && b != '\t' && b != '\n' && b != '\r') {
				return false;
			}
		}
		return true;
	}

	private static Finding found(String check, String filterClass, String description) {
		STATISTICS.found(check);
		return new Finding(check, filterClass, description);
	}

	// one exception class per check, thrown from its own line, so that Jazzer keeps the findings of each check apart

	static class Selection extends AssertionError { Selection(String m) { super(m); } }
	static class Configuration extends AssertionError { Configuration(String m) { super(m); } }
	static class ValidatedOutput extends AssertionError { ValidatedOutput(String m) { super(m); } }
	static class ValidatedInvalid extends AssertionError { ValidatedInvalid(String m) { super(m); } }
	static class ValidatingNonvalidating extends AssertionError { ValidatingNonvalidating(String m) { super(m); } }
}
