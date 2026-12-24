package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.DefaultJsonFilterMetrics;

class ReplacementGrowthTest {

	@Test
	void prunesCanOutgrowSavingsFromAnEarlierPrune() {
		String input = "[{\"s\":\"12345678901234567890\"}" + ",{\"s\":1}".repeat(12) + "]";
		String expected = "[{\"s\":\"[removed]\"}" + ",{\"s\":\"[removed]\"}".repeat(5) + ",{}]";
		for(String path : List.of("$..s", "$.s")) {
			JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withPrunePaths(path)
					.withMaxSize(125).build();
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

	@Test
	void factoryEnforcesLimitWhenInputAlreadyFits() {
		String input = "{\"s\":1}";
		for(boolean compact : new boolean[]{false, true}) {
			for(String path : List.of("$..s", "$.s")) {
				DefaultJsonFilterFactory factory = new DefaultJsonFilterFactory();
				factory.setMaxSize(input.length());
				factory.setPrune(path);
				factory.setRemoveWhitespace(compact);
				check(factory.newJsonFilter(), input, "{}");
			}
		}
	}

	@Test
	void preservesTrailingWhitespaceWhenItFits() {
		for(String path : List.of("$..s", "$.s")) {
			for(int limit : new int[]{21, Integer.MAX_VALUE - 1}) {
				JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withPrunePaths(path)
						.withMaxSize(limit).build();
				check(filter, "{\"s\":1}  ", "{\"s\":\"[removed]\"}  ");
			}
		}
	}

	@Test
	void measuresReplacementSizeInOutputUnits() {
		for(boolean compact : new boolean[]{false, true}) {
			for(String path : List.of("$..s", "$.s")) {
				JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths(path)
						.withAnonymizeMessage("界").withRemoveWhitespace(compact)
						.withMaxSize(9).build();
				assertThat(filter.process("{\"s\":0}")).isEqualTo("{\"s\":\"界\"}");
				assertThat(filter.process("{\"s\":0}".getBytes(UTF_8))).isEqualTo("{}".getBytes(UTF_8));
			}
		}
	}

	@Test
	void lastMatchLeavesOnlyASizeCut() {
		String prefix = "  {\"s\":1,\"values\":[12345,67890,12345,67890";
		String input = prefix + ",\"\\\"},]\"]}  ";
		String expected = prefix.replace("\"s\":1", "\"s\":\"*\"") + "]}";
		for(String path : List.of("$.s", "$..s")) {
			JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths(path)
					.withMaxPathMatches(1).withMaxSize(expected.length()).build();
			check(filter, input, expected);
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void dropsOnlyTheAnonymizedValuesThatDoNotFit(boolean compact) {
		String input = "{\"s\":[1,2,3,4]}";
		for(String path : List.of("$.s", "$..s")) {
			JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withRemoveWhitespace(compact).withAnonymizePaths(path)
					.withMaxSize(input.length()).build();
			DefaultJsonFilterMetrics metrics = check(filter, input, "{\"s\":[\"*\",\"*\"]}");
			assertThat(metrics.getAnonymize()).isEqualTo(2);
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void skipsAnEntirePrunedSubtreeWhenTheReplacementDoesNotFit(boolean compact) {
		String input = "{\"keep\":1,\"s\":{\"private\":[1,2,3]}}";
		for(String path : List.of("$.s", "$..s")) {
			JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withRemoveWhitespace(compact).withPrunePaths(path).withPruneMessage("x".repeat(24))
					.withMaxSize(input.length()).build();
			DefaultJsonFilterMetrics metrics = check(filter, input, "{\"keep\":1}");
			assertThat(metrics.getPrune()).isEqualTo(0);
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void discardsStringTruncationBeyondTheCut(boolean compact) {
		String input = "{\"s\":0,\"text\":\"a\\\"bcdefghijklmnopqrst\"}";
		String message = "x".repeat(24);
		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withRemoveWhitespace(compact).withAnonymizeKeys("s").withAnonymizeMessage(message)
				.withMaxStringLength(3).withMaxSize(input.length()).build();
		DefaultJsonFilterMetrics metrics = check(filter, input, "{\"s\":\"" + message + "\"}");
		assertThat(metrics.getAnonymize()).isEqualTo(1);
		assertThat(metrics.getMaxStringLength()).isEqualTo(0);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void closesDeeplyNestedArraysAndObjects(boolean compact) {
		String prefix = "{\"s\":0,\"items\":" + "[{\"a\":".repeat(20);
		String suffix = "}]".repeat(20) + "}";
		String input = prefix + "[1,2,3]" + suffix;
		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withRemoveWhitespace(compact).withAnonymizeKeys("s")
				.withMaxSize(input.length()).build();
		check(filter, input, prefix.replace("\"s\":0", "\"s\":\"*\"") + "[1,2]" + suffix);
	}

	@Test
	void compactOverflowKeepsTheExistingBufferAndOnlyCountsRetainedChanges() {
		String input = " {\"text\":\"abcdefghijklmnopqr\", \"hide\":0, \"s\":[1,2,3,4,5,6]}";
		String expected = "{\"text\":\"a... + 17\",\"hide\":\"[removed]\",\"s\":[\"masked\",\"masked\"]}";
		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withRemoveWhitespace(true)
				.withPruneKeys("hide").withAnonymizeKeys("s").withAnonymizeMessage("masked")
				.withMaxStringLength(1).withMaxSize(expected.length()).build();
		assertThat(input.length()).isAtMost(expected.length());

		String padded = "xx" + input + "yy";
		String prefix = "[\"previous\",";
		StringBuilder chars = new StringBuilder(prefix);
		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
		assertThat(filter.process(padded.toCharArray(), 2, input.length(), chars, metrics)).isTrue();
		assertThat(chars.toString()).isEqualTo(prefix + expected);
		checkCompactMetrics(metrics, input, expected);

		ResizableByteArrayOutputStream bytes = new ResizableByteArrayOutputStream(8);
		bytes.write(prefix.getBytes(UTF_8));
		metrics = new DefaultJsonFilterMetrics();
		assertThat(filter.process(padded.getBytes(UTF_8), 2, input.length(), bytes, metrics)).isTrue();
		assertThat(bytes.toString(UTF_8)).isEqualTo(prefix + expected);
		checkCompactMetrics(metrics, input, expected);
	}

	private static void checkCompactMetrics(DefaultJsonFilterMetrics metrics, String input, String expected) {
		assertThat(metrics.getInputSize()).isEqualTo(input.length());
		assertThat(metrics.getOutputSize()).isEqualTo(expected.length());
		assertThat(metrics.getMaxStringLength()).isEqualTo(1);
		assertThat(metrics.getPrune()).isEqualTo(1);
		assertThat(metrics.getAnonymize()).isEqualTo(2);
		assertThat(metrics.getMaxSize()).isGreaterThan(0);
	}

	@Test
	void compactOverflowSkipsEscapedQuotesAndDelimitersInTheReplacement() {
		String input = "{\"keep\":true,\"s\":0}";
		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withRemoveWhitespace(true)
				.withAnonymizeKeys("s").withAnonymizeMessage("a\\\",}][,b\\\\")
				.withMaxSize(input.length()).build();
		check(filter, input, "{\"keep\":true}");
	}

	@Test
	void keepsRawJsonReplacementsAtomic() {
		String input = "{\"keep\":true,\"s\":0}";
		for(boolean compact : new boolean[]{false, true}) {
			JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withRemoveWhitespace(compact)
					.withPruneKeys("s").withPruneRawJsonValue("{\"redacted\":true}")
					.withMaxSize(input.length() + 3).build();
			check(filter, input, "{\"keep\":true}");
		}
	}

	@Test
	void compactMetricsMeasureTheCutAfterGrowth() {
		String input = "[{\"k\":0},{\"k\":0}]";
		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withRemoveWhitespace(true)
				.withPruneKeys("k").withPruneRawJsonValue("{\"raw\":true}")
				.withMaxSize(25).build();
		DefaultJsonFilterMetrics metrics = check(filter, input, "[{\"k\":{\"raw\":true}},{}]");
		assertThat(metrics.getPrune()).isEqualTo(1);
		assertThat(metrics.getMaxSize()).isEqualTo(16);
	}

	@Test
	void largeLimitsWorkAtAnOffsetWithStructuredReplacements() {
		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withRemoveWhitespace(true)
				.withPruneKeys("s").withPruneRawJsonValue("{\"redacted\":true}")
				.withMaxSize(Integer.MAX_VALUE - 1).build();
		check(filter, "{\"s\":0}", "{\"s\":{\"redacted\":true}}");
	}

	@Test
	void rejectsACutOverlappingAReplacementOutsideTheInputSlice() {
		String input = "xx{\"key\":\"[re";
		String padded = input + "\"}";
		for(String path : List.of("$.key", "$..key")) {
			JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths(path)
					.withAnonymizeMessage("x".repeat(48)).withMaxPathMatches(1).withMaxSize(43).build();
			StringBuilder chars = new StringBuilder("prefix");
			assertThat(filter.process(padded.toCharArray(), 2, input.length() - 2, chars)).isFalse();
			assertThat(chars.toString()).isEqualTo("prefix");
			ResizableByteArrayOutputStream bytes = new ResizableByteArrayOutputStream(32);
			bytes.write("prefix".getBytes(UTF_8));
			assertThat(filter.process(padded.getBytes(UTF_8), 2, input.length() - 2, bytes)).isFalse();
			assertThat(bytes.toString(UTF_8)).isEqualTo("prefix");
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void matchesTheStandaloneBackwardFilterAfterReplacement(boolean compact) {
		String input = "{\"s\":0,\"items\":[ { \"key\" : [ 1 , 2 ] } ] }  ";
		DefaultJsonLogFilterBuilder builder = DefaultJsonLogFilterBuilder.newBuilder()
				.withAnonymizeKeys("s").withAnonymizeMessage("x".repeat(48)).withRemoveWhitespace(compact);
		String filtered = builder.build().process(input);
		for(int limit = input.length(); limit <= filtered.length(); limit++) {
			String expected = new MaxSizeFromEndJsonFilter(limit).process(filtered);
			check(builder.withMaxSize(limit).build(), input, expected);
		}
	}

	@Test
	void canTrimJustTheTrailingWhitespace() {
		String input = "{\"s\":0}    ";
		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizeKeys("s")
				.withMaxSize(input.length()).build();
		check(filter, input, "{\"s\":\"*\"}  ");
	}

	@Test
	void reserveNestedClosingBracketsAfterTheLastMatch() {
		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizeKeys("s")
				.withMaxPathMatches(1).withMaxStringLength(1).withMaxSize(18).build();
		check(filter, "{\"s\":0,\"t\":[\"x\",0]}", "{\"s\":\"*\",\"t\":[]}");
	}

	@Test
	void stringTruncationStillRunsAfterTheLastMatch() {
		String input = "{\"s\":0,\"text\":\"12345678901234567890\"}";
		String expected = "{\"s\":\"*\",\"text\":\"1... + 19\"}";
		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizeKeys("s")
				.withMaxPathMatches(1).withMaxStringLength(1).withMaxSize(expected.length() + 1).build();
		check(filter, input, expected);
	}

	private static DefaultJsonFilterMetrics check(JsonFilter filter, String input, String expected) {
		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
		assertThat(filter.process(input, metrics)).isEqualTo(expected);
		assertThat(metrics.getInputSize()).isEqualTo(input.length());
		assertThat(metrics.getOutputSize()).isEqualTo(expected.length());
		StringBuilder buffer = new StringBuilder("prefix");
		assertThat(filter.process(("xx" + input + "yy").toCharArray(), 2, input.length(), buffer)).isTrue();
		assertThat(buffer.toString()).isEqualTo("prefix" + expected);
		DefaultJsonFilterMetrics charMetrics = metrics;
		metrics = new DefaultJsonFilterMetrics();
		byte[] padded = ("xx" + input + "yy").getBytes(UTF_8);
		assertThat(filter.process(padded, 2, padded.length - 4, metrics)).isEqualTo(expected.getBytes(UTF_8));
		assertThat(metrics.getInputSize()).isEqualTo(input.getBytes(UTF_8).length);
		assertThat(metrics.getOutputSize()).isEqualTo(expected.getBytes(UTF_8).length);
		assertThat(metrics.getAnonymize()).isEqualTo(charMetrics.getAnonymize());
		assertThat(metrics.getPrune()).isEqualTo(charMetrics.getPrune());
		assertThat(metrics.getMaxStringLength()).isEqualTo(charMetrics.getMaxStringLength());
		return metrics;
	}
}
