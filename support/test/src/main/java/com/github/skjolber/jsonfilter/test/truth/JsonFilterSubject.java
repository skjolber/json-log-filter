package com.github.skjolber.jsonfilter.test.truth;

import static com.google.common.truth.Fact.fact;
import static com.google.common.truth.Fact.simpleFact;
import static com.google.common.truth.Truth.assertAbout;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterMetrics;
import com.github.skjolber.jsonfilter.test.JsonFilterDirectoryUnitTestCollection;
import com.github.skjolber.jsonfilter.test.cache.JsonFile;
import com.github.skjolber.jsonfilter.test.cache.MaxSizeJsonFilterPair;
import com.github.skjolber.jsonfilter.test.cache.MaxSizeJsonFilterPair.MaxSizeJsonFilterFunction;
import com.github.skjolber.jsonfilter.test.jackson.JsonComparisonType;
import com.google.common.base.Objects;
import com.google.common.truth.FailureMetadata;
import com.google.common.truth.Subject;
/**
 * Propositions for {@link JsonFilterDirectoryUnitTestCollection} subjects.
 *
 */
public class JsonFilterSubject extends Subject {
	
	// User-defined entry point
	public static JsonFilterSubject assertThat(JsonFilter result) {
		return assertAbout(JSON_SUBJECT_FACTORY).that(new JsonFilters(result));
	}

	public static JsonFilterSubject assertThat(JsonFilter characters, JsonFilter bytes) {
		return assertAbout(JSON_SUBJECT_FACTORY).that(new JsonFilters(characters, bytes));
	}

	private static final Subject.Factory<JsonFilterSubject, JsonFilters> JSON_SUBJECT_FACTORY = JsonFilterSubject::new;	

	private static final String EXISTING_OUTPUT = "existing";

	protected final JsonFilters actual;
	protected JsonFilterMetrics metrics; 
	protected List<JsonFile> inputs = new ArrayList<>();

	/**
	 * Constructor for use by subclasses. If you want to create an instance of this class itself, call
	 * {@link Subject#check(String, Object...) check(...)}{@code .that(actual)}.
	 */

	private JsonFilterSubject(FailureMetadata metadata, JsonFilters map) {
		super(metadata, map);
		this.actual = map;
	}

	@Override
	public final void isEqualTo(Object other) {
		if (Objects.equal(actual, other)) {
			return;
		}

		failWithActual(simpleFact("expected to be equal"));
	}

	public JsonFilterSubject withMetrics(JsonFilterMetrics metrics) {
		this.metrics = metrics;
		return this;
	}
	
	public JsonFilterSubject withInputFile(JsonFile input) {
		this.inputs.add(input);
		return this;
	}

	public JsonFilterSubject isPassthrough() {
		for(JsonFile input : inputs) {
			JsonFilterNoopAssertion.newInstance().withFilters(actual).withInput(input).withMetrics(metrics).isNoop();
		}
		return this;
	}
	
	public MaxSizeJsonFilterSubject withMaxSizeJsonFilterFunction(MaxSizeJsonFilterFunction delegate) {
		MaxSizeJsonFilterPair pair = new MaxSizeJsonFilterPair(actual, delegate);
		
		return MaxSizeJsonFilterSubject.assertThatJson(pair).withInputFiles(inputs).withMetrics(metrics);
	}

	/**
	 * Check that the input is filtered to exactly the expected output, as characters and as bytes.
	 *
	 * @param input JSON input
	 * @param expectedOutput expected output, or null if the filter is expected to reject the input
	 * @return this
	 */

	public JsonFilterSubject filters(String input, String expectedOutput) {
		String characters = actual.getCharacters().process(input);
		if(!Objects.equal(characters, expectedOutput)) {
			failFilters("characters", actual.getCharacters(), input, expectedOutput, characters);
		}

		byte[] bytes = actual.getBytes().process(input.getBytes(StandardCharsets.UTF_8));
		String bytesAsString = bytes != null ? new String(bytes, StandardCharsets.UTF_8) : null;
		if(!Objects.equal(bytesAsString, expectedOutput)) {
			failFilters("bytes", actual.getBytes(), input, expectedOutput, bytesAsString);
		}
		return this;
	}

