package com.github.skjolber.jsonfilter.base.path;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;

public class ExpressionNode {
	
	private String path;
	private int index;
	private boolean overlap;
	/** names of the children, shared with other nodes; or null */
	private PathNames pathNames;
	private FilterType filterType;
	private List<ExpressionNode> children = new ArrayList<>();
	
	public ExpressionNode find(String path) {
		for (ExpressionNode expressionNode : children) {
			if(expressionNode.path.equals(path)) {
				return expressionNode;
			}
		}
		return null;
	}

	/**
	 * Merge a node into the children of this node.
	 *
	 * @param node node to merge, it is copied and not modified
	 */

	public void append(ExpressionNode node) {
		if(filterType != null) {
			// this node is filtered as a whole, which covers anything below it
			return;
		}
		ExpressionNode preexisting = find(node.path);
		if(preexisting == null) {
			children.add(node.copy());
		} else if(node.filterType != null) {
			// the node is filtered as a whole, which covers anything below the preexisting node
			preexisting.cover(node.filterType);
		} else {
			for (ExpressionNode child : node.children) {
				preexisting.append(child);
			}
		}
	}

	/**
	 * Count the nodes which {@linkplain #append(ExpressionNode)} would add.
	 *
	 * @param node node to merge
	 * @return number of nodes
	 */

	public int countAppend(ExpressionNode node) {
		if(filterType != null) {
			return 0;
		}
		ExpressionNode preexisting = find(node.path);
		if(preexisting == null) {
			return node.size();
		}
		if(node.filterType != null) {
			return 0;
		}
		int count = 0;
		for (ExpressionNode child : node.children) {
			count += preexisting.countAppend(child);
		}
		return count;
	}

	/**
	 * Filter this node as a whole. Rules below this node are dropped, as they are covered by this node.
	 * If this node already has a filter type, the strongest type wins.
	 *
	 * @param type filter type
	 */

	public void cover(FilterType type) {
		this.filterType = FilterType.strongest(this.filterType, type);
		this.children.clear();
	}

	public ExpressionNode copy() {
		// not recursive, so that long paths do not overflow the stack
		ExpressionNode root = copyWithoutChildren();

		Deque<ExpressionNode> sources = new ArrayDeque<>();
		Deque<ExpressionNode> targets = new ArrayDeque<>();
		sources.add(this);
		targets.add(root);
		while(!sources.isEmpty()) {
			ExpressionNode source = sources.removeLast();
			ExpressionNode target = targets.removeLast();
			for (ExpressionNode child : source.children) {
				ExpressionNode childCopy = child.copyWithoutChildren();
				target.children.add(childCopy);

				sources.add(child);
				targets.add(childCopy);
			}
		}
		return root;
	}

	private ExpressionNode copyWithoutChildren() {
		ExpressionNode copy = new ExpressionNode();
		copy.path = path;
		copy.index = index;
		copy.overlap = overlap;
		copy.filterType = filterType;
		return copy;
	}
	
	public String print() {
		StringBuilder builder = new StringBuilder();
		
		print(builder);
		
		return builder.toString().trim();
	}
	
	public void print(StringBuilder builder) {
		for(int i = 0; i < index; i++) {
			builder.append(" ");
		}
		if(path != null) {
			builder.append(path);
		}
		if(filterType != null) {
			builder.append(" (");
			builder.append(filterType.toString());
			builder.append(")");
		}
		builder.append("\n");
		
		for (ExpressionNode expressionNode : children) {
			expressionNode.print(builder);
		}
	}

	/**
	 * Count this node and all nodes below it.
	 *
	 * @return number of nodes
	 */

	public int size() {
		// not recursive, so that long paths do not overflow the stack
		int size = 0;
		Deque<ExpressionNode> nodes = new ArrayDeque<>();
		nodes.add(this);
		while(!nodes.isEmpty()) {
			ExpressionNode node = nodes.removeLast();
			size++;
			nodes.addAll(node.children);
		}
		return size;
	}

	/**
	 * Check whether a field can match both a star child and another child of this node, 
	 * i.e. the star child was not merged into its siblings.
	 *
	 * @return true if so
	 */

	public boolean isOverlap() {
		return overlap;
	}

	public void setOverlap(boolean overlap) {
		this.overlap = overlap;
	}

	PathNames getPathNames() {
		return pathNames;
	}

	void setPathNames(PathNames pathNames) {
		this.pathNames = pathNames;
	}

	public boolean hasFilterType() {
		return filterType != null;
	}

	public void add(ExpressionNode node) {
		children.add(node);
	}

	public String getPath() {
		return path;
	}

	public void setPath(String path) {
		this.path = path;
	}

	public int getIndex() {
		return index;
	}

	public void setIndex(int index) {
		this.index = index;
	}

	public FilterType getFilterType() {
		return filterType;
	}

	public void setFilterType(FilterType filterType) {
		this.filterType = filterType;
	}

	public List<ExpressionNode> getChildren() {
		return children;
	}

	public void setChildren(List<ExpressionNode> children) {
		this.children = children;
	}
	
	
}