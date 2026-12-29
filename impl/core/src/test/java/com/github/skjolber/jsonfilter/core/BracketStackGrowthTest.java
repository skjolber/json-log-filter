package com.github.skjolber.jsonfilter.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.core.ws.MaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.core.pp.Indent;
import com.github.skjolber.jsonfilter.core.pp.PrettyPrintingJsonFilter;

/** The bracket stacks of the max size filters start at 32 levels, and double, up to 500 levels. Pretty-printing only keeps the level. */
public class BracketStackGrowthTest {

	private static final int[] DEPTHS = {31, 32, 33, 63, 64, 65, 127, 128, 129, 255, 256, 257, 499};

	private static final String[] PATH = {"/x/y"};
	private static final String[] ANY_PATH = {"//y"};

	@Test
	public void testMaxSizeClosesMixedStructures() {
		for(int depth : DEPTHS) {
			// alternates between object and array, so a wrong level gives the wrong closing bracket
			StringBuilder open = new StringBuilder();
			for(int i = 0; i < depth; i++) {
				open.append(i % 3 == 0 ? "{\"a\":" : "[");
			}
			String structure = open.toString();
			String json = structure + "[1,2,3,\"" + "x".repeat(structure.length() * 3) + "\"]" + close(structure);

			// few to all levels, both below and above half the input length
			for(int maxSize : new int[] {structure.length() / 2, structure.length() + depth + 8, json.length() - 4}) {
				for(JsonFilter filter : getFilters(maxSize)) {
					String name = filter.getClass().getSimpleName() + " depth " + depth + " max size " + maxSize;
					assertCut(name, json, filter.process(json), maxSize);
					assertCut(name, json, new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8), maxSize);
				}
			}
		}
	}

	@Test
	public void testPrettyPrinting() {
		PrettyPrintingJsonFilter filter = new PrettyPrintingJsonFilter(Indent.newBuilder().build());
		for(int depth : new int[] {31, 32, 33, 499, 500, 501, 1000}) {
			StringBuilder open = new StringBuilder();
			for(int i = 0; i < depth; i++) {
				open.append(i % 3 == 0 ? "{\"a\":" : "[");
			}
			String json = open + "1" + close(open.toString());
			assertEquals(json, filter.process(json).replaceAll("\\s", ""));
			assertEquals(json, new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8).replaceAll("\\s", ""));
		}
	}

	@Test
	public void testMaxLevels() {
		for(String open : new String[] {"[", "{\"a\":"}) {
			String close = open.equals("[") ? "]" : "}";
			for(int depth : new int[] {500, 501, 502, 1000, 5000}) {
				// the cut is in the string, both below and above half the input length
				String structure = open.repeat(depth);
				for(int length : new int[] {structure.length() / 4, structure.length() * 4}) {
					String json = structure + "\"" + "x".repeat(length) + "\"" + close.repeat(depth);
					int maxSize = structure.length() + depth + 1;

					for(JsonFilter filter : getFilters(maxSize)) {
						assertMaxLevels(filter, json, depth);
					}
					assertMaxLevels(new MaxSizeFromEndJsonFilter(maxSize), json, depth);
				}
			}
		}
	}

	/** A deep subtree which is completed before the cut, or dropped by it, must not depend on the direction of the scan. */
	@Test
	public void testSameResultInBothDirections() {
		for(int depth : new int[] {499, 500, 501, 502, 600}) {
			String subtree = "[".repeat(depth) + "0" + "]".repeat(depth);
			String[] documents = {
				subtree,
				"[".repeat(depth) + "0" + "]".repeat(depth - 1) + ",1]",
				"[" + subtree + ",1,2]",
				"[1,2," + subtree + "]",
				"{\"a\":" + subtree + ",\"b\":" + subtree + "}"
			};
			for(String json : documents) {
				for(int maxSize = 2; maxSize < json.length(); maxSize++) {
					String expected = new MaxSizeJsonFilter(maxSize).process(json);
					String name = "depth " + depth + " max size " + maxSize + " length " + json.length();

					assertProcess(new MaxSizeFromEndJsonFilter(maxSize), json, expected, name);
					CompositeMaxSizeJsonFilter composite = new CompositeMaxSizeJsonFilter(maxSize);
					assertProcess(composite, json, expected, name);
					if(expected != null) {
						assertTrue(expected.length() <= maxSize, name);
					}
				}
			}
		}
	}

	/** Trailing whitespace makes the composite filter scan from the start. */
	@Test
	public void testTrailingWhitespaceDoesNotChangeResult() {
		String json = "[".repeat(501) + "0" + "]".repeat(500) + ",1]";
		String expected = "[".repeat(501) + "0" + "]".repeat(501);
		CompositeMaxSizeJsonFilter filter = new CompositeMaxSizeJsonFilter(1004);
		assertProcess(filter, json, expected, "from end");
		assertProcess(filter, json + " ".repeat(1003), expected, "from start");
	}

	/** A document which fits without its whitespace is not refused. */
	@Test
	public void testRemovedWhitespace() {
		String open = "[".repeat(501);
		String json = open + "0" + "]".repeat(501);
		// these skip the size limit if the document fits without the trailing whitespace
		for(JsonFilter filter : new JsonFilter[] {
				new MaxSizeRemoveWhitespaceJsonFilter(json.length()),
				new MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(32, json.length())}) {
			assertProcess(filter, json + " ", json, filter.getClass().getSimpleName() + " trailing");
		}

		// one more, so that the levels are not open at the limit
		int maxSize = json.length() + 1;
		for(JsonFilter filter : new JsonFilter[] {
				new MaxSizeRemoveWhitespaceJsonFilter(maxSize),
				new MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(-1, maxSize),
				new MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(32, maxSize),
				new PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(-1, maxSize, -1, PATH, null)}) {
			String name = filter.getClass().getSimpleName();
			assertProcess(filter, json, json, name);
			assertProcess(filter, json + "\n".repeat(2000), json, name + " trailing");
			assertProcess(filter, open + " 0 " + "]".repeat(501), json, name + " inside");
			assertProcess(filter, "[\n ".repeat(501) + "0" + "\n]".repeat(501), json, name + " inside");
		}
	}

	@Test
	public void testCompletedLevelsInAllFilters() {
		String subtree = "[".repeat(501) + "0" + "]".repeat(501);
		String json = "[" + subtree + ",\"" + "x".repeat(3000) + "\"]";
		String expected = "[" + subtree + "]";
		for(JsonFilter filter : getFilters(1500)) {
			assertProcess(filter, json, expected, filter.getClass().getSimpleName());
		}
	}

	private static void assertProcess(JsonFilter filter, String json, String expected, String name) {
		// with an offset
		String padded = "[[" + json + "]]";
		StringBuilder output = new StringBuilder();
		assertEquals(expected != null, filter.process(padded.toCharArray(), 2, json.length(), output), name);
		assertEquals(expected != null ? expected : "", output.toString(), name);

		ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(16);
		assertEquals(expected != null, filter.process(padded.getBytes(StandardCharsets.UTF_8), 2, json.length(), stream), name);
		assertEquals(expected != null ? expected : "", new String(stream.toByteArray(), StandardCharsets.UTF_8), name);
	}

	private static void assertMaxLevels(JsonFilter filter, String json, int depth) {
		String name = filter.getClass().getSimpleName() + " depth " + depth;
		StringBuilder output = new StringBuilder("x");
		ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(16);
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		if(depth <= 500) {
			assertNotNull(filter.process(json), name);
			assertNotNull(filter.process(bytes), name);
		} else {
			assertNull(filter.process(json), name);
			assertNull(filter.process(bytes), name);

			// no output is left
			assertFalse(filter.process(json.toCharArray(), 0, json.length(), output), name);
			assertEquals("x", output.toString(), name);
			assertFalse(filter.process(bytes, 0, bytes.length, stream), name);
			assertEquals(0, stream.size(), name);
		}
	}

	private static JsonFilter[] getFilters(int maxSize) {
		return new JsonFilter[] {
			new CompositeMaxSizeJsonFilter(maxSize),
			new MaxSizeJsonFilter(maxSize),
			new MaxStringLengthMaxSizeJsonFilter(-1, maxSize),
			new AnyPathMaxSizeJsonFilter(maxSize, -1, ANY_PATH, null),
			new PathMaxSizeMaxStringLengthJsonFilter(-1, maxSize, -1, PATH, null),
			new MaxSizeRemoveWhitespaceJsonFilter(maxSize),
			new MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(-1, maxSize),
			new PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(-1, maxSize, -1, PATH, null)
		};
	}

	private static void assertCut(String name, String json, String output, int maxSize) {
		assertTrue(output.length() <= maxSize, name);
		int end = output.length();
		while(end > 0 && (output.charAt(end - 1) == ']' || output.charAt(end - 1) == '}')) {
			end--;
		}
		String kept = output.substring(0, end);
		assertTrue(end > 0 && json.startsWith(kept), name);
		assertEquals(kept + close(kept), output, name);
	}

	/** Closing brackets for the open structures. There are no brackets within the strings. */
	private static String close(String json) {
		StringBuilder builder = new StringBuilder();
		for(int i = 0; i < json.length(); i++) {
			char c = json.charAt(i);
			if(c == '{' || c == '[') {
				builder.append(c == '{' ? '}' : ']');
			} else if(c == '}' || c == ']') {
				builder.setLength(builder.length() - 1);
			}
		}
		return builder.reverse().toString();
	}

}
