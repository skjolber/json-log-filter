package com.github.skjolber.jsonfilter.base.path;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter;

public class PathItemFactory {

	public PathItem create(ExpressionNode root) {
		// index 1 ... n so that easier to use in filters
		sharePathNames(root);
		return create(null, root, 1);
	}

	/**
	 * Merged star nodes give many nodes with the same names below, so share the lookup tables.
	 */

	private static void sharePathNames(ExpressionNode root) {
		Map<List<String>, PathNames> pathNames = new HashMap<>();
		
		Deque<ExpressionNode> nodes = new ArrayDeque<>();
		Deque<ExpressionNode> overlapNodes = new ArrayDeque<>(); // overlaps, and all nodes below them
		nodes.add(root);
		while(!nodes.isEmpty() || !overlapNodes.isEmpty()) {
			boolean overlap = nodes.isEmpty();
			ExpressionNode node = overlap ? overlapNodes.removeLast() : nodes.removeLast();
			if(node.isOverlap()) {
				overlap = true;
			}
			List<String> names = new ArrayList<>();
			for(ExpressionNode child : node.getChildren()) {
				if(!child.getPath().equals(AbstractPathJsonFilter.STAR)) {
					names.add(child.getPath());
				}
				(overlap ? overlapNodes : nodes).add(child);
			}
			if(overlap) {
				// there are no lookup tables for a few names
				if(names.size() > OverlappingStarPathItem.MAX_NAMES_WITHOUT_TABLES) {
					node.setPathNames(pathNames.computeIfAbsent(names, PathNames::new));
				}
			} else if(names.size() > 1 || !names.isEmpty() && names.size() < node.getChildren().size()) {
				node.setPathNames(pathNames.computeIfAbsent(names, PathNames::new));
			}
		}
	}

	/**
	 * Get the names below a node.
	 *
	 * @param node node
	 * @param names names of the children, except star
	 * @return shared names if possible, otherwise new
	 */

	static PathNames toPathNames(ExpressionNode node, List<String> names) {
		PathNames pathNames = node.getPathNames();
		if(pathNames != null && pathNames.isNames(names)) {
			return pathNames;
		}
		return new PathNames(names);
	}
	
	protected PathItem create(PathItem parent, ExpressionNode node, int level) {
		if(node.hasFilterType()) {
			return new EndPathItem(level, parent, node.getFilterType());
		}
		if(node.isOverlap()) {
			return new OverlappingStarPathItem(level, parent, node);
		}
		List<ExpressionNode> nodeChildren = node.getChildren();

		if(nodeChildren.size() == 1) {
			ExpressionNode childNode = nodeChildren.get(0);
			
			if(childNode.getPath().equals(AbstractPathJsonFilter.STAR)) {
				StarPathItem anyPathItem = new StarPathItem(level, parent);
				
				PathItem childPathItem = create(anyPathItem, childNode, level + 1);
				anyPathItem.setNext(childPathItem);
				
				return anyPathItem;
			}
			SinglePathItem singlePathItem = new SinglePathItem(level, childNode.getPath(), parent);
			
			PathItem childPathItem = create(singlePathItem, childNode, level + 1);
			singlePathItem.setNext(childPathItem);
			
			return singlePathItem;
		}
		List<String> keys = new ArrayList<>();
		for(ExpressionNode child : node.getChildren()) {
			keys.add(child.getPath());
		}

		int anyIndex = keys.indexOf(AbstractPathJsonFilter.STAR);
		if(anyIndex != -1) {
						
			//
			// /a/b/c/d
			// /a/b/h/d
			//
			// /a/b/c/d
			// /a/*/c/e
			//
			// /a/*/e/f
			// /a/b/c/d
			//
			// /a/*/e/g
			// /a/*/*/f
			//
			
			keys.remove(anyIndex);
			
			ExpressionNode anyNode = nodeChildren.remove(anyIndex);

			StarMultiPathItem multiPathItem = new StarMultiPathItem(toPathNames(node, keys), level, parent);

			PathItem anyPathItem = create(multiPathItem, anyNode, level + 1);

			for(int k = 0; k < nodeChildren.size(); k++) {
				ExpressionNode childNode = nodeChildren.get(k);
				
				PathItem childPathItem = create(multiPathItem, childNode, level + 1);
				
				multiPathItem.setNext(childPathItem, k);
			}
			
			multiPathItem.setAny(anyPathItem);
			
			return multiPathItem;
			
		}
		
		MultiPathItem multiPathItem = new MultiPathItem(toPathNames(node, keys), level, parent);
		for(int k = 0; k < nodeChildren.size(); k++) {
			ExpressionNode childNode = nodeChildren.get(k);
			
			PathItem childPathItem = create(multiPathItem, childNode, level + 1);
			
			multiPathItem.setNext(childPathItem, k);
		}
		
		return multiPathItem;
	}
	
}
