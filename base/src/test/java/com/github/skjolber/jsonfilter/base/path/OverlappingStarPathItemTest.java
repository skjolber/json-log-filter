package com.github.skjolber.jsonfilter.base.path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;

public class OverlappingStarPathItemTest {

	private static final String[] NAMES = {"a", "b", "x", "\u00e5", "abc"};

	private static final String[] EXPRESSIONS = {"/a/*/b/a", "/*/b/*/x", "/a/b/a", "/*/*/\u00e5", "/*/a/a/b", "/b/a/a", "/*/*/*/x", "/x/*", "/x/a", "/x/b/a"};
	private static final FilterType[] TYPES = {FilterType.ANON, FilterType.ANON, FilterType.PRUNE, FilterType.ANON, FilterType.ANON, FilterType.ANON, FilterType.PRUNE, FilterType.ANON, FilterType.PRUNE, FilterType.PRUNE};

	private static PathItem create(int maxStarCopies) {
		return new PathItemFactory().create(new ExpressionNodeFactory(maxStarCopies).toExpressionNode(EXPRESSIONS, TYPES));
	}

	@Test
	public void testSameAsMergedStars() {
		PathItem overlap = create(0);
		assertTrue(overlap instanceof OverlappingStarPathItem);
		
		assertSameMatches(create(1000), overlap, 1, new ArrayList<>(), NAMES);
	}

	@Test
	public void testManyNames() {
		// more names than are compared one by one, some of them with the same first character
		String[] names = {"a", "ab", "abc", "b", "bc", "\u00e5", "\u01e5", "x"};
		String[] expressions = new String[2 * names.length];
		FilterType[] types = new FilterType[expressions.length];
		for(int i = 0; i < names.length; i++) {
			expressions[2 * i] = "/" + names[i] + "/" + names[(i + 1) % names.length];
			expressions[2 * i + 1] = "/*/" + names[i] + "/x";
			types[2 * i] = FilterType.PRUNE;
			types[2 * i + 1] = FilterType.ANON;
		}
		PathItem merged = new PathItemFactory().create(new ExpressionNodeFactory(1000).toExpressionNode(expressions, types));
		PathItem overlap = new PathItemFactory().create(new ExpressionNodeFactory(0).toExpressionNode(expressions, types));
		assertTrue(overlap instanceof OverlappingStarPathItem);

		assertSameMatches(merged, overlap, 1, new ArrayList<>(), "", "a", "ab", "abc", "ac", "b", "bc", "\u00e5", "\u01e5", "\u02e5", "x", "y", "\\u0061", "\\u0061b");
	}

	private void assertSameMatches(PathItem expected, PathItem actual, int level, List<String> path, String... names) {
		String message = path.toString();
		assertEquals(expected.getLevel(), actual.getLevel(), message);
		assertEquals(expected.hasType(), actual.hasType(), message);
		assertEquals(expected.getType(), actual.getType(), message);
		if(expected.hasType() || expected.getLevel() != level) {
			return;
		}
		for(String name : names) {
			path.add(name);
			assertSameMatches(expected.matchPath(level, name), actual.matchPath(level, name), level + 1, path, names);
			
			char[] chars = name.toCharArray();
			assertSameMatches(expected.matchPath(level, chars, 0, chars.length), actual.matchPath(level, chars, 0, chars.length), level + 1, path, names);

			byte[] bytes = name.getBytes(StandardCharsets.UTF_8);
			PathItem next = actual.matchPath(level, bytes, 0, bytes.length);
			assertSameMatches(expected.matchPath(level, bytes, 0, bytes.length), next, level + 1, path, names);
			assertSame(actual, next.constrain(level));
			path.remove(path.size() - 1);
		}
	}

	@Test
	public void testEncodedName() {
		PathItem item = create(0);
		// escaped a
		String name = "\\u0061";
		byte[] bytes = name.getBytes(StandardCharsets.UTF_8);
		
		// a, b, a
		PathItem fromChars = item.matchPath(1, name.toCharArray(), 0, name.length()).matchPath(2, "b").matchPath(3, name.toCharArray(), 0, name.length());
		assertEquals(FilterType.PRUNE, fromChars.getType());

		PathItem fromBytes = item.matchPath(1, bytes, 0, bytes.length).matchPath(2, "b").matchPath(3, bytes, 0, bytes.length);
		assertEquals(FilterType.PRUNE, fromBytes.getType());
	}

	@Test
	public void testOtherLevel() {
		PathItem item = create(0);
		assertSame(item, item.matchPath(2, "a"));
		assertSame(item, item.matchPath(2, new char[]{'a'}, 0, 1));
		assertSame(item, item.matchPath(2, new byte[]{'a'}, 0, 1));
	}

	@Test
	public void testLongPathsDoNotOverflowStack() throws Exception {
		// the long path is covered by /a/*, but still in the tree, since the wildcards are not merged
		String[] expressions = {"/a/*", "/a".repeat(20_000), "/*" + "/b".repeat(515), "/c/d"};
		FilterType[] types = {FilterType.ANON, FilterType.ANON, FilterType.ANON, FilterType.ANON};

		PathItem[] result = new PathItem[1];
		// use a fixed stack size, as the default differs between platforms
		Thread thread = new Thread(null, () -> {
			result[0] = new PathItemFactory().create(new ExpressionNodeFactory().toExpressionNode(expressions, types));
		}, "small-stack", 512 * 1024);
		thread.start();
		thread.join();

		assertTrue(result[0] instanceof OverlappingStarPathItem);
		assertEquals(FilterType.ANON, result[0].matchPath(1, "a").matchPath(2, "a").getType());
		assertEquals(FilterType.ANON, result[0].matchPath(1, "c").matchPath(2, "d").getType());
	}
}
