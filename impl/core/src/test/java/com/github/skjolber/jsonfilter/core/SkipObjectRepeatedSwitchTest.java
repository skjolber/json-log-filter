package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.github.skjolber.jsonfilter.core.util.ByteArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayRangesFilter;

/**
 * {@code skipObject} holds the same {@code switch} three times, and which copy sees a character depends on how many
 * characters without a meaning of their own (colon, comma, digit, space) come before it. The three documents here are
 * the same but for the spaces after the colons, so that each value, each line feed and each end of an object is seen
 * by each of the three copies.
 */
public class SkipObjectRepeatedSwitchTest {

	private static final String NO_SPACE_AFTER_COLON = """
			{
			  "object":{"nested":{"number":1}},
			  "empty":{},
			  "string":"}{ \\" }",
			  "true":true,
			  "false":false,
			  "null":null,
			  "number":1,
			  "last":1}""";

	private static final String ONE_SPACE_AFTER_COLON = """
			{
			  "object": {"nested": {"number": 1}},
			  "empty": {},
			  "string": "}{ \\" }",
			  "true": true,
			  "false": false,
			  "null": null,
			  "number": 1,
			  "last": 1}""";

	private static final String TWO_SPACES_AFTER_COLON = """
			{
			  "object":  {"nested":  {"number":  1}},
			  "empty":  {},
			  "string":  "}{ \\" }",
			  "true":  true,
			  "false":  false,
			  "null":  null,
			  "number":  1,
			  "last":  1}""";

	static Stream<String> documents() {
		return Stream.of(NO_SPACE_AFTER_COLON, ONE_SPACE_AFTER_COLON, TWO_SPACES_AFTER_COLON);
	}

	@ParameterizedTest
	@MethodSource("documents")
	public void skipsToTheEndOfTheObjectForChars(String document) {
		// followed by more content, so that skipping too far does not go unnoticed
		char[] chars = (document + ",{}").toCharArray();

		assertThat(CharArrayRangesFilter.skipObject(chars, 0)).isEqualTo(document.length());
	}

	@ParameterizedTest
	@MethodSource("documents")
	public void skipsToTheEndOfTheObjectForBytes(String document) {
		byte[] bytes = (document + ",{}").getBytes(StandardCharsets.UTF_8);

		assertThat(ByteArrayRangesFilter.skipObject(bytes, 0)).isEqualTo(document.length());
	}
}
