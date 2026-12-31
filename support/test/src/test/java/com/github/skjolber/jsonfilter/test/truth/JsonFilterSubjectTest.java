package com.github.skjolber.jsonfilter.test.truth;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.test.JsonPathFilter;

public class JsonFilterSubjectTest {

	private final JsonFilter filter = new JsonPathFilter(3, null, null);

	@Test
	public void testFilters() {
		JsonFilterSubject.assertThat(filter)
			.filters("{\"key\":\"abc\"}", "{\"key\":\"abc\"}")
			.filters("{\"key\":\"abcdefghijklmnopqrstuvwxyz\"}", "{\"key\":\"abc... + 23\"}");
	}

	@Test
	public void testFiltersCharactersAndBytes() {
		JsonFilter other = new JsonPathFilter(4, null, null);

		AssertionError characters = assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(other, filter).filters("{\"key\":\"abcdefghijklmnopqrstuvwxyz\"}", "{\"key\":\"abc... + 23\"}"));
		assertThat(characters).hasMessageThat().containsMatch("as +: characters");

		AssertionError bytes = assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(filter, other).filters("{\"key\":\"abcdefghijklmnopqrstuvwxyz\"}", "{\"key\":\"abc... + 23\"}"));
		assertThat(bytes).hasMessageThat().containsMatch("as +: bytes");
	}

	@Test
	public void testFiltersFailure() {
		AssertionError error = assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(filter).filters("{\"key\":\"abcdefghijklmnopqrstuvwxyz\"}", "{\"key\":\"abcdefghijklmnopqrstuvwxyz\"}"));

		assertThat(error).hasMessageThat().contains("expected : {\"key\":\"abcdefghijklmnopqrstuvwxyz\"}");
		assertThat(error).hasMessageThat().contains("but was  : {\"key\":\"abc... + 23\"}");
		assertThat(error).hasMessageThat().contains("for input: {\"key\":\"abcdefghijklmnopqrstuvwxyz\"}");
		assertThat(error).hasMessageThat().contains("JsonPathFilter");
	}

	@Test
	public void testFiltersNoOutput() {
		// not JSON
		JsonFilterSubject.assertThat(filter).filters("[", null);

		assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(filter).filters("[", "[]"));
		assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(filter).filters("[]", null));
	}
}
