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
			JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withPrunePaths(path)
					.withMaxSize(125).withMaxSizeMode(MaxSizeMode.STRICT).build();
			check(filter, input, expected);
		}
	}

	@Test
	void anonymizingCanOutgrowSavingsFromAnEarlierTruncation() {
		String input = "[\"12345678901234567890\",{\"s\":1},{\"s\":2},{\"s\":3}]";
		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withMaxStringLength(1).withAnonymizeKeys("s")
				.withAnonymizeMessage("redacted").withMaxSize(40).withMaxSizeMode(MaxSizeMode.STRICT).build();
		check(filter, input, "[\"1... + 19\",{\"s\":\"redacted\"},{}]");
	}

	@Test
	void lenientCanStopCheckingWhenTheRestOfTheInputFits() {
		String input = "[{\"s\":\"12345678901234567890\"}" + ",{\"s\":1}".repeat(12) + "]";
		String expected = "[{\"s\":\"[removed]\"}" + ",{\"s\":\"[removed]\"}".repeat(12) + "]";
		for(String path : List.of("$..s", "$.s")) {
			DefaultJsonLogFilterBuilder builder = DefaultJsonLogFilterBuilder.newBuilder().withPrunePaths(path).withMaxSize(125);
			check(builder.build(), input, expected);
			check(builder.withMaxSizeMode(MaxSizeMode.LENIENT).build(), input, expected);
		}
	}

	@Test
	void chooseModeBeforeScanningAnInputThatAlreadyFits() {
		String input = "{\"s\":1}";
		for(boolean compact : new boolean[]{false, true}) {
			for(String path : List.of("$..s", "$.s")) {
				DefaultJsonFilterFactory factory = new DefaultJsonFilterFactory();
				factory.setMaxSize(input.length());
				factory.setPrune(path);
				factory.setRemoveWhitespace(compact);
				assertThat(factory.getMaxSizeMode()).isEqualTo(MaxSizeMode.LENIENT);
				JsonFilter lenient = factory.newJsonFilter();
				factory.setMaxSizeMode(MaxSizeMode.STRICT);
				check(factory.newJsonFilter(), input, "{}");
				check(lenient, input, "{\"s\":\"[removed]\"}");
			}
		}
	}

	@Test
	void strictPreservesTrailingWhitespaceWhenItFits() {
		for(String path : List.of("$..s", "$.s")) {
			for(int limit : new int[]{21, Integer.MAX_VALUE - 1}) {
				JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withPrunePaths(path)
						.withMaxSize(limit).withMaxSizeMode(MaxSizeMode.STRICT).build();
				check(filter, "{\"s\":1}  ", "{\"s\":\"[removed]\"}  ");
			}
		}
	}

	@Test
	void strictMeasuresReplacementSizeInOutputUnits() {
		for(boolean compact : new boolean[]{false, true}) {
			for(String path : List.of("$..s", "$.s")) {
				JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths(path)
						.withAnonymizeMessage("界").withRemoveWhitespace(compact)
						.withMaxSizeMode(MaxSizeMode.STRICT).withMaxSize(9).build();
				assertThat(filter.process("{\"s\":0}")).isEqualTo("{\"s\":\"界\"}");
				assertThat(filter.process("{\"s\":0}".getBytes(UTF_8))).isEqualTo("{}".getBytes(UTF_8));
			}
		}
	}

	private static void check(JsonFilter filter, String input, String expected) {
		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
		assertThat(filter.process(input, metrics)).isEqualTo(expected);
		assertThat(metrics.getInputSize()).isEqualTo(input.length());
		assertThat(metrics.getOutputSize()).isEqualTo(expected.length());
		metrics = new DefaultJsonFilterMetrics();
		byte[] padded = ("xx" + input + "yy").getBytes(UTF_8);
		assertThat(filter.process(padded, 2, padded.length - 4, metrics)).isEqualTo(expected.getBytes(UTF_8));
		assertThat(metrics.getInputSize()).isEqualTo(input.getBytes(UTF_8).length);
		assertThat(metrics.getOutputSize()).isEqualTo(expected.getBytes(UTF_8).length);
	}
}
