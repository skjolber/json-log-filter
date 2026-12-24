package com.github.skjolber.jsonfilter.core.ws;

import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.base.DefaultJsonFilterMetrics;
import com.github.skjolber.jsonfilter.core.DefaultJsonLogFilterBuilder;

class ScalarWhitespaceMetricsTest {

	@Test
	void whitespaceDoesNotCountAsASizeCut() {
		for(JsonFilter filter : List.of(
				DefaultJsonLogFilterBuilder.newBuilder().withRemoveWhitespace(true).withMaxStringLength(1).build(),
				DefaultJsonLogFilterBuilder.newBuilder().withRemoveWhitespace(true).withMaxStringLength(1).withMaxSize(4).withPruneKeys("x").build())) {
			check(filter, " 1 ", "1", 0);
			check(filter, " \t\"abcdefghijk\"\n", "\"a... + 10\"", 1);
		}
	}

	private static void check(JsonFilter filter, String input, String expected, int truncated) {
		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
		assertThat(filter.process(input, metrics)).isEqualTo(expected);
		assertThat(filter.process(input.getBytes(UTF_8), metrics)).isEqualTo(expected.getBytes(UTF_8));
		assertThat(metrics.getMaxSize()).isEqualTo(0);
		assertThat(metrics.getMaxStringLength()).isEqualTo(2 * truncated);
		assertThat(metrics.getInputSize()).isEqualTo(2 * input.length());
		assertThat(metrics.getOutputSize()).isEqualTo(2 * expected.length());
	}
}
