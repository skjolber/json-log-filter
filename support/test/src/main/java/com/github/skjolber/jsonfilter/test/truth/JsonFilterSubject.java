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

}
