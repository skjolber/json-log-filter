package com.github.skjolber.jsonfilter.base.path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;

public class ExpressionNodeFactoryTest {

	private ExpressionNodeFactory expressionNodeFactory = new ExpressionNodeFactory();

	@Test
	public void test1() {
		FilterType[] types = new FilterType[] {FilterType.ANON};
		String[] expressions = new String[]{"/a/b/c"};
		ExpressionNode expressionNode = expressionNodeFactory.toExpressionNode(expressions, types);
		
		assertEquals("a\n b\n  c (ANON)", expressionNode.print());
	}

	@Test
	public void testWildcard() {
		FilterType[] types = new FilterType[] {FilterType.ANON, FilterType.PRUNE};
		String[] expressions = new String[]{"/a/*/c/d", "/a/*/*/c"};

		ExpressionNode expressionNode = expressionNodeFactory.toExpressionNode(expressions, types);
		
		assertEquals(
				  "a\n"
				+ " *\n"
				+ "  c\n"
				+ "   d (ANON)\n"
				+ "   c (PRUNE)\n"
				+ "  *\n"
				+ "   c (PRUNE)", expressionNode.print());
	}

	@Test
	public void testWildcard2() {
		FilterType[] types = new FilterType[] {FilterType.ANON, FilterType.PRUNE};
		String[] expressions = new String[]{"/a/b/c/d/e", "/a/*/*/*/f"};

		ExpressionNode expressionNode = expressionNodeFactory.toExpressionNode(expressions, types);
		assertNotNull(expressionNode);
	}
	
	@Test
	public void testWildcard3() {
		FilterType[] types = new FilterType[] {FilterType.ANON, FilterType.PRUNE};
		String[] expressions = new String[]{"/a/*/*/*/*/e", "/a/*/*/*/f"};

		ExpressionNode expressionNode = expressionNodeFactory.toExpressionNode(expressions, types);
		assertNotNull(expressionNode);
	}

	@Test
	public void testWildcard4() {
		FilterType[] types = new FilterType[] {FilterType.ANON, FilterType.PRUNE, FilterType.ANON};
		String[] expressions = new String[]{"/a/b/c/d/e", "/a/*/*/*/f", "/a/*/*/*/g"};

		ExpressionNode expressionNode = expressionNodeFactory.toExpressionNode(expressions, types);
		assertNotNull(expressionNode);
	}
	
	@Test
	public void testWildcard5() {
		FilterType[] types = new FilterType[] {FilterType.ANON, FilterType.PRUNE, FilterType.ANON};
		String[] expressions = new String[]{"/a/b/c/d/e/i", "/a/*/*/*/e/i", "/a/*/*/*/g/i"};

		ExpressionNode expressionNode = expressionNodeFactory.toExpressionNode(expressions, types);
		assertNotNull(expressionNode);
	}

	@Test
	public void testDuplicateExpressions() {
		// Duplicate expressions: /a/b/c appears twice → filter() should keep only one via equals check
		FilterType[] types = new FilterType[] {FilterType.ANON, FilterType.PRUNE};
		String[] expressions = new String[]{"/a/b/c", "/a/b/c"};
		ExpressionNode expressionNode = expressionNodeFactory.toExpressionNode(expressions, types);
		assertNotNull(expressionNode);
		// The map gets overwritten by the last type (PRUNE), and only one copy kept by filter
		// Just verify the tree was built without error and has the expected structure
		assertEquals(
				  "a\n"
				+ " b\n"
				+ "  c (PRUNE)", expressionNode.print());
	}

	@Test
	public void testDotNotation() {
		// Test parse() with $. prefix (dot notation)
		FilterType[] types = new FilterType[] {FilterType.ANON};
		String[] expressions = new String[]{"$.a.b.c"};
		ExpressionNode expressionNode = expressionNodeFactory.toExpressionNode(expressions, types);
		assertNotNull(expressionNode);
		
		assertEquals(
				  "a\n"
				+ " b\n"
				+ "  c (ANON)", expressionNode.print());
	}

	@Test
	public void testListVariant() {
		// Test toExpressionNode(List, List) variant
		FilterType[] types = new FilterType[] {FilterType.ANON};
		String[] expressions = new String[]{"/a/b/c"};
		ExpressionNode expressionNode = expressionNodeFactory.toExpressionNode(
			java.util.Arrays.asList(expressions),
			java.util.Arrays.asList(types));
		assertNotNull(expressionNode);
	}

	@Test
	public void testExpressionNodeGetSet() {
		// Test ExpressionNode.setChildren() and getIndex()
		ExpressionNode node = new ExpressionNode();
		node.setIndex(3);
		assertEquals(3, node.getIndex());

		ExpressionNode child1 = new ExpressionNode();
		child1.setPath("a");
		ExpressionNode child2 = new ExpressionNode();
		child2.setPath("b");

		node.setChildren(java.util.Arrays.asList(child1, child2));
		assertEquals(2, node.getChildren().size());
	}

