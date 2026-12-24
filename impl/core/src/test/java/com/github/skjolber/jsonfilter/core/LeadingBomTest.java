package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;

class LeadingBomTest {

	@Test
	void rejectBeforeWritingAnUnfilteredDocument() {
		for(boolean compact : new boolean[]{false, true}) {
			for(int size : new int[]{-1, 16}) {
				for(String path : List.of("$.password", "$..password")) {
					JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths(path)
							.withRemoveWhitespace(compact).withMaxSize(size).build();
					for(String json : List.of("\uFEFF{\"password\":123}", " \uFEFF [{\"password\":123}]")) {
						assertThat(filter.process(json)).isNull();
						assertThat(filter.process(json.getBytes(UTF_8))).isNull();

						String padded = "xx" + json + "yy";
						StringBuilder chars = new StringBuilder("log");
						assertThat(filter.process(padded.toCharArray(), 2, json.length(), chars)).isFalse();
						assertThat(chars.toString()).isEqualTo("log");

						ResizableByteArrayOutputStream bytes = new ResizableByteArrayOutputStream(32);
						bytes.write("log".getBytes(UTF_8));
						assertThat(filter.process(padded.getBytes(UTF_8), 2, json.getBytes(UTF_8).length, bytes)).isFalse();
						assertThat(bytes.toString(UTF_8)).isEqualTo("log");
					}
				}
			}
		}
	}

	@Test
	void keepBomInsideString() {
		JsonFilter filter = DefaultJsonLogFilterBuilder.anonymizeKeys("password");
		String json = "{\"note\":\"\uFEFF\",\"password\":123}";
		String expected = "{\"note\":\"\uFEFF\",\"password\":\"*\"}";
		assertThat(filter.process(json)).isEqualTo(expected);
		assertThat(filter.process(json.getBytes(UTF_8))).isEqualTo(expected.getBytes(UTF_8));
	}
}
