package com.github.skjolber.jsonfilter.test.truth;

import static com.google.common.truth.Fact.fact;
import static com.google.common.truth.Fact.simpleFact;
import static com.google.common.truth.Truth.assertAbout;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.JsonFilterMetrics;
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
