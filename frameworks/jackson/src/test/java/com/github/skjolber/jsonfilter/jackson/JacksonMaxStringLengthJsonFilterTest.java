package com.github.skjolber.jsonfilter.jackson;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.apache.commons.io.output.StringBuilderWriter;
import org.junit.jupiter.api.Test;

import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.DefaultJsonFilterMetrics;

public class JacksonMaxStringLengthJsonFilterTest extends AbstractDefaultJacksonJsonFilterTest {

	public JacksonMaxStringLengthJsonFilterTest() throws Exception {
		super(true);
	}

	@Test
	public void passthrough_success() throws Exception {
		assertThat(new JacksonMaxStringLengthJsonFilter(-1)).hasPassthrough();
	}

	@Test
	public void maxStringLength() throws Exception {
		assertThat(new JacksonMaxStringLengthJsonFilter(DEFAULT_MAX_STRING_LENGTH)).hasMaxStringLength(DEFAULT_MAX_STRING_LENGTH);
	}

	@Test
	public void testGetterMethods() {
		// Verify that getPruneJsonValue, getAnonymizeJsonValue, getTruncateStringValue return the configured values
		JacksonMaxStringLengthJsonFilter filter = new JacksonMaxStringLengthJsonFilter(10, "prune", "anon", "truncate");
		assertArrayEquals("prune".toCharArray(), filter.getPruneJsonValue());
		assertArrayEquals("anon".toCharArray(), filter.getAnonymizeJsonValue());
		assertArrayEquals("truncate".toCharArray(), filter.getTruncateStringValue());
	}

	@Test
	public void testNewTruncationBuilder() {
		char[] message = "... + ".toCharArray();
		// sized for one truncated value: the kept characters, the message, the number of removed characters and the quotes
		assertEquals(5 + message.length + 11 + 2, JacksonMaxStringLengthJsonFilter.newTruncationBuilder(5, message).capacity());
		// without max string length nothing is truncated, but the size must not overflow
		assertEquals(16 * 1024 + message.length + 11 + 2, JacksonMaxStringLengthJsonFilter.newTruncationBuilder(Integer.MAX_VALUE - 2, message).capacity());
	}

