package com.github.skjolber.jsonfilter.core.pp;

import static org.junit.Assert.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.apache.commons.io.IOUtils;

import org.junit.jupiter.api.Test;
import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.core.ws.RemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterTest;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterMetrics;
import com.github.skjolber.jsonfilter.test.Generator;
import com.github.skjolber.jsonfilter.test.cache.MaxSizeJsonFilterPair.MaxSizeJsonFilterFunction;

public class PrettyPrintingJsonFilterTest extends DefaultJsonFilterTest {

	public PrettyPrintingJsonFilterTest() throws Exception {
		super(false, true, true, true);
	}
	
	public PrettyPrintingJsonFilter getPrettyPrinter() {
		
		Indent ident = Indent.newBuilder().build();
		
		return new PrettyPrintingJsonFilter(ident);
	}

	private void assertPrettyPrinted(String json, String expected) {
		PrettyPrintingJsonFilter filter = getPrettyPrinter();

		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput, null));
		assertEquals(expected, charOutput.toString());

		byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);
		ResizableByteArrayOutputStream byteOutput = new ResizableByteArrayOutputStream(128);
		assertTrue(filter.process(jsonBytes, 0, jsonBytes.length, byteOutput, null));
		assertEquals(expected, byteOutput.toString(StandardCharsets.UTF_8));
	}

	@Test
	public void testInvalidInput() throws Exception {
		String string = new String(Generator.generateDeepObjectStructure(1000, true), StandardCharsets.UTF_8);

		String broken = string.substring(0, string.length() / 2);
		
		JsonFilter filter = getPrettyPrinter();

		char[] brokenChars = broken.toCharArray();
		assertFalse(filter.process(brokenChars, 0, string.length(), new StringBuilder()));
		
		byte[] brokenBytes = broken.getBytes(StandardCharsets.UTF_8);
		assertFalse(filter.process(brokenBytes, 0, string.length(), new ResizableByteArrayOutputStream(128)));
		
		filter = new RemoveWhitespaceJsonFilter();

		assertFalse(filter.process(new char[]{}, 0, string.length(), new StringBuilder()));
		
		assertFalse(filter.process(new byte[]{}, 0, string.length(), new ResizableByteArrayOutputStream(128)));
	}

	@Test
	public void passthrough_success() throws Exception {
		assertThat(getPrettyPrinter()).hasPassthrough();
	}

	@Test
	public void exception_returns_false() throws Exception {
		assertFalse(getPrettyPrinter().process(new char[] {}, 1, 1, new StringBuilder()));
		assertFalse(getPrettyPrinter().process(new byte[] {}, 1, 1, new ResizableByteArrayOutputStream(128)));
	}

	@Test
	public void exception_leaves_output_untouched() throws Exception {
		assertExceptionLeavesOutputUntouched(getPrettyPrinter(), UNTERMINATED_LAST_STRING);
	}

	@Test
	public void exception_offset_if_not_exceeded() throws Exception {
		assertNull(getPrettyPrinter().process(TRUNCATED));
		assertNull(getPrettyPrinter().process(TRUNCATED.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	public void testGrowSquareBracketsWithMetrics() throws Exception {
		// 35 levels of nesting forces the filter's bracket-tracking array to grow beyond its initial capacity in both char and byte paths.
		byte[] jsonBytes = Generator.generateDeepObjectStructure(35, false);
		String json = new String(jsonBytes, StandardCharsets.UTF_8);

		PrettyPrintingJsonFilter filter = getPrettyPrinter();
		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();

		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput, metrics));

		ResizableByteArrayOutputStream byteOutput = new ResizableByteArrayOutputStream(512);
		metrics = new DefaultJsonFilterMetrics();
		assertTrue(filter.process(jsonBytes, 0, jsonBytes.length, byteOutput, metrics));
	}

	@Test
	public void testMetrics() throws Exception {
		// input and output sizes, also when the output already holds content
		String json = "{\"a\":[1,2],\"b\":{\"c\":true}}";
		byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);

		PrettyPrintingJsonFilter filter = getPrettyPrinter();

		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
		StringBuilder charOutput = new StringBuilder("[");
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput, metrics));
		assertEquals(json.length(), metrics.getInputSize());
		assertEquals(charOutput.length() - 1, metrics.getOutputSize());

		metrics = new DefaultJsonFilterMetrics();
		ResizableByteArrayOutputStream byteOutput = new ResizableByteArrayOutputStream(128);
		byteOutput.write('[');
		assertTrue(filter.process(jsonBytes, 0, jsonBytes.length, byteOutput, metrics));
		assertEquals(jsonBytes.length, metrics.getInputSize());
		assertEquals(byteOutput.size() - 1, metrics.getOutputSize());
	}

	@Test
	public void testWhitespaceInInput() throws Exception {
		// Input JSON with structural whitespace — covers the `chars[offset] <= 0x20` path
		PrettyPrintingJsonFilter filter = getPrettyPrinter();
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/prettyPrint/objectKeyExtraSpaces.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);

		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput, null));
		assertEquals("{\n  \"key\": \"value\"\n}", charOutput.toString());

		ResizableByteArrayOutputStream byteOutput = new ResizableByteArrayOutputStream(128);
		assertTrue(filter.process(jsonBytes, 0, jsonBytes.length, byteOutput, null));
		assertEquals("{\n  \"key\": \"value\"\n}", byteOutput.toString(StandardCharsets.UTF_8));
	}

	@Test
	public void testObjectValueEndingWithEscapedBackslash() throws Exception {
		// a string which ends with an escaped backslash, like "x\\", ends at its closing quote
		assertPrettyPrinted("{\"a\":\"x\\\\\",\"b\":1}", "{\n  \"a\": \"x\\\\\",\n  \"b\": 1\n}");
	}

	@Test
	public void testArrayValueEndingWithEscapedBackslash() throws Exception {
		// the whitespace inside the next string is kept
		assertPrettyPrinted("[\"a\\\\\",\"b c\\\"d\"]", "[\n  \"a\\\\\",\n  \"b c\\\"d\"\n]");
	}

	@Test
	public void testKeyEndingWithEscapedBackslash() throws Exception {
		assertPrettyPrinted("{\"a\\\\\":\"b c\"}", "{\n  \"a\\\\\": \"b c\"\n}");
	}

	@Test
	public void testValueEndingWithTwoEscapedBackslashes() throws Exception {
		assertPrettyPrinted("[\"x\\\\\\\\\",\"b c\"]", "[\n  \"x\\\\\\\\\",\n  \"b c\"\n]");
	}

	@Test
	public void testValueEndingWithEscapedBackslashAndQuote() throws Exception {
		// an escaped backslash followed by an escaped quote: the string does not end at the escaped quote
		assertPrettyPrinted("[\"a\\\\\\\"\",\"b c\"]", "[\n  \"a\\\\\\\"\",\n  \"b c\"\n]");
	}

	@Test
	public void testEmptyArray() throws Exception {
		// JSON with empty array [] — covers the empty-array shortcut in the second switch
		PrettyPrintingJsonFilter filter = getPrettyPrinter();
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/prettyPrint/objectEmptyArray.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);

		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput, null));
		assertEquals("{\n  \"arr\": []\n}", charOutput.toString());

		ResizableByteArrayOutputStream byteOutput = new ResizableByteArrayOutputStream(128);
		assertTrue(filter.process(jsonBytes, 0, jsonBytes.length, byteOutput, null));
		assertEquals("{\n  \"arr\": []\n}", byteOutput.toString(StandardCharsets.UTF_8));
	}

	@Test
	public void testEmptyArrayWithWhitespace() throws Exception {
		// JSON with empty array containing whitespace [ ] — covers the while loop in empty-array detection
		PrettyPrintingJsonFilter filter = getPrettyPrinter();
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/prettyPrint/objectEmptyArraySpace.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);

		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput, null));
		assertEquals("{\n  \"arr\": []\n}", charOutput.toString());

		ResizableByteArrayOutputStream byteOutput = new ResizableByteArrayOutputStream(128);
		assertTrue(filter.process(jsonBytes, 0, jsonBytes.length, byteOutput, null));
		assertEquals("{\n  \"arr\": []\n}", byteOutput.toString(StandardCharsets.UTF_8));
	}

	@Test
	public void testEmptyObject() throws Exception {
		// JSON with empty object {} — kept on one line, like an empty array
		PrettyPrintingJsonFilter filter = getPrettyPrinter();
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/prettyPrint/objectEmptyObject.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);

		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput, null));
		assertEquals("{\n  \"obj\": {}\n}", charOutput.toString());

		ResizableByteArrayOutputStream byteOutput = new ResizableByteArrayOutputStream(128);
		assertTrue(filter.process(jsonBytes, 0, jsonBytes.length, byteOutput, null));
		assertEquals("{\n  \"obj\": {}\n}", byteOutput.toString(StandardCharsets.UTF_8));
	}

	@Test
	public void testEmptyObjectWithWhitespace() throws Exception {
		// JSON with empty object containing whitespace { } — covers the while loop in empty-object detection
		PrettyPrintingJsonFilter filter = getPrettyPrinter();
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/prettyPrint/objectEmptyObjectSpace.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);

		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput, null));
		assertEquals("{\n  \"obj\": {}\n}", charOutput.toString());

		ResizableByteArrayOutputStream byteOutput = new ResizableByteArrayOutputStream(128);
		assertTrue(filter.process(jsonBytes, 0, jsonBytes.length, byteOutput, null));
		assertEquals("{\n  \"obj\": {}\n}", byteOutput.toString(StandardCharsets.UTF_8));
	}

	@Test
	public void testNonAsciiBytes() throws Exception {
		// JSON with non-ASCII UTF-8 character ('é') — covers the `chars[offset] < 0` path in the byte variant
		PrettyPrintingJsonFilter filter = getPrettyPrinter();
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/prettyPrint/objectKeyCafe.json"));

		ResizableByteArrayOutputStream byteOutput = new ResizableByteArrayOutputStream(128);
		assertTrue(filter.process(jsonBytes, 0, jsonBytes.length, byteOutput, null));
		assertEquals("{\n  \"key\": \"caf\u00e9\"\n}", byteOutput.toString(StandardCharsets.UTF_8));
	}

	@Test
	public void outputSizeIsLimitedForManyLevels() {
		int levels = 20_000;
		String json = "[".repeat(levels) + "]".repeat(levels);

		PrettyPrintingJsonFilter filter = new PrettyPrintingJsonFilter(Indent.newBuilder().build());

		String chars = filter.process(json);
		String bytes = new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);

		// line break, indent and bracket
		assertTrue(chars.length() <= json.length() * (1 + 2 * (Indent.DEFAULT_MAX_LEVELS - 1) + 1));
		assertEquals(json, chars.replaceAll("\\s", ""));
		assertEquals(chars, bytes);
	}

	@Test
	public void outputSizeIsLimitedByMaxLevels() {
		int levels = 20_000;
		int maxLevels = 4;
		String json = "[".repeat(levels) + "]".repeat(levels);

		PrettyPrintingJsonFilter filter = new PrettyPrintingJsonFilter(Indent.newBuilder().withMaxLevels(maxLevels).build());

		String chars = filter.process(json);
		String bytes = new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);

		// line break, indent and bracket
		assertTrue(chars.length() <= json.length() * (1 + 2 * (maxLevels - 1) + 1));
		assertTrue(chars.contains("\n" + "  ".repeat(maxLevels - 1) + "["));
		assertFalse(chars.contains("  ".repeat(maxLevels)));
		assertEquals(json, chars.replaceAll("\\s", ""));
		assertEquals(chars, bytes);
	}
}
