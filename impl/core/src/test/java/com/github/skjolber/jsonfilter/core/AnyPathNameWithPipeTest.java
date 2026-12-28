package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;

public class AnyPathNameWithPipeTest {

	private static final String INPUT = "{\"a|b\":1,\"a\":2,\"c\":{\"a|b\":3}}";

	private static void assertFilter(JsonFilter filter, String expected) {
		assertThat(filter.process(INPUT)).isEqualTo(expected);
		assertThat(new String(filter.process(INPUT.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8)).isEqualTo(expected);
	}

	@Test
	public void anonymize() {
		String expected = "{\"a|b\":\"*\",\"a\":2,\"c\":{\"a|b\":\"*\"}}";

		assertFilter(DefaultJsonLogFilterBuilder.newBuilder().withAnonymizeKeys("a|b").build(), expected);
		assertFilter(DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths("//a|b").build(), expected);
		assertFilter(DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths("$..a|b").build(), expected);
	}

	@Test
	public void prune() {
		String expected = "{\"a|b\":\"x\",\"a\":2,\"c\":{\"a|b\":\"x\"}}";

		assertFilter(DefaultJsonLogFilterBuilder.newBuilder().withPruneKeys("a|b").withPruneMessage("x").build(), expected);
		assertFilter(DefaultJsonLogFilterBuilder.newBuilder().withPrunePaths("//a|b").withPruneMessage("x").build(), expected);
		assertFilter(DefaultJsonLogFilterBuilder.newBuilder().withPrunePaths("$..a|b").withPruneMessage("x").build(), expected);
	}
}
