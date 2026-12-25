package com.github.skjolber.jsonfilter.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.Assert.assertNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.function.IntFunction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.DefaultJsonFilter;
import com.github.skjolber.jsonfilter.core.util.ByteArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayRangesFilter;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterMetrics;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterTest;
import com.github.skjolber.jsonfilter.test.Generator;
import com.github.skjolber.jsonfilter.test.cache.MaxSizeJsonFilterPair.MaxSizeJsonFilterFunction;

public class MaxSizeJsonFilterTest extends DefaultJsonFilterTest {

	private static class MustContrainMaxSizeJsonFilter extends MaxSizeJsonFilter {

		public MustContrainMaxSizeJsonFilter(int maxSize) {
			super(maxSize);
		}
		
		@Override
		protected boolean mustConstrainMaxSize(int length) {
			return true;
		}
	};
	
	public MaxSizeJsonFilterTest() throws Exception {
		super();
	}

	@Test
	public void testProcessBytesCopiesInputWhenDocumentFits() {
		String json = "{\"key\":\"value\",\"list\":[1,2,3]}";
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);

		MaxSizeJsonFilter filter = new MaxSizeJsonFilter(bytes.length);
		byte[] output = filter.process(bytes);
		assertArrayEquals(bytes, output);
		assertNotSame(bytes, output);

		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
		assertArrayEquals(bytes, filter.process(bytes, metrics));
		assertEquals(bytes.length, metrics.getInputSize());
		assertEquals(bytes.length, metrics.getOutputSize());

		// from an offset
		byte[] offsetBytes = ("xx" + json + "yy").getBytes(StandardCharsets.UTF_8);
		assertArrayEquals(bytes, filter.process(offsetBytes, 2, bytes.length));

