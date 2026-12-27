package com.github.skjolber.jsonfilter.base.path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
		
		int bounded = expressionNodeFactory.toExpressionNode(expressions, types).size();
		assertTrue(bounded <= size + ExpressionNodeFactory.MAX_STAR_COPIES, Integer.toString(bounded));
	}
}
