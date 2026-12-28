package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.core.ws.RemoveWhitespaceNewlineStringJsonFilter;

/**
 * An empty document gives an empty output, whatever the configuration.
 */

public class EmptyDocumentTest {

	private static List<JsonFilter> filters() {
		List<JsonFilter> filters = new ArrayList<>();
		for(int i = 0; i < 32; i++) {
			DefaultJsonLogFilterBuilder builder = DefaultJsonLogFilterBuilder.newBuilder();
			if((i & 1) != 0) {
				builder.withRemoveWhitespace(true);
			}
			if((i & 2) != 0) {
				builder.withMaxStringLength(5);
			}
			if((i & 4) != 0) {
				builder.withMaxSize(100);
			}
			if((i & 8) != 0) {
				builder.withAnonymizeKeys("a");
			}
			if((i & 16) != 0) {
				builder.withPrunePaths("/b/c");
			}
			filters.add(builder.build());
		}
		filters.add(new RemoveWhitespaceNewlineStringJsonFilter());
		return filters;
	}

	@Test
	public void emptyDocument() {
		for(JsonFilter filter : filters()) {
			assertThat(filter.process("")).isEqualTo("");
			assertThat(filter.process(new byte[0])).isEqualTo(new byte[0]);
		}
	}

	@Test
	public void emptyDocumentWithinArray() {
		byte[] bytes = " {} ".getBytes(StandardCharsets.UTF_8);
		for(JsonFilter filter : filters()) {
			for(int offset = 0; offset <= bytes.length; offset++) {
				StringBuilder output = new StringBuilder("x");
				assertThat(filter.process(" {} ".toCharArray(), offset, 0, output)).isTrue();
				assertThat(output.toString()).isEqualTo("x");

				ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(16);
				assertThat(filter.process(bytes, offset, 0, stream)).isTrue();
				assertThat(stream.size()).isEqualTo(0);
			}
		}
	}

	@Test
	public void whitespaceOnly() {
		for(JsonFilter filter : filters()) {
			String expected = filter.isRemovingWhitespace() ? "" : " \n ";
			assertThat(filter.process(" \n ")).isEqualTo(expected);
			assertThat(new String(filter.process(" \n ".getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8)).isEqualTo(expected);
		}
	}

	@Test
	public void whitespaceOnlyWithinArray() {
		// the whitespace before the offset is not part of the document
		String array = "  \n  {}";
		byte[] bytes = array.getBytes(StandardCharsets.UTF_8);
		for(JsonFilter filter : filters()) {
			for(int offset = 0; offset <= 5; offset++) {
				for(int length = 0; offset + length <= 5; length++) {
					String expected = filter.isRemovingWhitespace() ? "" : array.substring(offset, offset + length);

					StringBuilder output = new StringBuilder("x");
					assertThat(filter.process(array.toCharArray(), offset, length, output)).isTrue();
					assertThat(output.toString()).isEqualTo("x" + expected);

					ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(16);
					assertThat(filter.process(bytes, offset, length, stream)).isTrue();
					assertThat(new String(stream.toByteArray(), StandardCharsets.UTF_8)).isEqualTo(expected);

					assertThat(new String(filter.process(bytes, offset, length), StandardCharsets.UTF_8)).isEqualTo(expected);
				}
			}
		}
	}
}
