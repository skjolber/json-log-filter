package com.github.skjolber.jsonfilter.base.path;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter;

public class PathItemFactory {

	public PathItem create(ExpressionNode root) {
		// index 1 ... n so that easier to use in filters
		return create(null, root, 1, new HashMap<>());
	}
	
	protected PathItem create(PathItem parent, ExpressionNode node, int level, Map<List<String>, PathNames> pathNames) {
		if(node.hasFilterType()) {
			return new EndPathItem(level, parent, node.getFilterType());
		}
		if(node.isOverlap()) {
			return new OverlapPathItem(level, parent, node, pathNames);
		}
		List<ExpressionNode> nodeChildren = node.getChildren();

		if(nodeChildren.size() == 1) {
			ExpressionNode childNode = nodeChildren.get(0);
			
			if(childNode.getPath().equals(AbstractPathJsonFilter.STAR)) {
				StarPathItem anyPathItem = new StarPathItem(level, parent);
				
				PathItem childPathItem = create(anyPathItem, childNode, level + 1, pathNames);
				anyPathItem.setNext(childPathItem);
				
				return anyPathItem;
			}
			SinglePathItem singlePathItem = new SinglePathItem(level, childNode.getPath(), parent);
			
			PathItem childPathItem = create(singlePathItem, childNode, level + 1, pathNames);
			singlePathItem.setNext(childPathItem);
			
			return singlePathItem;
		}
		// merged star nodes give many items with the same names, so share the lookup tables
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

			StarMultiPathItem multiPathItem = new StarMultiPathItem(pathNames.computeIfAbsent(keys, PathNames::new), level, parent);

			PathItem anyPathItem = create(multiPathItem, anyNode, level + 1, pathNames);

			for(int k = 0; k < nodeChildren.size(); k++) {
				ExpressionNode childNode = nodeChildren.get(k);
				
				PathItem childPathItem = create(multiPathItem, childNode, level + 1, pathNames);
				
				multiPathItem.setNext(childPathItem, k);
			}
			
			multiPathItem.setAny(anyPathItem);
			
			return multiPathItem;
			
		}
		
		MultiPathItem multiPathItem = new MultiPathItem(pathNames.computeIfAbsent(keys, PathNames::new), level, parent);
		for(int k = 0; k < nodeChildren.size(); k++) {
			ExpressionNode childNode = nodeChildren.get(k);
			
			PathItem childPathItem = create(multiPathItem, childNode, level + 1, pathNames);
			
			multiPathItem.setNext(childPathItem, k);
		}
		
		return multiPathItem;
	}
	
}
