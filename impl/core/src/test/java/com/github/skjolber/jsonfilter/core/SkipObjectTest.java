package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.github.skjolber.jsonfilter.core.util.ByteArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayRangesFilter;

/**
 * {@code skipObject} has a case for each kind of character within an object. These documents have all of them.
 */
public class SkipObjectTest {

	private static final String COMPACT = """
			{"object":{"nested":{"number":1}},"empty":{},"string":"}{ \\" }","true":true,"false":false,"null":null,"array":[{"a":-1.5e3},[],[{}]],"number":1234567890}""";

	private static final String PRETTY_PRINTED = """
			{
			  "object": {
			    "nested": {
			      "number": 1
			    }
			  },
			  "empty": {},
			  "string": "}{ \\" }",
			  "true": true,
			  "false": false,
			  "null": null,
			  "array": [
			    {
			      "a": -1.5e3
			    },
			    [],
			    [
			      {}
			    ]
			  ],
			  "number": 1234567890
			}""";

	static Stream<String> documents() {
		return Stream.of(COMPACT, PRETTY_PRINTED);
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
