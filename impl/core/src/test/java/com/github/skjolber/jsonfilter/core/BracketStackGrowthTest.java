package com.github.skjolber.jsonfilter.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.core.ws.MaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.core.pp.Indent;
import com.github.skjolber.jsonfilter.core.pp.PrettyPrintingJsonFilter;

/** The bracket stacks of the max size filters start at 32 levels, and double. Pretty-printing only keeps the level. */
public class BracketStackGrowthTest {

	private static final int[] DEPTHS = {31, 32, 33, 63, 64, 65, 127, 128, 129, 1000};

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
		for(int depth : DEPTHS) {
			StringBuilder open = new StringBuilder();
			for(int i = 0; i < depth; i++) {
				open.append(i % 3 == 0 ? "{\"a\":" : "[");
			}
			String json = open + "1" + close(open.toString());
			assertEquals(json, filter.process(json).replaceAll("\\s", ""));
			assertEquals(json, new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8).replaceAll("\\s", ""));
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
