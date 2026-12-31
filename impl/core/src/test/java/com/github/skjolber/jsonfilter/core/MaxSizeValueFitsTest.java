package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;

/**
 * Values for which the output is within max size, although the input up to the end of the value (or of the whitespace
 * around it) is not.
 */

public class MaxSizeValueFitsTest {

	private static void assertFilter(JsonFilter filter, String input, String expected) {
		assertThat(filter.process(input)).isEqualTo(expected);
		assertThat(new String(filter.process(input.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8)).isEqualTo(expected);
	}

	private static DefaultJsonLogFilterBuilder builder(int maxStringLength, int maxSize) {
		return DefaultJsonLogFilterBuilder.newBuilder().withMaxStringLength(maxStringLength).withMaxSize(maxSize).withTruncateMessage("~T~");
	}

	@Test
	public void cutMovedBackToNotSplitEscape() {
		// the cut is at 16, but moved back to the start of the escaped surrogate pair
		String input = "{\"key\":\"[\\uD83D\\uDE00\\\"\"}";
		String expected = "{\"key\":\"[~T~14\"}";

		assertFilter(builder(8, 16).build(), input, expected);
		assertFilter(builder(8, 16).withAnonymizePaths("/x/y").build(), input, expected);
	}

	@Test
	public void cutMovedBackButStillTooLarge() {
		String input = "{\"key\":\"[\\uD83D\\uDE00\\\"\"}";

		assertFilter(builder(8, 15).build(), input, "{}");
		assertFilter(builder(8, 15).withAnonymizePaths("/x/y").build(), input, "{}");
	}

	@Test
	public void cutMovedBackInSkippedObject() {
		String input = "{\"a\":{\"a\":{\"key\":\"[\\uD83D\\uDE00\\\"\"}}}";
		String expected = "{\"a\":{\"a\":{\"key\":\"[~T~14\"}}}";

		assertFilter(builder(8, 28).build(), input, expected);
		assertFilter(builder(8, 28).withAnonymizePaths("/x/y").build(), input, expected);

		assertFilter(builder(8, 27).build(), input, "{\"a\":{\"a\":{}}}");
		assertFilter(builder(8, 27).withAnonymizePaths("/x/y").build(), input, "{\"a\":{\"a\":{}}}");
	}

	@Test
	public void whitespaceAfterLongValue() {
		String input = "{\"key\"  :\t\"fc2\" \n}";
		String expected = "{\"key\"  :\t\"fc2\"}";

		assertFilter(builder(0, 16).build(), input, expected);
		assertFilter(builder(0, 16).withAnonymizePaths("/x/y").build(), input, expected);
	}

	@Test
	public void whitespaceAfterTruncatedValue() {
		String input = "{\"k\":\"abcdefghijklmnop\"          ,\"m\":1}";
		String expected = "{\"k\":\"a~T~15\"}";

		assertFilter(builder(1, 15).build(), input, expected);
		assertFilter(builder(1, 15).withAnonymizePaths("/x/y").build(), input, expected);
	}

	@Test
	public void whitespaceBeforeColonInAnonymizedObject() {
		DefaultJsonLogFilterBuilder builder = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizeKeys("b").withRemoveWhitespace(true);

		String input = "{\"b\":{\"k\"    :null}}";
		assertFilter(builder.withMaxSize(15).build(), input, "{\"b\":{\"k\":\"*\"}}");
		assertFilter(builder.withMaxSize(14).build(), input, "{\"b\":{}}");
	}
}
