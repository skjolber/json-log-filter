package com.github.skjolber.jsonfilter.base.path;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter;
import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;

/**
 * Path item for overlapping star expressions which would take too much memory if all combinations were
 * created up front. It rather keeps all the expression nodes which match so far, and creates the next item
 * when there is a match. So memory use is limited by the number of expressions and the depth of the document.
 */

public class OverlappingStarPathItem extends PathItem {

	/** Lookup tables take about 1 KB each, and are not worth it for a few names */
	static final int MAX_NAMES_WITHOUT_TABLES = 4;

	private static final class Node {

		private final FilterType filterType;

		private final String[] fieldNames;
		private final byte[][] fieldNameBytes;
		private final char[][] fieldNameChars;

		/** see {@linkplain PathNames}, null if there are only a few names */
		private final int[][] byteDispatch;
		private final int[][] charDispatch;

		/** nodes for the field names */
		private final Node[] next;
		/** node for any field name, or null. Not modified after {@linkplain #create(ExpressionNode)}. */
		private Node star;

		private static Node create(ExpressionNode expressionNode) {
			// not recursive, so that long paths do not overflow the stack
			Node root = new Node(expressionNode);

			Deque<ExpressionNode> sources = new ArrayDeque<>();
			Deque<Node> targets = new ArrayDeque<>();
			sources.add(expressionNode);
			targets.add(root);
			while(!sources.isEmpty()) {
				ExpressionNode source = sources.removeLast();
				Node target = targets.removeLast();

				int count = 0;
				for(ExpressionNode child : source.getChildren()) {
					Node node = new Node(child);
					if(child.getPath().equals(AbstractPathJsonFilter.STAR)) {
						target.star = node;
					} else {
						target.next[count++] = node;
					}
					sources.add(child);
					targets.add(node);
				}
			}
			return root;
		}

		/** Create a node without the nodes below it */
		private Node(ExpressionNode node) {
			this.filterType = node.getFilterType();

			List<String> names = new ArrayList<>(node.getChildren().size());
			for(ExpressionNode child : node.getChildren()) {
				if(!child.getPath().equals(AbstractPathJsonFilter.STAR)) {
					names.add(child.getPath());
				}
			}
			this.next = new Node[names.size()];

			if(next.length > MAX_NAMES_WITHOUT_TABLES) {
				PathNames shared = PathItemFactory.toPathNames(node, names);
				this.fieldNames = shared.fieldNames;
				this.fieldNameBytes = shared.fieldNameBytes;
				this.fieldNameChars = shared.fieldNameChars;
				this.byteDispatch = shared.byteDispatch;
				this.charDispatch = shared.charDispatch;
			} else {
				this.fieldNames = names.toArray(new String[0]);
				this.fieldNameBytes = new byte[next.length][];
				this.fieldNameChars = new char[next.length][];
				for(int i = 0; i < next.length; i++) {
					fieldNameBytes[i] = fieldNames[i].getBytes(StandardCharsets.UTF_8);
					fieldNameChars[i] = fieldNames[i].toCharArray();
				}
				this.byteDispatch = null;
				this.charDispatch = null;
			}
		}

		private Node find(String fieldName) {
			for(int i = 0; i < next.length; i++) {
				if(fieldNames[i].equals(fieldName)) {
					return next[i];
				}
			}
			return null;
		}

		private Node find(char[] source, int start, int end) {
			if(charDispatch != null && start < end && source[start] != '\\') {
				int[] candidates = charDispatch[source[start] & 0xFF];
				if(candidates != null) {
					for(int i : candidates) {
						if(AbstractPathJsonFilter.matchPath(source, start, end, fieldNameChars[i])) {
							return next[i];
						}
					}
				}
				return null;
			}
			// few names, encoded key (starts with '\') or empty key
			for(int i = 0; i < next.length; i++) {
				if(AbstractPathJsonFilter.matchPath(source, start, end, fieldNameChars[i])) {
					return next[i];
				}
			}
			return null;
		}

		private Node find(byte[] source, int start, int end) {
			if(byteDispatch != null && start < end && source[start] != '\\') {
				int[] candidates = byteDispatch[source[start] & 0xFF];
				if(candidates != null) {
					for(int i : candidates) {
						if(AbstractPathJsonFilter.matchPath(source, start, end, fieldNameBytes[i])) {
							return next[i];
						}
					}
				}
				return null;
			}
			// few names, encoded key (starts with '\') or empty key
			for(int i = 0; i < next.length; i++) {
				if(AbstractPathJsonFilter.matchPath(source, start, end, fieldNameBytes[i])) {
					return next[i];
				}
			}
			return null;
		}
	}

	/** nodes which match so far */
	private final Node[] nodes;
	private final int count;

	public OverlappingStarPathItem(int level, PathItem parent, ExpressionNode node) {
		this(level, parent, new Node[] {Node.create(node)}, 1);
	}

	private OverlappingStarPathItem(int level, PathItem parent, Node[] nodes, int count) {
		super(level, parent);
		this.nodes = nodes;
		this.count = count;
	}

	@Override
	public PathItem matchPath(int level, String fieldName) {
		if(level != this.level) {
			return this;
		}
		Node[] matches = null;
		int matchCount = 0;
		for(int i = 0; i < count; i++) {
			Node node = nodes[i];
			Node match = node.find(fieldName);
			if(match != null || node.star != null) {
				if(matches == null) {
					matches = new Node[2 * (count - i)];
				}
				if(match != null) {
					matches[matchCount++] = match;
				}
				if(node.star != null) {
					matches[matchCount++] = node.star;
				}
			}
		}
		return next(matches, matchCount);
	}

	@Override
	public PathItem matchPath(int level, char[] source, int start, int end) {
		if(level != this.level) {
			return this;
		}
		Node[] matches = null;
		int matchCount = 0;
		for(int i = 0; i < count; i++) {
			Node node = nodes[i];
			Node match = node.find(source, start, end);
			if(match != null || node.star != null) {
				if(matches == null) {
					matches = new Node[2 * (count - i)];
				}
				if(match != null) {
					matches[matchCount++] = match;
				}
				if(node.star != null) {
					matches[matchCount++] = node.star;
				}
			}
		}
		return next(matches, matchCount);
	}

	@Override
	public PathItem matchPath(int level, byte[] source, int start, int end) {
		if(level != this.level) {
			return this;
		}
		Node[] matches = null;
		int matchCount = 0;
		for(int i = 0; i < count; i++) {
			Node node = nodes[i];
			Node match = node.find(source, start, end);
			if(match != null || node.star != null) {
				if(matches == null) {
					matches = new Node[2 * (count - i)];
				}
				if(match != null) {
					matches[matchCount++] = match;
				}
				if(node.star != null) {
					matches[matchCount++] = node.star;
				}
			}
		}
		return next(matches, matchCount);
	}

	private PathItem next(Node[] matches, int matchCount) {
		if(matchCount == 0) {
			return this;
		}
		FilterType filterType = null;
		for(int i = 0; i < matchCount; i++) {
			filterType = FilterType.strongest(filterType, matches[i].filterType);
		}
		if(filterType != null) {
			// filtered as a whole, which covers anything below
			return new EndPathItem(level + 1, this, filterType);
		}
		return new OverlappingStarPathItem(level + 1, this, matches, matchCount);
	}

}
