package com.github.skjolber.jsonfilter.base.path;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter;
import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;

/**
 * Path item for overlapping star expressions which would take too much memory if all combinations were
 * created up front. It rather keeps all the expression nodes which match so far, and creates the next item
 * when there is a match. So memory use is limited by the number of expressions and the depth of the document.
 */

public class OverlapPathItem extends PathItem {

	private static final class Node {

		/** Lookup tables take about 1 KB each, and are not worth it for a few names */
		private static final int MAX_NAMES_WITHOUT_TABLES = 4;

		private final FilterType filterType;

		private final String[] fieldNames;
		private final byte[][] fieldNameBytes;
		private final char[][] fieldNameChars;

		/** see {@linkplain PathNames}, null if there are only a few names */
		private final int[][] byteDispatch;
		private final int[][] charDispatch;

		/** nodes for the field names */
		private final Node[] next;
		/** node for any field name, or null */
		private final Node star;

		private Node(ExpressionNode node, Map<List<String>, PathNames> pathNames) {
			this.filterType = node.getFilterType();

			ExpressionNode starNode = node.find(AbstractPathJsonFilter.STAR);
			this.star = starNode != null ? new Node(starNode, pathNames) : null;

			List<ExpressionNode> children = new ArrayList<>(node.getChildren());
			children.remove(starNode);

			List<String> names = new ArrayList<>(children.size());
			this.next = new Node[children.size()];
			for(int i = 0; i < next.length; i++) {
				names.add(children.get(i).getPath());
				next[i] = new Node(children.get(i), pathNames);
			}

			if(next.length > MAX_NAMES_WITHOUT_TABLES) {
				PathNames shared = pathNames.computeIfAbsent(names, PathNames::new);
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

	public OverlapPathItem(int level, PathItem parent, ExpressionNode node, Map<List<String>, PathNames> pathNames) {
		this(level, parent, new Node[] {new Node(node, pathNames)}, 1);
	}

	private OverlapPathItem(int level, PathItem parent, Node[] nodes, int count) {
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
		return new OverlapPathItem(level + 1, this, matches, matchCount);
	}

}
