package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.DefaultJsonFilterMetrics;

/**
 * The filters which know the output length make room for all of it before writing, so that the stream grows only once.
 */

public class ByteStreamCapacityTest {

	private static class CountingStream extends ResizableByteArrayOutputStream {

		private int grown;

		private CountingStream() {
			super(16);
		}

		@Override
		public void ensureCapacity(int minCapacity) {
			byte[] before = buf;
			super.ensureCapacity(minCapacity);
			if(before != buf) {
				grown++;
			}
		}
	}

	private static void assertGrowsOnce(JsonFilter filter) {
		// much more than one increment of the stream
		StringBuilder builder = new StringBuilder("[");
		for(int i = 0; i < 5000; i++) {
			builder.append("{\"a\":\"0123456789\",\"b\":\"0123456789012345678901234567890123456789\"},");
		}
		byte[] input = builder.append("1]").toString().getBytes(StandardCharsets.UTF_8);

		byte[] expected = filter.process(input);
		assertThat(expected).isNotNull();

		CountingStream stream = new CountingStream();
		assertThat(filter.process(input, 0, input.length, stream)).isTrue();
		assertThat(stream.toByteArray()).isEqualTo(expected);
		assertThat(stream.grown).isEqualTo(1);

		stream = new CountingStream();
		assertThat(filter.process(input, 0, input.length, stream, new DefaultJsonFilterMetrics())).isTrue();
		assertThat(stream.toByteArray()).isEqualTo(expected);
		assertThat(stream.grown).isEqualTo(1);
	}

	@Test
	public void maxStringLength() {
		assertGrowsOnce(DefaultJsonLogFilterBuilder.newBuilder().withMaxStringLength(20).build());
	}

	@Test
	public void paths() {
		assertGrowsOnce(DefaultJsonLogFilterBuilder.newBuilder().withAnonymizeKeys("a").build());
		assertGrowsOnce(DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths("/a").build());
		assertGrowsOnce(DefaultJsonLogFilterBuilder.newBuilder().withPrunePaths("/a").withMaxStringLength(20).build());
	}
}
