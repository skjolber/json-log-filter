package com.github.skjolber.jsonfilter.jackson;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.spy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.DefaultJsonFilterMetrics;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterTest;

public abstract class AbstractDefaultJacksonJsonFilterTest extends DefaultJsonFilterTest {

	public AbstractDefaultJacksonJsonFilterTest(boolean includePrettyPrinting) throws Exception {
		super(false, includePrettyPrinting, false);
	}

	// the first root value is short, so that max size filters also read the start of the second root value
	protected final String multipleRootValues = readResource("/rootValues/multiple/objects.json");

	public void assertMultipleRootValuesRejected(JacksonJsonFilter filter) {
		// rejected, leaving the output as it was
		String prefix = "PREFIX|";

		StringBuilder fromChars = new StringBuilder(prefix);
		assertFalse(filter.process(multipleRootValues.toCharArray(), 0, multipleRootValues.length(), fromChars));
		assertEquals(prefix, fromChars.toString());

		byte[] bytes = multipleRootValues.getBytes(StandardCharsets.UTF_8);

		ResizableByteArrayOutputStream fromBytes = new ResizableByteArrayOutputStream(128);
		fromBytes.write(prefix.getBytes(StandardCharsets.UTF_8));
		assertFalse(filter.process(bytes, 0, bytes.length, fromBytes));
		assertEquals(prefix, fromBytes.toString(StandardCharsets.UTF_8));

		StringBuilder fromBytesToChars = new StringBuilder(prefix);
		assertFalse(filter.process(bytes, 0, bytes.length, fromBytesToChars));
		assertEquals(prefix, fromBytesToChars.toString());
	}
	
	/**
	 * A raw unpaired surrogate is a single character of a char[] input. In the kept part of a truncated value it is written as it is,
	 * as the character generator does, so the output is not longer than the input: also when the input is within the max size, where
	 * the size of the output is not checked, and when it is not, where the input size is the estimate.
	 *
	 * @param filter filter with max string length 4 and max size 16
	 */

	public void assertUnpairedSurrogateInTruncatedValueWithinMaxSize(JacksonJsonFilter filter) {
		String surrogates = String.valueOf((char) 0xD83D).repeat(4);
		String expected = "[\"" + surrogates + "... + 8\"]";
		for(String json : new String[] {"[\"" + surrogates + "abcdefgh\"]", "[\"" + surrogates + "abcdefgh\"] "}) { // within the max size, and not
			assertEquals(expected, filter.process(json), json);

			StringBuilder output = new StringBuilder();
			assertTrue(filter.process(json.toCharArray(), 0, json.length(), output), json);
			assertEquals(expected, output.toString(), json);
		}
	}

	@FunctionalInterface
	public interface TruncateMessageMaxSizeFilterFunction {
		JacksonJsonFilter getFilter(int maxStringLength, int maxSize, String truncateMessage);
	}

	/**
	 * A truncate message can take more bytes than characters. For UTF-8 output a value is kept as it is if truncating it
	 * would make it longer, so that a document within max size is not cut, and the input size holds as the estimate.
	 *
	 * @param function filter for a max string length, max size and truncate message
	 */

	public void assertMultibyteTruncateMessageWithinMaxSize(TruncateMessageMaxSizeFilterFunction function) {
		// ten characters, 30 bytes: the 28 byte document would be 41 bytes with the value truncated
		String message = "界".repeat(10);
		String json = "{\"x\":\"12345678901234567890\"}";
		String truncated = "{\"x\":\"1" + message + "19\"}";
		for(int maxSize : new int[] {27, 28, 40, 41}) {
			JacksonJsonFilter filter = function.getFilter(1, maxSize, message);

			DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
			assertEquals(maxSize < 28 ? "{}" : json, new String(filter.process(json.getBytes(StandardCharsets.UTF_8), metrics), StandardCharsets.UTF_8), "max size " + maxSize);
			assertEquals(0, metrics.getMaxStringLength(), "max size " + maxSize);

			assertEquals(truncated, filter.process(json), "max size " + maxSize);
		}

		// one character, three bytes: the document fits as it is, and nothing after the value is left out
		json = "{\"x\":\"abcdefghijklmnopqrstuvw\",\"y\":1}";
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		JacksonJsonFilter filter = function.getFilter(20, bytes.length, "…");
		assertEquals(json, new String(filter.process(bytes), StandardCharsets.UTF_8));
		assertEquals("{\"x\":\"abcdefghijklmnopqrst…3\",\"y\":1}", filter.process(json));

		// and an incomplete document is rejected
		assertNull(function.getFilter(20, bytes.length - 1, "…").process(json.substring(0, json.length() - 1).getBytes(StandardCharsets.UTF_8)));
	}

