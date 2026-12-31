package com.github.skjolber.jsonfilter.jackson;

import static com.google.common.truth.Truth.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;

import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamWriteConstraints;
import tools.jackson.core.json.JsonFactory;

/**
 * The default limits of Jackson, and how to change them, as in the README.
 */

public class JacksonStreamReadConstraintsTest {

	private static void assertAccepted(JsonFilter filter, String document, boolean accepted) {
		String chars = filter.process(document);
		byte[] bytes = filter.process(document.getBytes(StandardCharsets.UTF_8));
		if(accepted) {
			assertThat(chars).isEqualTo(document);
			assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo(document);
		} else {
			assertThat(chars).isNull();
			assertThat(bytes).isNull();
		}
	}

	private static String levels(int levels) {
		return "[".repeat(levels) + "]".repeat(levels);
	}

	private static String digits(int digits) {
		return "[" + "1".repeat(digits) + "]";
	}

	private static String fieldName(int length) {
		return "{\"" + "a".repeat(length) + "\":1}";
	}

	@Test
	public void defaultLimits() {
		JsonFilter filter = JacksonJsonLogFilterBuilder.newBuilder().withAnonymizeKeys("password").build();

		assertAccepted(filter, levels(500), true);
		assertAccepted(filter, levels(501), false);
		assertAccepted(filter, digits(1000), true);
		assertAccepted(filter, digits(1001), false);
		assertAccepted(filter, fieldName(50_000), true);
		assertAccepted(filter, fieldName(50_001), false);
	}

	@Test
	public void fieldNameLengthIsInBytesForByteInput() {
		JsonFilter filter = JacksonJsonLogFilterBuilder.newBuilder().withAnonymizeKeys("password").build();

		// two bytes per character
		assertAccepted(filter, "{\"" + "\u00e9".repeat(25_000) + "\":1}", true);

		String document = "{\"" + "\u00e9".repeat(25_001) + "\":1}";
		assertThat(filter.process(document)).isEqualTo(document);
		assertThat(filter.process(document.getBytes(StandardCharsets.UTF_8))).isNull();

		document = "{\"" + "\u00e9".repeat(50_000) + "\":1}";
		assertThat(filter.process(document)).isEqualTo(document);
		assertThat(filter.process("{\"" + "\u00e9".repeat(50_001) + "\":1}")).isNull();
	}

	@Test
	public void customLimits() {
		JsonFactory factory = JsonFactory.builder()
				.streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(1000).build())
				.streamWriteConstraints(StreamWriteConstraints.builder().maxNestingDepth(1000).build())
				.build();

		JsonFilter filter = new JacksonAnyPathMaxStringLengthJsonFilter(-1, new String[] {"//password"}, null, factory);

		assertAccepted(filter, levels(1000), true);
		assertAccepted(filter, levels(1001), false);
		assertThat(filter.process("{\"password\":\"secret\"}")).isEqualTo("{\"password\":\"*\"}");
	}
}
