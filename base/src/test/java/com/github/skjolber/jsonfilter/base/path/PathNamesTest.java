package com.github.skjolber.jsonfilter.base.path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;

public class PathNamesTest {

	@Test
	public void testItemsWithSameNamesShareTables() {
		String[] expressions = {"/a/x", "/a/y", "/b/x", "/b/y", "/c/y", "/c/x"};
		FilterType[] types = new FilterType[expressions.length];
		Arrays.fill(types, FilterType.ANON);
		ExpressionNode root = new ExpressionNodeFactory().toExpressionNode(expressions, types);

		PathItem item = new PathItemFactory().create(root);

		// a and b have x, y; and c has y, x
		assertSame(root.find("a").getPathNames(), root.find("b").getPathNames());
		assertNotSame(root.find("a").getPathNames(), root.find("c").getPathNames());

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

	@Test
	public void testNamesAreCopied() {
		String[] names = {"secret", "other"};
		PathNames pathNames = new PathNames(names);
		
		names[0] = "changed";
		
		assertEquals("secret", pathNames.fieldNames[0]);
	}

	@Test
	public void testPublicArraysAreNotShared() {
		String[] expressions = {"/a/*/id", "/a/x", "/a/y", "/b/x", "/b/y"};
		FilterType[] types = new FilterType[expressions.length];
		Arrays.fill(types, FilterType.PRUNE);
		PathItem item = new PathItemFactory().create(new ExpressionNodeFactory().toExpressionNode(expressions, types));

		StarMultiPathItem a = (StarMultiPathItem)item.matchPath(1, "a");
		a.fieldNames[0] = "z";
		a.fieldNameBytes[0][0] = 'z';
		a.fieldNameChars[0][0] = 'z';

		PathItem b = item.matchPath(1, "b");
		assertEquals(FilterType.PRUNE, b.matchPath(2, "x").getType());
		assertEquals(FilterType.PRUNE, b.matchPath(2, new char[] {'x'}, 0, 1).getType());
		assertEquals(FilterType.PRUNE, b.matchPath(2, new byte[] {'x'}, 0, 1).getType());
	}
}
