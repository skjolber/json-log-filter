package com.github.skjolber.jsonfilter.base.path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;

public class PathNamesTest {

	@Test
	public void testItemsWithSameNamesShareTables() {
		String[] expressions = {"/a/x", "/a/y", "/b/x", "/b/y", "/c/y", "/c/x"};
		FilterType[] types = new FilterType[expressions.length];
		Arrays.fill(types, FilterType.ANON);
		ExpressionNode root = new ExpressionNodeFactory().toExpressionNode(expressions, types);

		Map<List<String>, PathNames> pathNames = new HashMap<>();
		PathItem item = new PathItemFactory().create(null, root, 1, pathNames);
		
		// a, b, c at the first level, then x, y (two times) and y, x
		assertEquals(3, pathNames.size());

		// each item still has its own position 
		PathItem a = item.matchPath(1, "a");
		PathItem b = item.matchPath(1, "b");
		assertNotSame(a, b);
		for(String expression : expressions) {
			String[] path = expression.substring(1).split("/");
			PathItem parent = item.matchPath(1, path[0]);
			PathItem end = parent.matchPath(2, path[1].toCharArray(), 0, 1);
			assertEquals(FilterType.ANON, end.getType(), expression);
			assertEquals(parent, end.constrain(2), expression);
		}
	}
}
