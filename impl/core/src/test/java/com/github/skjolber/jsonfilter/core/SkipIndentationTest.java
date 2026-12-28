package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;

/**
 * Whitespace of all kinds and lengths within objects and arrays which are skipped or removed.
 */

public class SkipIndentationTest {

	private static final String[] WHITESPACE = {"", "\n", "\r\n", "\n\t", "\n ", "\n  ", "\n   ", "\n    ", "\n     ", "\n        ", "\n\n", " \n \n ", "\t"};

	private static String skipped(String space, String text) {
		return "{" + space + "\"x\" :" + space + "[" + space + "1" + space + "," + space + "\"" + text + "\"" + space + ",true" + space + "]" + space
				+ ",\"y\":{" + space + "}" + space + ",\"z\":[" + space + "]" + space + "}";
	}

	private static String document(String skipped, String value) {
		return "{\"a\":" + skipped + ",\"b\":[" + skipped + "],\"c\":" + value + "}";
	}

	private static void assertFilter(JsonFilter filter, String input, String expected) {
		assertThat(filter.process(input)).isEqualTo(expected);
		assertThat(new String(filter.process(input.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8)).isEqualTo(expected);
	}

	@Test
	public void skippedObjects() {
		for(String space : WHITESPACE) {
			String skipped = skipped(space, "line\\n æ");
			String input = document(skipped, "1");
			String expected = document(skipped, "\"*\"");

			assertFilter(DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths("/c").build(), input, expected);
			assertFilter(DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths("/c", "/d").build(), input, expected);
		}
	}

	@Test
	public void skippedObjectsWithLongStrings() {
		for(String space : WHITESPACE) {
			String input = document(skipped(space, "abcdefghijklmnopqrstuvwxyz"), "1");
			String expected = document(skipped(space, "abcde... + 21"), "\"*\"");

			assertFilter(DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths("/c").withMaxStringLength(5).build(), input, expected);
		}
	}

	@Test
	public void prunedObjectsAndArrays() {
		for(String space : WHITESPACE) {
			String skipped = skipped(space, "x");
			String input = document(skipped, "1");
			String expected = "{\"a\":\"x\",\"b\":\"x\",\"c\":1}";

			assertFilter(DefaultJsonLogFilterBuilder.newBuilder().withPrunePaths("/a", "/b").withPruneMessage("x").build(), input, expected);
			assertFilter(DefaultJsonLogFilterBuilder.newBuilder().withPruneKeys("a", "b").withPruneMessage("x").build(), input, expected);
		}
	}
}
