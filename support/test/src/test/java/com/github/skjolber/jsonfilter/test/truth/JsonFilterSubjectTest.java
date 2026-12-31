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

	@Test
	public void testReusedArray() {
		String document = """
			{"key":"abc","list":[1,2]}""";
		String previousContent = """
			{"ZZZ":"ZZZ","ZZZZ":["ZZ","ZZ"],"ZZ":"ZZZZ"}""";

		// the filter copies the document, so it does not read what follows it
		JsonFilterSubject.assertThat(filter)
			.doesNotWriteContentAfterCutOffDocument(document, previousContent, "Z")
			.filtersDocumentInReusedArray(document, previousContent);

		// a filter which does not stop at the end of the document
		JsonFilter leaking = new JsonPathFilter(-1, null, null) {
			@Override
			public boolean process(char[] chars, int offset, int length, StringBuilder output) {
				output.append(chars, offset, chars.length - offset);
				return true;
			}
		};
		AssertionError error = assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(leaking).doesNotWriteContentAfterCutOffDocument(document, previousContent, "Z"));
		assertThat(error).hasMessageThat().contains("expected no content from after the document");
		assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(leaking).filtersDocumentInReusedArray(document, previousContent));

		assertThrows(IllegalArgumentException.class, () -> JsonFilterSubject.assertThat(filter).filtersDocumentInReusedArray(document, "[]"));
	}

	@Test
	public void testAcceptsEmptyDocument() {
		// not JSON, so not accepted
		AssertionError error = assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(filter).acceptsEmptyDocument("[1]", 0, 2));
		assertThat(error).hasMessageThat().contains("expected empty document to be accepted");
	}
}
