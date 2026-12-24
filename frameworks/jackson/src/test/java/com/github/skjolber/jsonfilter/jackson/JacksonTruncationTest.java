package com.github.skjolber.jsonfilter.jackson;

import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.base.DefaultJsonFilterMetrics;

class JacksonTruncationTest {

	@Test
	void multibyteSuffixMustFitTheByteBudget() {
		String input = "{\"x\":\"12345678901234567890\"}";
		String suffix = "界".repeat(10);
		String expected = "{\"x\":\"1" + suffix + "19\"}";
		for(boolean paths : new boolean[]{false, true}) {
			for(int limit : new int[]{27, 28, 40, 41}) {
				JacksonJsonLogFilterBuilder builder = JacksonJsonLogFilterBuilder.newBuilder()
						.withMaxStringLength(1).withTruncateMessage(suffix).withMaxSize(limit);
				if(paths) {
					builder.withPruneKeys("other");
				}
				JsonFilter filter = builder.build();
				DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
				assertThat(filter.process(input.getBytes(UTF_8), metrics)).isEqualTo((limit < 41 ? "{}" : expected).getBytes(UTF_8));
				assertThat(metrics.getMaxStringLength()).isEqualTo(limit < 41 ? 0 : 1);
				assertThat(filter.process(input)).isEqualTo(expected);
			}
		}
	}

	@Test
	void countOnlyValuesThatWereShortened() {
		String input = "[\"ab\",\"abcdefghijk\"]";
		String expected = "[\"ab\",\"a... + 10\"]";
		for(JsonFilter filter : List.of(
				new JacksonMaxStringLengthJsonFilter(1),
				new JacksonMaxSizeMaxStringLengthJsonFilter(1, 20),
				new JacksonAnyPathMaxStringLengthJsonFilter(1, new String[]{"$..x"}, null),
				new JacksonPathMaxStringLengthJsonFilter(1, new String[]{"$.x"}, null),
				new JacksonPathMaxSizeMaxStringLengthJsonFilter(1, 20, new String[]{"$.x"}, null))) {
			DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
			assertThat(filter.process(input, metrics)).isEqualTo(expected);
			assertThat(metrics.getMaxStringLength()).isEqualTo(1);
			assertThat(filter.process(input.getBytes(UTF_8), metrics)).isEqualTo(expected.getBytes(UTF_8));
			assertThat(metrics.getMaxStringLength()).isEqualTo(2);
		}
	}
}