	public void testConvenienceMethods(JacksonJsonFilter successFilter, JacksonJsonFilter failureFilter, JacksonJsonFilter brokenFactory) throws IOException {
		// larger than the smallest max size, so that a max size filter does not just copy the document
		byte[] jsonBytes = new byte[] {'{', ' ', '}'};
		char[] jsonChars = new char[] {'{', ' ', '}'};
		
		// returns true
		assertTrue(successFilter.process(jsonBytes, 0, 3, new StringBuilder()));
		assertTrue(successFilter.process(jsonChars, 0, 3, new StringBuilder()));

		assertTrue(successFilter.process(jsonBytes, new StringBuilder()));
		assertTrue(successFilter.process(jsonBytes, new StringBuilder(), new DefaultJsonFilterMetrics()));

		assertFalse(failureFilter.process(jsonBytes, 0, 3, new StringBuilder()));
		assertFalse(failureFilter.process(jsonChars, 0, 3, new StringBuilder()));
		
		assertFalse(brokenFactory.process(jsonBytes, 0, 3, new StringBuilder()));
		assertFalse(brokenFactory.process(jsonChars, 0, 3, new StringBuilder()));
	}

	/**
	 * Check that the input and output size metrics match the input and the output written,
	 * for char[] input, byte[] input to a StringBuilder and byte[] input to a stream.
	 * The outputs already hold content.
	 */

	public static void assertSizeMetrics(JacksonJsonFilter filter, String json) {
		char[] chars = json.toCharArray();
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);

		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
		StringBuilder builder = new StringBuilder("[");
		assertTrue(filter.process(chars, 0, chars.length, builder, metrics));
		assertEquals(chars.length, metrics.getInputSize());
		assertEquals(builder.length() - 1, metrics.getOutputSize());

		metrics = new DefaultJsonFilterMetrics();
		builder = new StringBuilder("[");
		assertTrue(filter.process(bytes, 0, bytes.length, builder, metrics));
		assertEquals(bytes.length, metrics.getInputSize());
		assertEquals(builder.length() - 1, metrics.getOutputSize());

		metrics = new DefaultJsonFilterMetrics();
		ResizableByteArrayOutputStream output = new ResizableByteArrayOutputStream(128);
		output.write('[');
		assertTrue(filter.process(bytes, 0, bytes.length, output, metrics));
		assertEquals(bytes.length, metrics.getInputSize());
		assertEquals(output.size() - 1, metrics.getOutputSize());
	}

	/**
	 * Check the max size metric, the size of the input left out, for char[] and byte[] input, also as a slice
	 * of a larger array.
	 */

	public static void assertMaxSizeMetric(JacksonJsonFilter filter, String json, String expectedOutput, int expected) {
		String padding = "]]}\"x";
		char[] chars = (padding + json + padding).toCharArray();
		byte[] bytes = (padding + json + padding).getBytes(StandardCharsets.UTF_8);
		int offset = padding.length();

		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
		StringBuilder builder = new StringBuilder();
		assertTrue(filter.process(chars, offset, json.length(), builder, metrics));
		assertEquals(expectedOutput, builder.toString());
		assertEquals(expected, metrics.getMaxSize());

		metrics = new DefaultJsonFilterMetrics();
		builder = new StringBuilder();
		assertTrue(filter.process(bytes, offset, json.length(), builder, metrics));
		assertEquals(expectedOutput, builder.toString());
		assertEquals(expected, metrics.getMaxSize());

		metrics = new DefaultJsonFilterMetrics();
		ResizableByteArrayOutputStream output = new ResizableByteArrayOutputStream(128);
		assertTrue(filter.process(bytes, offset, json.length(), output, metrics));
		assertEquals(expectedOutput, output.toString(StandardCharsets.UTF_8));
		assertEquals(expected, metrics.getMaxSize());
	}

	private JacksonJsonFilter getFilter(JacksonJsonFilter filter) throws IOException {
		JacksonJsonFilter successFilter = spy(filter);
		
		doCallRealMethod().when(successFilter).process(any(byte[].class), any(int.class), any(int.class), any(StringBuilder.class));
		doCallRealMethod().when(successFilter).process(any(byte[].class), any(int.class), any(int.class), any(StringBuilder.class));
		return successFilter;
	}	
}