	/**
	 * Check that the input is filtered to the same JSON as the expected output, as characters and as bytes.
	 * Whitespace between the values is not compared.
	 *
	 * @param input JSON input
	 * @param expectedOutput JSON with the expected values
	 * @return this
	 */

	public JsonFilterSubject filtersToEquivalent(String input, String expectedOutput) {
		List<String> expected = MaxSizeJsonFilterAssertion.getTokens(expectedOutput);

		String characters = actual.getCharacters().process(input);
		if(characters == null || !Objects.equal(MaxSizeJsonFilterAssertion.getTokens(characters), expected)) {
			failFilters("characters", actual.getCharacters(), input, expectedOutput, characters);
		}

		byte[] bytes = actual.getBytes().process(input.getBytes(StandardCharsets.UTF_8));
		if(bytes == null || !Objects.equal(MaxSizeJsonFilterAssertion.getTokens(bytes), expected)) {
			failFilters("bytes", actual.getBytes(), input, expectedOutput, bytes != null ? new String(bytes, StandardCharsets.UTF_8) : null);
		}
		return this;
	}

	/**
	 * Check that the input is cut to the max size, as characters and as bytes: the output is JSON, is not larger than
	 * the max size, and has the values of the input, where values are only left out at the end of each object or array.
	 *
	 * @param input JSON input
	 * @param maxSize max size of the output, in characters and bytes respectively
	 * @return this
	 */

	public JsonFilterSubject cuts(String input, int maxSize) {
		List<String> expected = MaxSizeJsonFilterAssertion.getTokens(input);

		String characters = actual.getCharacters().process(input);
		String failure = characters == null ? "no output" : MaxSizeJsonFilterAssertion.getMaxSizeFailure(MaxSizeJsonFilterAssertion.getTokens(characters), expected, false);
		if(failure == null && characters.length() > maxSize) {
			failure = "output of size " + characters.length();
		}
		if(failure != null) {
			failCuts("characters", actual.getCharacters(), input, maxSize, failure, characters);
		}

		byte[] bytes = actual.getBytes().process(input.getBytes(StandardCharsets.UTF_8));
		failure = bytes == null ? "no output" : MaxSizeJsonFilterAssertion.getMaxSizeFailure(MaxSizeJsonFilterAssertion.getTokens(bytes), expected, false);
		if(failure == null && bytes.length > maxSize) {
			failure = "output of size " + bytes.length;
		}
		if(failure != null) {
			failCuts("bytes", actual.getBytes(), input, maxSize, failure, bytes != null ? new String(bytes, StandardCharsets.UTF_8) : null);
		}
		return this;
	}

	private void failCuts(String type, JsonFilter filter, String input, int maxSize, String failure, String output) {
		failWithoutActual(
				fact("expected", "input cut to max size " + maxSize),
				fact("but got", failure),
				fact("output", output),
				fact("for input", input),
				fact("as", type),
				fact("filter", filter.getClass().getSimpleName())
				);
	}

	/**
	 * Check that the input is refused, as characters and as bytes: there is no output, and nothing is added to an
	 * output which already has content.
	 *
	 * @param input input
	 * @return this
	 */

