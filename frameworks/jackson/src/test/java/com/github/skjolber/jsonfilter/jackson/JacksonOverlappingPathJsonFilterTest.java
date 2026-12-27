package com.github.skjolber.jsonfilter.jackson;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;
import com.github.skjolber.jsonfilter.base.path.ExpressionNodeFactory;
import com.github.skjolber.jsonfilter.base.path.OverlappingStarPathItem;
import com.github.skjolber.jsonfilter.base.path.PathItem;
import com.github.skjolber.jsonfilter.base.path.PathItemFactory;

/**
 *
 * Overlapping wildcards which are above the limit for merging them into one tree.
 *
 */

public class JacksonOverlappingPathJsonFilterTest {

	private static String[] deepPaths() {
		// $.r.x.id, $.r.*.x.id, $.r.*.*.x.id ...
		String[] paths = new String[17];
		for(int i = 0; i < paths.length; i++) {
			paths[i] = "$.r" + ".*".repeat(i) + ".x.id";
		}
		return paths;
	}

	private static String[] widePaths() {
		// $.section0.own0 and $.*.key0
		String[] paths = new String[80];
		for(int i = 0; i < 40; i++) {
			paths[2 * i] = "$.section" + i + ".own" + i;
			paths[2 * i + 1] = "$.*.key" + i;
		}
		return paths;
	}

	/** x and y at 18 levels; id is anonymized below x, except at the last level, which is deeper than the expressions */
	private static String deepDocument(boolean filtered) {
		StringBuilder builder = new StringBuilder("{\"r\":{\"id\":\"secret\"");
		for(int i = 0; i < 18; i++) {
			builder.append(",\"y\":{\"id\":\"secret\"},\"x\":{\"id\":\"").append(filtered && i < 17 ? "*" : "secret").append('"');
		}
		return builder.append("}".repeat(20)).toString();
	}

	private static String wideDocument(boolean filtered) {
		StringBuilder builder = new StringBuilder("{");
		for(int i = 0; i < 41; i++) {
			if(i > 0) {
				builder.append(',');
			}
			// there is no section40 or key40
			String other = "own" + (i + 1) % 40;
			builder.append("\"section").append(i).append("\":{");
			builder.append("\"own").append(i).append("\":\"").append(filtered && i < 40 ? "*" : "secret").append("\",");
			builder.append('"').append(other).append("\":\"secret\",");
			builder.append("\"key").append(i).append("\":\"").append(filtered && i < 40 ? "*" : "secret").append("\"}");
		}
		return builder.append('}').toString();
	}

	@Test
	public void testDeep() {
		assertFiltered(deepPaths(), deepDocument(false), deepDocument(true));
	}

	@Test
	public void testWide() {
		assertFiltered(widePaths(), wideDocument(false), wideDocument(true));
	}

	private void assertOverlap(String[] paths) {
		FilterType[] types = new FilterType[paths.length];
		Arrays.fill(types, FilterType.ANON);
		PathItem item = new PathItemFactory().create(new ExpressionNodeFactory().toExpressionNode(paths, types));
		if(paths[0].startsWith("$.r")) {
			item = item.matchPath(1, "r");
		}
		assertEquals(OverlappingStarPathItem.class, item.getClass());
	}

	private void assertFiltered(String[] paths, String document, String expected) {
		assertOverlap(paths);

		JacksonJsonFilterFactory factory = new JacksonJsonFilterFactory();
		factory.setAnonymize(paths);
		factory.setAnonymizeStringValue("*");
		assertFiltered(factory.newJsonFilter(), document, expected);

		factory.setMaxStringLength(1000);
		assertFiltered(factory.newJsonFilter(), document, expected);

		factory.setMaxSize(100000);
		assertFiltered(factory.newJsonFilter(), document, expected);
	}

	private void assertFiltered(JsonFilter filter, String document, String expected) {
		assertEquals(expected, filter.process(document));
		assertEquals(expected, new String(filter.process(document.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
	}
}