	@Test
	public void testPrefixPathBreaksLoop() {
		// Occurs when a prefix path (/one) is followed by an extension (/one/two):
		FilterType[] types = new FilterType[] {FilterType.ANON, FilterType.PRUNE};
		String[] expressions = new String[]{"/one", "/one/two"};
		ExpressionNode expressionNode = expressionNodeFactory.toExpressionNode(expressions, types);
		assertNotNull(expressionNode);
		// The 'one' node should have ANON filter type (set first) and no 'two' child
		ExpressionNode oneNode = expressionNode.find("one");
		assertNotNull(oneNode);
		assertTrue(oneNode.hasFilterType());
	}

	@Test
	public void testSamePathPrunePrecedence() {
		FilterType[] pruneFirst = new FilterType[] {FilterType.PRUNE, FilterType.ANON};
		FilterType[] anonymizeFirst = new FilterType[] {FilterType.ANON, FilterType.PRUNE};

		assertEquals("a\n b (PRUNE)", expressionNodeFactory.toExpressionNode(new String[] {"/a/b", "/a/b"}, pruneFirst).print());
		assertEquals("a\n b (PRUNE)", expressionNodeFactory.toExpressionNode(new String[] {"/a/b", "/a/b"}, anonymizeFirst).print());
		assertEquals("a\n b (PRUNE)", expressionNodeFactory.toExpressionNode(new String[] {"$.a.b", "$.a.b"}, pruneFirst).print());
	}

	@Test
	public void testOverlappingWildcardsAreBounded() {
		String[] expressions = new String[17];
		FilterType[] types = new FilterType[expressions.length];
		StringBuilder prefix = new StringBuilder("/r");
		int size = 2; // root and r
		for(int i = 0; i < expressions.length; i++) {
			expressions[i] = prefix + "/x/id";
			types[i] = FilterType.ANON;
			prefix.append("/*");
			size += 2; // x and id
			if(i > 0) {
				size++; // star
			}
		}
		assertEquals(size, new ExpressionNodeFactory(0).toExpressionNode(expressions, types).size());
		
		// does not fit, so nothing is merged 
		assertEquals(size, expressionNodeFactory.toExpressionNode(expressions, types).size());
	}

	@Test
	public void testOverlapsAreMergedSeparately() {
		String[] expressions = {"/a/b/c", "/a/*/d", "/r/x/y", "/r/*/x/y", "/r/*/*/x/y"};
		FilterType[] types = new FilterType[expressions.length];
		Arrays.fill(types, FilterType.ANON);
		
		ExpressionNode root = new ExpressionNodeFactory(3).toExpressionNode(expressions, types);
		
		assertFalse(root.find("a").isOverlap());
		assertEquals(2, root.find("a").find("b").getChildren().size());
		
		assertTrue(root.find("r").isOverlap());
		assertEquals(1, root.find("r").find("x").getChildren().size());
	}

	@Test
	public void testOnlyAddedNodesCount() {
		// the same keys at several levels, so nothing to copy: $.key0, $.*.key0, $.*.*.key0 ...
		int keys = 10;
		int levels = 5;
		String[] expressions = new String[keys * levels];
		for(int i = 0; i < expressions.length; i++) {
			StringBuilder builder = new StringBuilder("$");
			for(int k = 0; k < i / keys; k++) {
				builder.append(".*");
			}
			expressions[i] = builder.append(".key").append(i % keys).toString();
		}
		FilterType[] types = new FilterType[expressions.length];
		Arrays.fill(types, FilterType.ANON);

		ExpressionNode root = new ExpressionNodeFactory(0).toExpressionNode(expressions, types);
		assertFalse(root.isOverlap());
		assertEquals(1 + expressions.length + levels - 1, root.size());
	}

	@Test
	public void testLimit() {
		// b and c get x and y each, but b already has x
		String[] expressions = {"/a/b/x", "/a/c/z", "/a/*/x", "/a/*/y"};
		FilterType[] types = new FilterType[expressions.length];
		Arrays.fill(types, FilterType.ANON);

		assertTrue(new ExpressionNodeFactory(2).toExpressionNode(expressions, types).find("a").isOverlap());

		ExpressionNode a = new ExpressionNodeFactory(3).toExpressionNode(expressions, types).find("a");
		assertFalse(a.isOverlap());
		assertEquals(2, a.find("b").getChildren().size());
		assertEquals(3, a.find("c").getChildren().size());
	}

	@Test
	public void testLimitIsShared() {
		// one copy each
		String[] expressions = {"/a/b/x", "/a/*/y", "/r/b/x", "/r/*/y"};
		FilterType[] types = new FilterType[expressions.length];
		Arrays.fill(types, FilterType.ANON);

		ExpressionNode root = new ExpressionNodeFactory(1).toExpressionNode(expressions, types);
		assertFalse(root.find("a").isOverlap());
		assertTrue(root.find("r").isOverlap());

		root = new ExpressionNodeFactory(2).toExpressionNode(expressions, types);
		assertFalse(root.find("a").isOverlap());
		assertFalse(root.find("r").isOverlap());
	}

	@Test
	public void testLongPath() {
		FilterType[] types = {FilterType.ANON, FilterType.ANON};

		// covered by the star
		ExpressionNode root = expressionNodeFactory.toExpressionNode(new String[] {"/*", "/a".repeat(20000)}, types);
		assertEquals(3, root.size());

		// not covered
		root = expressionNodeFactory.toExpressionNode(new String[] {"/*/x", "/a".repeat(20000)}, types);
		assertEquals(1 + 2 + 20000 + 1, root.size());
	}
}