	public JsonFilterSubject refuses(String input) {
		JsonFilter characters = actual.getCharacters();
		String output = characters.process(input);
		if(output != null) {
			failRefuses("characters", characters, input, output);
		}
		StringBuilder builder = new StringBuilder(EXISTING_OUTPUT);
		if(characters.process(input.toCharArray(), 0, input.length(), builder) || !builder.toString().equals(EXISTING_OUTPUT)) {
			failRefuses("characters, added to existing output", characters, input, builder.toString());
		}

		JsonFilter bytes = actual.getBytes();
		byte[] inputBytes = input.getBytes(StandardCharsets.UTF_8);
		byte[] outputBytes = bytes.process(inputBytes);
		if(outputBytes != null) {
			failRefuses("bytes", bytes, input, new String(outputBytes, StandardCharsets.UTF_8));
		}
		ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(64);
		stream.write(EXISTING_OUTPUT.getBytes(StandardCharsets.UTF_8), 0, EXISTING_OUTPUT.length());
		if(bytes.process(inputBytes, 0, inputBytes.length, stream) || !new String(stream.toByteArray(), StandardCharsets.UTF_8).equals(EXISTING_OUTPUT)) {
			failRefuses("bytes, added to existing output", bytes, input, new String(stream.toByteArray(), StandardCharsets.UTF_8));
		}
		return this;
	}

	private void failRefuses(String type, JsonFilter filter, String input, String output) {
		failWithoutActual(
				simpleFact("expected input to be refused"),
				fact("but was", output),
				fact("for input", input),
				fact("as", type),
				fact("filter", filter.getClass().getSimpleName())
				);
	}

	private void failFilters(String type, JsonFilter filter, String input, String expectedOutput, String output) {
		failWithoutActual(
				fact("expected", expectedOutput),
				fact("but was", output),
				fact("for input", input),
				fact("as", type),
				fact("filter", filter.getClass().getSimpleName())
				);
	}

	public void filtersTo(JsonFile jsonOutput, JsonComparisonType comparison) {
		for(JsonFile input : inputs) {
			JsonFilterAssertion.newBuilder().withFilters(actual).withInputFile(input).withMetrics(metrics).isEqualTo(jsonOutput, comparison);
		}
	}

	/**
	 * Check that content after a document which is cut off is never written, whether the filter accepts the
	 * document or not.<br><br>
	 *
	 * The document is cut off at each length, in an array which already has other content, as when an array is reused:
	 * the start of the document replaces as much of the start of that content. The document is filtered as characters
	 * and as bytes, with and without metrics.
	 *
	 * @param document JSON document
	 * @param previousContent the previous content of the array, which must be longer than the document
	 * @param marker text which is in all values of the previous content, and not in the document
	 * @return this
	 */

	public JsonFilterSubject doesNotWriteContentAfterCutOffDocument(String document, String previousContent, String marker) {
		for(int length = 1; length < document.length(); length++) {
			String array = getReusedArray(document, length, previousContent);

			char[] chars = array.toCharArray();
			StringBuilder builder = new StringBuilder();
			actual.getCharacters().process(chars, REUSED_ARRAY_OFFSET, length, builder);
			checkNoContentAfterDocument("characters", actual.getCharacters(), array, length, builder.toString(), marker);

			builder = new StringBuilder();
			actual.getCharacters().process(chars, REUSED_ARRAY_OFFSET, length, builder, new DefaultJsonFilterMetrics());
			checkNoContentAfterDocument("characters with metrics", actual.getCharacters(), array, length, builder.toString(), marker);

			byte[] bytes = array.getBytes(StandardCharsets.UTF_8);
			int byteLength = document.substring(0, length).getBytes(StandardCharsets.UTF_8).length;
			ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(128);
			actual.getBytes().process(bytes, REUSED_ARRAY_OFFSET, byteLength, stream);
			checkNoContentAfterDocument("bytes", actual.getBytes(), array, length, new String(stream.toByteArray(), StandardCharsets.UTF_8), marker);

			stream = new ResizableByteArrayOutputStream(128);
			actual.getBytes().process(bytes, REUSED_ARRAY_OFFSET, byteLength, stream, new DefaultJsonFilterMetrics());
			checkNoContentAfterDocument("bytes with metrics", actual.getBytes(), array, length, new String(stream.toByteArray(), StandardCharsets.UTF_8), marker);

			byte[] result = actual.getBytes().process(bytes, REUSED_ARRAY_OFFSET, byteLength);
			if(result != null) {
				checkNoContentAfterDocument("bytes as array", actual.getBytes(), array, length, new String(result, StandardCharsets.UTF_8), marker);
			}
		}
		return this;
	}

