package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;

class MaxSizeLeadingWhitespaceTest {

	@Test
	void leaveSpaceForBothRootBrackets() {
		for(int size : new int[]{2, 4, 5, 6}) {
			for(JsonFilter filter : List.of(new MaxSizeJsonFilter(size), new MaxSizeFromEndJsonFilter(size),
					new CompositeMaxSizeJsonFilter(size), new MaxStringLengthMaxSizeJsonFilter(5, size),
					new AnyPathMaxSizeJsonFilter(size, -1, new String[]{"$..s"}, null),
					new PathMaxSizeMaxStringLengthJsonFilter(5, size, -1, new String[]{"$.s"}, null))) {
				check(filter, size, " \n\t {\"s\":123}", "{}");
				check(filter, size, " \n\t []", "[]");
			}
		}
	}

	private static void check(JsonFilter filter, int size, String input, String root) {
		String expected = input.substring(6 - size, 4) + root;
		String padded = "xx" + input + "yy";
		assertThat(filter.process(input)).isEqualTo(expected);
		assertThat(filter.process(input.getBytes(UTF_8))).isEqualTo(expected.getBytes(UTF_8));

		StringBuilder chars = new StringBuilder("log");
		assertThat(filter.process(padded.toCharArray(), 2, input.length(), chars)).isTrue();
		assertThat(chars.toString()).isEqualTo("log" + expected);

		ResizableByteArrayOutputStream bytes = new ResizableByteArrayOutputStream(32);
		bytes.write("log".getBytes(UTF_8));
		assertThat(filter.process(padded.getBytes(UTF_8), 2, input.length(), bytes)).isTrue();
		assertThat(bytes.toString(UTF_8)).isEqualTo("log" + expected);
	}
}
