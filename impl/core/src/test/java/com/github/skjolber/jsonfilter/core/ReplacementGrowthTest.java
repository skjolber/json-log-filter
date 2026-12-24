package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.base.DefaultJsonFilterMetrics;

class ReplacementGrowthTest {

	@Test
	void prunesCanOutgrowSavingsFromAnEarlierPrune() {
		String input = "[{\"s\":\"12345678901234567890\"}" + ",{\"s\":1}".repeat(12) + "]";
		String expected = "[{\"s\":\"[removed]\"}" + ",{\"s\":\"[removed]\"}".repeat(5) + ",{}]";
		for(String path : List.of("$..s", "$.s")) {
			JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withPrunePaths(path).withMaxSize(125).build();
			check(filter, input, expected);
		}
	}

	@Test
	void anonymizingCanOutgrowSavingsFromAnEarlierTruncation() {
		String input = "[\"12345678901234567890\",{\"s\":1},{\"s\":2},{\"s\":3}]";
		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withMaxStringLength(1).withAnonymizeKeys("s")
				.withAnonymizeMessage("redacted").withMaxSize(40).build();
		check(filter, input, "[\"1... + 19\",{\"s\":\"redacted\"},{}]");
	}

	private static void check(JsonFilter filter, String input, String expected) {
		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
		assertThat(filter.process(input, metrics)).isEqualTo(expected);
		assertThat(metrics.getInputSize()).isEqualTo(input.length());
		assertThat(metrics.getOutputSize()).isEqualTo(expected.length());
		assertThat(filter.process(("xx" + input + "yy").getBytes(UTF_8), 2, input.length())).isEqualTo(expected.getBytes(UTF_8));
	}
}