	@Test
	public void testTruncateValuesWithEscapes() throws Exception {
		// the builder is allocated for the first truncated value, grows for its escapes, and is reused for the next value
		String json = "{\"a\":\"" + "\\u0001".repeat(20) + "\",\"b\":\"" + "b".repeat(20) + "\",\"c\":\"c\"}";
		String expected = "{\"a\":\"\\u0001\\u0001\\u0001... + 17\",\"b\":\"bbb... + 17\",\"c\":\"c\"}";
		JacksonMaxStringLengthJsonFilter filter = new JacksonMaxStringLengthJsonFilter(3);
		assertEquals(expected, filter.process(json));
		assertEquals(expected, new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
	}

	@Test
	public void testProcessByteArrayResizableStream() throws Exception {
		// Verify process(byte[], int, int, ResizableByteArrayOutputStream, metrics) works correctly.
		// "value" (5 chars) with maxStringLength=3: the truncation message "val... + 2" is longer than
		// the original "value", so the filter writes the original string unchanged.
		String json = "{\"key\":\"value\"}";
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		JacksonMaxStringLengthJsonFilter filter = new JacksonMaxStringLengthJsonFilter(3);
		ResizableByteArrayOutputStream output = new ResizableByteArrayOutputStream(64);
		assertTrue(filter.process(bytes, 0, bytes.length, output, null));
		assertEquals("{\"key\":\"value\"}", new String(output.toByteArray(), StandardCharsets.UTF_8));
	}

	@Test
	public void testProcessByteArrayResizableStreamInvalidBounds() throws Exception {
		// Verify bounds check: bytes.length < offset + length returns false
		byte[] bytes = "{}".getBytes(StandardCharsets.UTF_8);
		JacksonMaxStringLengthJsonFilter filter = new JacksonMaxStringLengthJsonFilter(-1);
		ResizableByteArrayOutputStream output = new ResizableByteArrayOutputStream(64);
		assertFalse(filter.process(bytes, 0, bytes.length + 1, output, null));
	}

	@Test
	public void testProcessCharArrayInvalidBounds() throws Exception {
		// Verify chars.length < offset + length returns false in char[] process method
		JacksonMaxStringLengthJsonFilter filter = new JacksonMaxStringLengthJsonFilter(-1);
		assertFalse(filter.process(new char[]{'{'}, 0, 2, new StringBuilder(), null));
	}

	@Test
	public void testProcessByteArrayStringBuilderInvalidBounds() throws Exception {
		// Verify bytes.length < offset + length returns false in byte[]-to-StringBuilder process method
		JacksonMaxStringLengthJsonFilter filter = new JacksonMaxStringLengthJsonFilter(-1);
		assertFalse(filter.process(new byte[]{'{'}, 0, 2, new StringBuilder(), null));
	}

	@Test
	public void testSurrogatePairAtTruncationBoundary() throws Exception {
		// String where the char at position maxStringLength is a low surrogate (\uDE00).
		// "ABCDE" (5) + high surrogate \uD83D (index 5) + low surrogate \uDE00 (index 6) + "FGHIJKLMNOPQRSTU" (16) = 23 chars.
		// With maxStringLength=6, textCharacters[offset+6] == '\uDE00' triggers the isLowSurrogate branch,
		// keeping only 5 chars so the surrogate pair is not split; removed = 18.
		String value = "ABCDE\uD83D\uDE00FGHIJKLMNOPQRSTU";
		String json = "{\"key\":\"" + value + "\"}";
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		JacksonMaxStringLengthJsonFilter filter = new JacksonMaxStringLengthJsonFilter(6);
		ResizableByteArrayOutputStream output = new ResizableByteArrayOutputStream(256);
		assertTrue(filter.process(bytes, 0, bytes.length, output, null));
		assertEquals("{\"key\":\"ABCDE... + 18\"}", new String(output.toByteArray(), StandardCharsets.UTF_8));
	}

	@Test
	public void testUnpairedLowSurrogateAtTruncationBoundary() {
		// first in the value
		assertTruncated(0, "[\"\\uDC00abcdefghijklmnopqrstuvwx\"]", "[\"... + 25\"]");
		// after a character which is not a high surrogate, and so must be kept
		assertTruncated(1, "[\"A\\uDC00abcdefghijklmnopqrstuvwx\"]", "[\"A... + 25\"]");
		// a pair is not split
		assertTruncated(1, "[\"\\uD83D\\uDE00abcdefghijklmnopqrstuvwx\"]", "[\"... + 26\"]");
		assertTruncated(2, "[\"A\\uD83D\\uDE00abcdefghijklmnopqrstuvwx\"]", "[\"A... + 26\"]");
	}

	private static void assertTruncated(int maxStringLength, String input, String expected) {
		byte[] bytes = input.getBytes(StandardCharsets.UTF_8);
		for(JsonFilter filter : new JsonFilter[] {
				JacksonJsonLogFilterBuilder.newBuilder().withMaxStringLength(maxStringLength).build(),
				JacksonJsonLogFilterBuilder.newBuilder().withMaxStringLength(maxStringLength).withMaxSize(16).build()
			}) {
			assertEquals(expected, filter.process(input), filter.getClass().getSimpleName());
			assertEquals(expected, new String(filter.process(bytes), StandardCharsets.UTF_8), filter.getClass().getSimpleName());
		}
	}

	@Test
	public void testSizeMetrics() throws Exception {
		assertSizeMetrics(new JacksonMaxStringLengthJsonFilter(3), "{\"a\":\"secret\",\"b\":1,\"c\":{\"d\":true},\"e\":[1,2]}");
	}

	@Test
	public void testTruncatedLength() {
		char[] truncate = "... + ".toCharArray();

		// keep max string length
		char[] text = "xxabcdefghijklmnopqrstuvwxyzxx".toCharArray();
		assertEquals(5, JacksonMaxStringLengthJsonFilter.getTruncatedLength(text, 2, 26, 5, truncate));

		// do not split a surrogate pair: keep one less
		text = "xxABCDE😀FGHIJKLMNOPQRSTUxx".toCharArray();
		assertEquals(5, JacksonMaxStringLengthJsonFilter.getTruncatedLength(text, 2, 23, 6, truncate));

		// keep as is, as the truncate message and digits would not make the value shorter
		text = "xxabcdefghijkxx".toCharArray();
		assertEquals(-1, JacksonMaxStringLengthJsonFilter.getTruncatedLength(text, 2, 11, 5, truncate));

		// three characters removed: shorter with a message of one character, but not if that character is three bytes
		text = "xxabcdefghijklmnopqrstuvwxx".toCharArray();
		assertEquals(20, JacksonMaxStringLengthJsonFilter.getTruncatedLength(text, 2, 23, 20, 1));
		assertEquals(-1, JacksonMaxStringLengthJsonFilter.getTruncatedLength(text, 2, 23, 20, 3));
	}

	@Test
	public void testMultibyteTruncateMessageDoesNotMakeUtf8ValueLonger() {
		// the message is one character but three bytes, and three characters are removed:
		// the value gets shorter in characters, but longer in bytes, so in bytes it is kept as it is
		String json = "{\"x\":\"abcdefghijklmnopqrstuvw\",\"y\":1}";
		String truncated = "{\"x\":\"abcdefghijklmnopqrst…3\",\"y\":1}";
		for(JsonFilter filter : new JsonFilter[] {
				new JacksonMaxStringLengthJsonFilter(20, "prune", "anon", "…"),
				new JacksonAnyPathMaxStringLengthJsonFilter(20, new String[]{"$..z"}, null, "prune", "anon", "…"),
				new JacksonPathMaxStringLengthJsonFilter(20, new String[]{"$.z"}, null, "prune", "anon", "…")}) {
			DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
			assertEquals(truncated, filter.process(json, metrics));
			assertEquals(1, metrics.getMaxStringLength());

			metrics = new DefaultJsonFilterMetrics();
			assertEquals(json, new String(filter.process(json.getBytes(StandardCharsets.UTF_8), metrics), StandardCharsets.UTF_8));
			assertEquals(0, metrics.getMaxStringLength());
		}
	}

	@Test
	public void testMetricsCountOnlyTruncatedValues() {
		// "ab" is longer than max string length, but kept as it is, as the truncate message would make it longer
		String json = "[\"ab\",\"abcdefghijk\"]";
		String truncated = "[\"ab\",\"a... + 10\"]";
		for(JsonFilter filter : new JsonFilter[] {
				new JacksonMaxStringLengthJsonFilter(1),
				new JacksonMaxSizeMaxStringLengthJsonFilter(1, 20),
				new JacksonAnyPathMaxStringLengthJsonFilter(1, new String[]{"$..x"}, null),
				new JacksonPathMaxStringLengthJsonFilter(1, new String[]{"$.x"}, null),
				new JacksonPathMaxSizeMaxStringLengthJsonFilter(1, 20, new String[]{"$.x"}, null)}) {
			DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
			assertEquals(truncated, filter.process(json, metrics));
			assertEquals(1, metrics.getMaxStringLength());

			metrics = new DefaultJsonFilterMetrics();
			assertEquals(truncated, new String(filter.process(json.getBytes(StandardCharsets.UTF_8), metrics), StandardCharsets.UTF_8));
			assertEquals(1, metrics.getMaxStringLength());
		}
	}

	@Test
	public void testWriteMaxStringLengthEscapesUnpairedSurrogateInBytes() throws IOException {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try (JsonGenerator generator = new JsonFactory().createGenerator(output)) {
			writeMaxStringLength(UNPAIRED_SURROGATES, generator);
		}
		assertEquals(UNPAIRED_SURROGATES_TRUNCATED, output.toString(StandardCharsets.UTF_8));
	}

	@Test
	public void testWriteMaxStringLengthKeepsUnpairedSurrogateInChars() throws IOException {
		StringBuilder output = new StringBuilder();
		try (JsonGenerator generator = new JsonFactory().createGenerator(new StringBuilderWriter(output))) {
			writeMaxStringLength(UNPAIRED_SURROGATES, generator);
		}
		// as the character generator writes a string, and not longer than the input, which the max size filters rely on
		assertEquals(UNPAIRED_SURROGATES_TRUNCATED_CHARS, output.toString());
	}

	/** an escaped unpaired high and low surrogate, and an escaped surrogate pair, each in a value which is truncated after it */
	private static final String UNPAIRED_SURROGATES = "[\"ab\\uD83Dcdefghijklmnopqrstuvwxyz\",\"ab\\uDE00cdefghijklmnopqrstuvwxyz\",\"ab\\uD83D\\uDE00cdefghijklmnopqrstuvwxyz\"]";
	/** for UTF-8, the unpaired surrogates stay escaped, the pair is a character */
	private static final String UNPAIRED_SURROGATES_TRUNCATED = "[\"ab\\uD83Dcd... + 22\",\"ab\\uDE00cd... + 22\",\"ab\uD83D\uDE00c... + 23\"]";
	/** for characters, all are characters */
	private static final String UNPAIRED_SURROGATES_TRUNCATED_CHARS = "[\"ab\uD83Dcd... + 22\",\"ab\uDE00cd... + 22\",\"ab\uD83D\uDE00c... + 23\"]";

	private static void writeMaxStringLength(String json, JsonGenerator generator) throws IOException {
		char[] chars = json.toCharArray();
		StringBuilder builder = new StringBuilder();
		try (JsonParser parser = new JsonFactory().createParser(chars, 0, chars.length)) {
			while(parser.nextToken() != null) {
				if(parser.currentToken() == JsonToken.VALUE_STRING) {
					JacksonMaxStringLengthJsonFilter.writeMaxStringLength(parser, generator, builder, 5, "... + ".toCharArray());
				} else {
					JacksonEvents.copyCurrentEvent(parser, generator);
				}
			}
		}
	}

	@Test
	public void testProcessByteArrayResizableStreamException() throws Exception {
		// Verify catch block in process(byte[], ResizableByteArrayOutputStream) is hit when factory throws
		JsonFactory jsonFactory = mock(JsonFactory.class);
		when(jsonFactory.createGenerator(any(ResizableByteArrayOutputStream.class))).thenThrow(new RuntimeException());
		JacksonMaxStringLengthJsonFilter filter = new JacksonMaxStringLengthJsonFilter(-1, jsonFactory);
		ResizableByteArrayOutputStream output = new ResizableByteArrayOutputStream(64);
		byte[] json = "{}".getBytes(StandardCharsets.UTF_8);
		assertFalse(filter.process(json, 0, json.length, output, null));
	}
	
	@Test
	public void testConvenienceMethods() throws IOException {
		
		JsonFactory jsonFactory = mock(JsonFactory.class);
		when(jsonFactory.createGenerator(any(StringBuilderWriter.class))).thenThrow(new RuntimeException());
		when(jsonFactory.createGenerator(any(ByteArrayOutputStream.class))).thenThrow(new RuntimeException());
		
		testConvenienceMethods(
			new JacksonMaxStringLengthJsonFilter(-1) {
				public boolean process(final JsonParser parser, JsonGenerator generator, JsonFilterMetrics metrics) {
					return true;
				}
			}, 
			new JacksonMaxStringLengthJsonFilter(-1) {
				public boolean process(final JsonParser parser, JsonGenerator generator, JsonFilterMetrics metrics) {
					return false;
				}
			},
			new JacksonMaxStringLengthJsonFilter(-1, jsonFactory) {
				public boolean process(final JsonParser parser, JsonGenerator generator, JsonFilterMetrics metrics) {
					throw new RuntimeException();
				}
			}
		);
	}

	@Test
	public void testMultipleRootValuesAreRejected() {
		assertMultipleRootValuesRejected(new JacksonMaxStringLengthJsonFilter(-1));
	}

}
