package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.base.DefaultJsonFilterMetrics;

public class MetricsCountTest {

	private static void assertMetrics(JsonFilter filter, String input, String expected, long maxStringLength, long maxSize) {
		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
		assertThat(filter.process(input, metrics)).isEqualTo(expected);
		assertThat(metrics.getMaxStringLength()).isEqualTo(maxStringLength);
		assertThat(metrics.getMaxSize()).isEqualTo(maxSize);

		metrics = new DefaultJsonFilterMetrics();
		assertThat(new String(filter.process(input.getBytes(StandardCharsets.UTF_8), metrics), StandardCharsets.UTF_8)).isEqualTo(expected);
		assertThat(metrics.getMaxStringLength()).isEqualTo(maxStringLength);
		assertThat(metrics.getMaxSize()).isEqualTo(maxSize);
	}

	@Test
	public void whitespaceAroundSingleValue() {
		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withRemoveWhitespace(true).withMaxStringLength(100).build();

		assertMetrics(filter, "  1  ", "1", 0, 4);
		assertMetrics(filter, "  1", "1", 0, 2);
		assertMetrics(filter, "1  ", "1", 0, 2);
	}

	private static DefaultJsonLogFilterBuilder builder(int maxSize) {
		return DefaultJsonLogFilterBuilder.newBuilder().withRemoveWhitespace(true).withMaxStringLength(1).withMaxSize(maxSize).withTruncateMessage("~T~");
	}

	@Test
	public void truncatedValueCutByMaxSize() {
		String input = "[\"t3 ]0/\"]";

		assertMetrics(builder(7).build(), input, "[]", 0, 8);
		assertMetrics(builder(7).withAnonymizePaths("/x/y").build(), input, "[]", 0, 8);

		// skipped by the path filter
		assertMetrics(builder(13).withAnonymizePaths("/x/y").build(), "{\"a\":{\"b\":\"t3 ]0/\"}}", "{\"a\":{}}", 0, 12);
	}

	@Test
	public void truncatedValueWithinMaxSize() {
		String input = "[\"t3 ]0/abcdefgh\",1234567890]";
		String expected = "[\"t~T~13\"]";

		assertMetrics(builder(12).build(), input, expected, 1, input.length() - expected.length());
		assertMetrics(builder(12).withAnonymizePaths("/x/y").build(), input, expected, 1, input.length() - expected.length());

		input = "{\"a\":{\"b\":\"t3 ]0/abcdefgh\",\"c\":1234567890}}";
		expected = "{\"a\":{\"b\":\"t~T~13\"}}";
		assertMetrics(builder(21).withAnonymizePaths("/x/y").build(), input, expected, 1, input.length() - expected.length());
	}
}
