package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;

public class SeparatorInFieldNameTest {

	private static final String INPUT = "{\"user.email\":\"secret1\",\"a/b\":{\"c\":\"secret2\"}}";

	@Test
	public void pathWithBothSeparatorsIsRejected() {
		for(String path : new String[] {"/user.email", "$.a/b", "/a/b.c"}) {
			assertThrows(IllegalArgumentException.class, () -> DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths(path).build(), path);
			assertThrows(IllegalArgumentException.class, () -> DefaultJsonLogFilterBuilder.newBuilder().withPrunePaths(path).build(), path);
		}
	}

	@Test
	public void anyDepth() {
		String expected = "{\"user.email\":\"*\",\"a/b\":{\"c\":\"*\"}}";

		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths("//user.email", "$..a/b").build();
		assertThat(filter.process(INPUT)).isEqualTo(expected);
		assertThat(new String(filter.process(INPUT.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8)).isEqualTo(expected);
	}
}
