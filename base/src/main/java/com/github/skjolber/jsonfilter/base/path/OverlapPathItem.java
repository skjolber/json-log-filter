package com.github.skjolber.jsonfilter.base.path;

import java.nio.charset.StandardCharsets;
import java.util.List;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter;
import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;

/**
 * Path item for overlapping star expressions which would take too much memory if all combinations were 
 * created up front. It rather keeps all the expression nodes which match so far, and creates the next item 
 * when there is a match. So memory use is limited by the number of expressions and the depth of the document.
 */

public class OverlapPathItem extends PathItem {

	private static final class Node {
		private final boolean star;
		private final String fieldName;
		private final byte[] fieldNameBytes;
		private final char[] fieldNameChars;
		private final FilterType filterType;
		private final Node[] children;

		private Node(ExpressionNode node) {
			this.star = node.getPath().equals(AbstractPathJsonFilter.STAR);
			this.fieldName = node.getPath();
			this.fieldNameBytes = fieldName.getBytes(StandardCharsets.UTF_8);
			this.fieldNameChars = fieldName.toCharArray();
			this.filterType = node.getFilterType();
			this.children = toNodes(node.getChildren());
		}
		
		private static Node[] toNodes(List<ExpressionNode> expressionNodes) {
			Node[] nodes = new Node[expressionNodes.size()];
			for(int i = 0; i < nodes.length; i++) {
				nodes[i] = new Node(expressionNodes.get(i));
			}
			return nodes;
		}
	}

	/** candidates for the current level */
	private final Node[] nodes;

	public OverlapPathItem(int level, PathItem parent, ExpressionNode node) {
		this(level, parent, Node.toNodes(node.getChildren()));
	}

	private OverlapPathItem(int level, PathItem parent, Node[] nodes) {
		super(level, parent);
		this.nodes = nodes;
	}

	@Override
	public PathItem matchPath(int level, String fieldName) {
		if(level != this.level) {
			return this;
		}
		Node[] matches = new Node[nodes.length];
		int count = 0;
		for(Node node : nodes) {
			if(node.star || node.fieldName.equals(fieldName)) {
				matches[count++] = node;
			}
		}
		return next(matches, count);
	}

	@Override
	public PathItem matchPath(int level, char[] source, int start, int end) {
		if(level != this.level) {
			return this;
		}
		Node[] matches = new Node[nodes.length];
		int count = 0;
		for(Node node : nodes) {
			if(node.star || AbstractPathJsonFilter.matchPath(source, start, end, node.fieldNameChars)) {
				matches[count++] = node;
			}
		}
		return next(matches, count);
	}

	@Override
	public PathItem matchPath(int level, byte[] source, int start, int end) {
		if(level != this.level) {
			return this;
		}
		Node[] matches = new Node[nodes.length];
		int count = 0;
		for(Node node : nodes) {
			if(node.star || AbstractPathJsonFilter.matchPath(source, start, end, node.fieldNameBytes)) {
				matches[count++] = node;
			}
		}
		return next(matches, count);
	}

	private PathItem next(Node[] matches, int count) {
		if(count == 0) {
			return this;
		}
		FilterType filterType = null;
		int childCount = 0;
		for(int i = 0; i < count; i++) {
			filterType = FilterType.strongest(filterType, matches[i].filterType);
			childCount += matches[i].children.length;
		}
		if(filterType != null) {
			// filtered as a whole, which covers anything below
			return new EndPathItem(level + 1, this, filterType);
		}
		
		Node[] children = new Node[childCount];
		int offset = 0;
		for(int i = 0; i < count; i++) {
			System.arraycopy(matches[i].children, 0, children, offset, matches[i].children.length);
			offset += matches[i].children.length;
		}
		return new OverlapPathItem(level + 1, this, children);
	}

}