	/**
	 * Check that a complete document is filtered to the same output when it is in an array with other content after it,
	 * as when it is alone.
	 *
	 * @param document JSON document
	 * @param previousContent the previous content of the array, which must be longer than the document
	 * @return this
	 */

	public JsonFilterSubject filtersDocumentInReusedArray(String document, String previousContent) {
		String array = getReusedArray(document, document.length(), previousContent);

		String expected = actual.getCharacters().process(document);
		StringBuilder builder = new StringBuilder();
		boolean success = actual.getCharacters().process(array.toCharArray(), REUSED_ARRAY_OFFSET, document.length(), builder);
		if(!success || !builder.toString().equals(expected)) {
			failFilters("characters", actual.getCharacters(), array, expected, success ? builder.toString() : null);
		}

		byte[] expectedBytes = actual.getBytes().process(document.getBytes(StandardCharsets.UTF_8));
		ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(128);
		success = actual.getBytes().process(array.getBytes(StandardCharsets.UTF_8), REUSED_ARRAY_OFFSET, document.getBytes(StandardCharsets.UTF_8).length, stream);
		if(!success || !java.util.Arrays.equals(stream.toByteArray(), expectedBytes)) {
			failFilters("bytes", actual.getBytes(), array, expectedBytes != null ? new String(expectedBytes, StandardCharsets.UTF_8) : null, success ? new String(stream.toByteArray(), StandardCharsets.UTF_8) : null);
		}
		return this;
	}

	/**
	 * Check that a part of an array which is empty or only whitespace is accepted, with no other output than
	 * whitespace, as characters and as bytes.
	 *
	 * @param array content of the array
	 * @param offset start of the document
	 * @param length length of the document
	 * @return this
	 */

	public JsonFilterSubject acceptsEmptyDocument(String array, int offset, int length) {
		StringBuilder builder = new StringBuilder();
		boolean success = actual.getCharacters().process(array.toCharArray(), offset, length, builder);
		if(!success || !builder.toString().isBlank()) {
			failEmptyDocument("characters", actual.getCharacters(), array, offset, length, success ? builder.toString() : null);
		}

		ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(128);
		success = actual.getBytes().process(array.getBytes(StandardCharsets.UTF_8), offset, length, stream);
		String output = new String(stream.toByteArray(), StandardCharsets.UTF_8);
		if(!success || !output.isBlank()) {
			failEmptyDocument("bytes", actual.getBytes(), array, offset, length, success ? output : null);
		}
		return this;
	}

	/** The array starts with a space, so that the document has an offset. */
	private static final int REUSED_ARRAY_OFFSET = 1;

	private static String getReusedArray(String document, int length, String previousContent) {
		if(previousContent.length() <= document.length()) {
			throw new IllegalArgumentException("Expected previous content longer than the document");
		}
		StringBuilder array = new StringBuilder(previousContent);
		array.replace(0, length, document.substring(0, length));
		array.insert(0, ' ');
		return array.toString();
	}

	private void checkNoContentAfterDocument(String type, JsonFilter filter, String array, int length, String output, String marker) {
		if(output.contains(marker)) {
			failWithoutActual(
					simpleFact("expected no content from after the document"),
					fact("but was", output),
					fact("for array", array),
					fact("with document length", length),
					fact("as", type),
					fact("filter", filter)
					);
		}
	}

	private void failEmptyDocument(String type, JsonFilter filter, String array, int offset, int length, String output) {
		failWithoutActual(
				simpleFact("expected empty document to be accepted, with no output"),
				fact("but was", output),
				fact("for array", array),
				fact("with document offset", offset),
				fact("with document length", length),
				fact("as", type),
				fact("filter", filter)
				);
	}

}