		// one byte too long: filtered as before
		MaxSizeJsonFilter smaller = new MaxSizeJsonFilter(bytes.length - 1);
		ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(16);
		assertTrue(smaller.process(bytes, 0, bytes.length, stream));
		assertArrayEquals(stream.toByteArray(), smaller.process(bytes));
	}

	@Test
	public void testProcessStringReturnsInputWhenDocumentFits() {
		String json = "{\"key\":\"value\",\"list\":[1,2,3]}";

		MaxSizeJsonFilter filter = new MaxSizeJsonFilter(json.length());
		assertSame(json, filter.process(json));

		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
		assertSame(json, filter.process(json, metrics));
		assertEquals(json.length(), metrics.getInputSize());
		assertEquals(json.length(), metrics.getOutputSize());

		// one character too long: filtered as before
		MaxSizeJsonFilter smaller = new MaxSizeJsonFilter(json.length() - 1);
		assertEquals(smaller.process(json.toCharArray()), smaller.process(json));
		assertEquals(smaller.process(json.toCharArray(), new DefaultJsonFilterMetrics()), smaller.process(json, new DefaultJsonFilterMetrics()));
	}

	@Test
	@ResourceLock(value = "jackson")
	public void testMaxSize() throws IOException {
		validate("/json/maxSize/cve2006.json.gz.json", (size) -> new MaxSizeJsonFilter(size));
	}

	@Test
	public void testMarkToLimitIncludesSingleCharacterValueAtMark() {
		// the value right after an opening bracket starts at the mark
		assertMarkToLimit(2, "[1,2,3]", 2, 2, 1);
		assertMarkToLimit(7, "{\"a\":[1,2]}", 7, 7, 6);
		assertMarkToLimit(3, "[[1],[2]]", 3, 3, 2);
		// whitespace between the value and the cut
		assertMarkToLimit(2, "[1 ,2]", 3, 3, 1);
	}

	@Test
	public void testMarkToLimitExcludesValueAtMark() {
		// value beyond the max size limit
		assertMarkToLimit(-1, "[1,2,3]", 2, 1, 1);
		// value continues after the cut
		assertMarkToLimit(-1, "[12,3]", 2, 2, 1);
		// a comma mark never ends the output
		assertMarkToLimit(-1, "[1,]", 3, 4, 2);
	}

	@Test
	public void testSingleCharacterValueAfterOpeningBracket() {
		// kept if it fits
		assertMaxSize("{\"a\":[1]}", "{\"a\":[1,2]}", 9);
		assertMaxSize("[1]", "[1,2,3]", 3);
		assertMaxSize("[[1]]", "[[1],[2]]", 5);
		// dropped if it does not fit
		assertMaxSize("{\"a\":[]}", "{\"a\":[1,2]}", 8);
		assertMaxSize("[]", "[1,2,3]", 2);
	}

	private static void assertMarkToLimit(int expected, String json, int offset, int maxSizeLimit, int mark) {
		assertEquals(expected, MaxSizeJsonFilter.markToLimit(json.toCharArray(), offset, json.length(), maxSizeLimit, mark), json);
		assertEquals(expected, MaxSizeJsonFilter.markToLimit(json.getBytes(StandardCharsets.UTF_8), offset, json.length(), maxSizeLimit, mark), json);
	}

	private static void assertMaxSize(String expected, String json, int maxSize) {
		MaxSizeJsonFilter filter = new MaxSizeJsonFilter(maxSize);
		assertEquals(expected, filter.process(json), json);
		assertEquals(expected, new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8), json);
	}

	@Test
	public void testDeepStructure() throws IOException {
		validateDeepStructure( (size) -> new MaxSizeJsonFilter(size));
	}

	@Test
	public void testInvalidInput() throws Exception {
		String string = new String(Generator.generateDeepObjectStructure(1000, false), StandardCharsets.UTF_8);

		String broken = string.substring(0, string.length() / 2);
		
		MaxSizeJsonFilter filter = new MaxSizeJsonFilter(string.length());
		
		char[] brokenChars = broken.toCharArray();
		assertFalse(filter.process(brokenChars, 0, string.length(), new StringBuilder()));
		
		byte[] brokenBytes = broken.getBytes(StandardCharsets.UTF_8);
		assertFalse(filter.process(brokenBytes, 0, string.length(), new ResizableByteArrayOutputStream(128)));
		
		filter = new MaxSizeJsonFilter(brokenBytes.length);

		assertFalse(filter.process(new char[]{}, 0, string.length(), new StringBuilder()));
		
		assertFalse(filter.process(new byte[]{}, 0, string.length(), new ResizableByteArrayOutputStream(128)));
	}

	@Test
	public void testHasContent() {
		// whitespace and closing brackets are not content
		String json = "{\"a\":[1 \n\t\r ]}";
		char[] chars = json.toCharArray();
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);

		assertTrue(MaxSizeJsonFilter.hasContent(chars, 0, chars.length));
		assertTrue(MaxSizeJsonFilter.hasContent(bytes, 0, bytes.length));

		assertTrue(MaxSizeJsonFilter.hasContent(chars, 6, chars.length)); // the 1
		assertTrue(MaxSizeJsonFilter.hasContent(bytes, 6, bytes.length));

		assertFalse(MaxSizeJsonFilter.hasContent(chars, 7, chars.length));
		assertFalse(MaxSizeJsonFilter.hasContent(bytes, 7, bytes.length));

		// only before the limit
		assertFalse(MaxSizeJsonFilter.hasContent(" }1".toCharArray(), 0, 2));
		assertFalse(MaxSizeJsonFilter.hasContent(" }1".getBytes(StandardCharsets.UTF_8), 0, 2));

		// a comma, and non-ASCII
		assertTrue(MaxSizeJsonFilter.hasContent(" ,".toCharArray(), 0, 2));
		assertTrue(MaxSizeJsonFilter.hasContent(" ,".getBytes(StandardCharsets.UTF_8), 0, 2));
		assertTrue(MaxSizeJsonFilter.hasContent(" \u00e6".toCharArray(), 0, 2));
		assertTrue(MaxSizeJsonFilter.hasContent(" \u00e6".getBytes(StandardCharsets.UTF_8), 0, 3));
	}

	@Test
	public void passthrough_success() throws Exception {
		assertThat(new MaxSizeJsonFilter(-1)).hasPassthrough();
	}

	@Test
	public void testNonStructuralIsKept() {
		// there is no smaller valid document
		MaxSizeJsonFilter filter = new MaxSizeJsonFilter(2);
		for(String json : new String[] {"\"abc\"", "-1.5e3", "123456", "true", "false", "null"}) {
			assertEquals(json, filter.process(json));
			assertEquals(json, new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
		}
	}

	@Test
	public void exception_returns_false() throws Exception {
		assertFalse(new MaxSizeJsonFilter(-1).process(new char[] {}, 1, 1, new StringBuilder()));
		assertFalse(new MaxSizeJsonFilter(-1).process(new byte[] {}, 1, 1, new ResizableByteArrayOutputStream(128)));
	}

	@Test
	public void exception_leaves_output_untouched() throws Exception {
		// the output is written in one go at the end, so invalid input fails before anything is written:
		// fail in the metrics callback instead, after the output is written
		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics() {
			@Override
			public void onInput(int inputSize) {
				throw new IllegalStateException();
			}
		};
		String string = "{\"a\":\"b\",\"c\":[1,2],\"d\":\"eeeeeeeeeeeeeeeeeeee\"}";
		assertExceptionLeavesOutputUntouched(new MaxSizeJsonFilter(string.length() - 1), string, metrics);
	}

	@Test
	public void exception_offset_if_not_exceeded() throws Exception {
		assertNull(new MaxSizeJsonFilter(DEFAULT_MAX_SIZE).process(TRUNCATED));
		assertNull(new MaxSizeJsonFilter(DEFAULT_MAX_SIZE).process(TRUNCATED.getBytes(StandardCharsets.UTF_8)));
	}
	
	@Test
	public void maxSize() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMaxSizeJsonFilter(size);
		assertThat(maxSize, new DefaultJsonFilter()).hasMaxSize();
	}

	@Test
	public void testGrowSquareBrackets() throws Exception {
		// 35 levels of nesting forces the filter's bracket-tracking array to grow beyond its initial capacity.
		// A long leaf value ensures the size limit is reached during content processing, not before opening all brackets.
		byte[] jsonBytes = Generator.generateDeepObjectStructure(35, "x".repeat(500), false);
		String json = new String(jsonBytes, StandardCharsets.UTF_8);

		MustContrainMaxSizeJsonFilter filter = new MustContrainMaxSizeJsonFilter(400);
		StringBuilder output = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), output));

		ResizableByteArrayOutputStream byteOutput = new ResizableByteArrayOutputStream(512);
		assertTrue(filter.process(jsonBytes, 0, jsonBytes.length, byteOutput));
	}

	@Test
	public void testSkipLeadingWhitespace() {
		// four whitespace characters before the object, within a larger array
		String string = "xx \n\t {\"s\":123}yy";
		char[] chars = string.toCharArray();
		byte[] bytes = string.getBytes(StandardCharsets.UTF_8);
		int offset = 2;
		int limit = chars.length - 2;

		// the whitespace is skipped
		assertEquals(offset + 4, MaxSizeJsonFilter.skipLeadingWhitespace(chars, offset, limit));
		assertEquals(offset + 4, MaxSizeJsonFilter.skipLeadingWhitespace(bytes, offset, limit));
		// no whitespace
		assertEquals(offset + 4, MaxSizeJsonFilter.skipLeadingWhitespace(chars, offset + 4, limit));
		assertEquals(offset + 4, MaxSizeJsonFilter.skipLeadingWhitespace(bytes, offset + 4, limit));
		// nothing but whitespace
		assertEquals(offset, MaxSizeJsonFilter.skipLeadingWhitespace(chars, offset, offset + 4));
		assertEquals(offset, MaxSizeJsonFilter.skipLeadingWhitespace(bytes, offset, offset + 4));
	}

	@Test
	public void testSkipLeadingWhitespaceDeletesWhitespace() {
		String string = "xx \n\t {\"s\":123}yy";
		char[] chars = string.toCharArray();
		byte[] bytes = string.getBytes(StandardCharsets.UTF_8);
		int offset = 2;
		int length = chars.length - 4;

		CharArrayRangesFilter charFilter = new CharArrayRangesFilter(-1, length);
		assertEquals(offset + 4, MaxSizeJsonFilter.skipLeadingWhitespace(chars, offset, offset + length, charFilter));
		StringBuilder builder = new StringBuilder();
		charFilter.filter(chars, offset, length, builder);
		assertEquals("{\"s\":123}", builder.toString());

		ByteArrayRangesFilter byteFilter = new ByteArrayRangesFilter(-1, length);
		assertEquals(offset + 4, MaxSizeJsonFilter.skipLeadingWhitespace(bytes, offset, offset + length, byteFilter));
		ResizableByteArrayOutputStream output = new ResizableByteArrayOutputStream(32);
		byteFilter.filter(bytes, offset, length, output);
		assertEquals("{\"s\":123}", output.toString(StandardCharsets.UTF_8));

		// nothing is deleted if there is no whitespace
		charFilter = new CharArrayRangesFilter(-1, length);
		assertEquals(offset + 4, MaxSizeJsonFilter.skipLeadingWhitespace(chars, offset + 4, offset + length, charFilter));
		assertEquals(0, charFilter.getFilterIndex());

		byteFilter = new ByteArrayRangesFilter(-1, length);
		assertEquals(offset + 4, MaxSizeJsonFilter.skipLeadingWhitespace(bytes, offset + 4, offset + length, byteFilter));
		assertEquals(0, byteFilter.getFilterIndex());
	}

	@Test
	public void testLeadingWhitespaceWithinMaxSize() {
		assertLeadingWhitespaceWithinMaxSize(maxSize -> new MaxSizeJsonFilter(maxSize));
	}

	/**
	 * Assert that the whitespace before an object or array is left out if the document is over max size, and
	 * kept if it is not, for documents at an offset and output after existing content.
	 *
	 * @param filters filter for a max size, which leaves a field named a alone
	 */

	public static void assertLeadingWhitespaceWithinMaxSize(IntFunction<JsonFilter> filters) {
		// the document, and the document which is left if it does not fit
		for(String[] document : new String[][]{{"{\"a\":123}", "{}"}, {"[]", "[]"}}) {
			for(String trailing : new String[]{"", " \n"}) {
				String input = " \n\t " + document[0] + trailing;
				String padded = "xx" + input + "yy";

				for(int maxSize = 2; maxSize <= input.length(); maxSize++) {
					JsonFilter filter = filters.apply(maxSize);

					String message = "max size " + maxSize + " for " + input;

					String chars = filter.process(input);
					String bytes = new String(filter.process(input.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);

					StringBuilder builder = new StringBuilder("log");
					assertTrue(filter.process(padded.toCharArray(), 2, input.length(), builder), message);

					ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(32);
					stream.write("log".getBytes(StandardCharsets.UTF_8), 0, 3);
					assertTrue(filter.process(padded.getBytes(StandardCharsets.UTF_8), 2, input.length(), stream), message);

					for(String output : new String[]{chars, bytes, builder.substring(3), stream.toString(StandardCharsets.UTF_8).substring(3)}) {
						if(maxSize == input.length()) {
							// within max size
							assertEquals(input, output, message);
						} else {
							// over max size, so without the whitespace before the document
							String expected = document[0].length() <= maxSize ? document[0] : document[1];
							assertTrue(output.length() <= maxSize, message);
							// whitespace after the document is kept or left out
							assertEquals(expected, output.stripTrailing(), message);
						}
					}
					assertEquals("log", builder.substring(0, 3), message);
					assertEquals("log", stream.toString(StandardCharsets.UTF_8).substring(0, 3), message);
				}
			}
		}
	}

	/**
	 * Assert that a document which is within max size without the whitespace before it is still cut to max size
	 * when a prune message is longer than the value it replaces.
	 *
	 * @param filter filter with a max size of 45, which anonymizes s and prunes t
	 */

	public static void assertLeadingWhitespaceWithLongerReplacement(JsonFilter filter) {
		// 42 characters, and 48 when filtered
		String document = "{\"s\":1,\"t\":[1,2,3],\"u\":\"abcdefghijklmnop\"}";
		String input = " \n\t " + document;
		String expected = "{\"s\":\"*\",\"t\":\"[removed]\"}";

		// the same output as for the document without the whitespace
		assertEquals(expected, filter.process(document));
		assertEquals(expected, filter.process(input));
		assertEquals(expected, new String(filter.process(input.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));

		// 44 characters: within max size as input, and too large once filtered. It is cut like any other
		// document which does not fit, so its leading whitespace is left out too
		String within = "  " + document;
		assertEquals(expected, filter.process(within));
		assertEquals(expected, new String(filter.process(within.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
	}

}
