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
	public void testFiltersToEquivalent() {
		// the filter does not truncate values of 3 characters
		JsonFilterSubject.assertThat(filter).filtersToEquivalent("""
			{"key":"abc","list":[1,2]}""", """
			{
			  "key" : "abc",
			  "list" : [ 1, 2 ]
			}
			""");

		assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(filter).filtersToEquivalent("""
			{"key":"abc","list":[1,2]}""", """
			{"key":"abc","list":[1,3]}"""));

		// not JSON
		assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(filter).filtersToEquivalent("[", "[]"));
	}

	@Test
	public void testCuts() {
		// the filter does not cut, so the output is the input
		JsonFilterSubject.assertThat(filter).cuts("[1,2,3]", 7);

		AssertionError size = assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(filter).cuts("[1,2,3]", 6));
		assertThat(size).hasMessageThat().contains("output of size 7");

		// the truncated value is not in the input
		AssertionError value = assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(filter).cuts("""
			{"key":"abcdefghijklmnopqrstuvwxyz"}""", 100));
		assertThat(value).hasMessageThat().contains("not a prefix");

		// not JSON
		AssertionError output = assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(filter).cuts("[", 100));
		assertThat(output).hasMessageThat().contains("no output");
	}

	@Test
	public void testRefuses() {
		// not JSON
		JsonFilterSubject.assertThat(filter).refuses("[");

		AssertionError error = assertThrows(AssertionError.class, () -> JsonFilterSubject.assertThat(filter).refuses("[1,2,3]"));
		assertThat(error).hasMessageThat().contains("expected input to be refused");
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
