package com.github.skjolber.jsonfilter.base.path;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter;
import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;

public class ExpressionNodeFactory {

	/** 
	 * Default limit for the number of nodes added by merging star nodes into their siblings. Larger trees are 
	 * faster as long as they are in the CPU caches, but much slower when they are not. 
	 */
	public static final int MAX_STAR_COPIES = 1024;

	private final int maxStarCopies;

	public ExpressionNodeFactory() {
		this(MAX_STAR_COPIES);
	}

	public ExpressionNodeFactory(int maxStarCopies) {
		this.maxStarCopies = maxStarCopies;
	}

	// /one/two/three/five
	// /one/two/*/three1
	// /one/two/*/three1

	public ExpressionNode toExpressionNode(String[] expressions, FilterType[] types) {
		// parse first, so that the same path in slash and dot notation is treated as one.
		// if the same path is both pruned and anonymized, prune takes precedence
		Map<List<String>, FilterType> map = new LinkedHashMap<>();
		for(int i = 0; i < expressions.length; i++) {
			List<String> path = Arrays.asList(parse(expressions[i]));
			map.merge(path, types[i], FilterType::strongest);
		}
		List<List<String>> filteredPaths = filter(map.keySet());
		
		ExpressionNode root = new ExpressionNode();
		
		add:
		for(List<String> paths : filteredPaths) {
			ExpressionNode current = root;
			for(int k = 0; k < paths.size(); k++) {
				if(current.hasFilterType()) {
					// an ancestor is filtered as a whole, which covers this path
					continue add;
				}
				String path = paths.get(k);

				ExpressionNode next = current.find(path);
				if(next == null) {
					next = new ExpressionNode();
					next.setIndex(k);
					next.setPath(path);

					current.add(next);
				}

				current = next;
			}
			current.setFilterType(map.get(paths));
		}
		
		// /one/two/three/five
		// /one/two/*/three1
		//
		// is logically the same as
		//
		// /one/two/three/five
		// /one/two/three/three1
		// /one/two/*/three1
		//
		// so add star children to non-star children.
		//
		// likewise
		//
		// /one/two/three/five
		// /one/two/* (anonymize)
		//
		// is logically the same as
		//
		// /one/two/three (anonymize)
		// /one/two/* (anonymize)
		//
		// so a star leaf covers its non-star siblings as a whole.
		//
		// The number of nodes can double for each level with a star, so there is a limit. If all the nodes 
		// below an overlap do not fit, none of them are merged, and the overlap is resolved when filtering. 
		// A partially merged tree would be slower, as it both takes more memory and must resolve overlaps.
		
		int copies = 0;
		List<ExpressionNode> nodes = new ArrayList<>();
		nodes.add(root);
		while(!nodes.isEmpty()) {
			List<ExpressionNode> nextNodes = new ArrayList<>();
			for(ExpressionNode current : nodes) {
				List<ExpressionNode> currentChildren = current.getChildren();
				if(currentChildren.size() == 1 || current.find(AbstractPathJsonFilter.STAR) == null) {
					nextNodes.addAll(currentChildren);
					continue;
				}
				
				ExpressionNode starNode = current.find(AbstractPathJsonFilter.STAR);
				if(starNode.hasFilterType()) {
					// covers everything below its siblings
					cover(currentChildren, starNode);
					nextNodes.addAll(currentChildren);
					continue;
				}

				ExpressionNode merged = current.copy();
				int count = mergeStars(merged, maxStarCopies - copies);
				if(count == -1) {
					current.setOverlap(true);
				} else {
					copies += count;
					currentChildren.clear();
					currentChildren.addAll(merged.getChildren());
				}
			}
			nodes = nextNodes;
		}
		return root;
	}

	private static void cover(List<ExpressionNode> siblings, ExpressionNode starNode) {
		for(ExpressionNode targetNode : siblings) {
			if(starNode != targetNode) {
				targetNode.cover(starNode.getFilterType());
			}
		}
	}

	/**
	 * Merge star nodes into their siblings, for all levels below a node.
	 *
	 * @param node top node
	 * @param maxCopies maximum number of nodes to add
	 * @return the number of nodes added, or -1 if above the limit, in which case the node is partially merged
	 */

	private static int mergeStars(ExpressionNode node, int maxCopies) {
		int copies = 0;
		List<ExpressionNode> nodes = new ArrayList<>();
		nodes.add(node);
		while(!nodes.isEmpty()) {
			List<ExpressionNode> nextNodes = new ArrayList<>();
			for(ExpressionNode current : nodes) {
				List<ExpressionNode> currentChildren = current.getChildren();
				
				ExpressionNode starNode = current.find(AbstractPathJsonFilter.STAR);
				if(starNode != null && starNode.hasFilterType()) {
					cover(currentChildren, starNode);
				} else if(starNode != null) {
					for(ExpressionNode targetNode : currentChildren) {
						if(starNode == targetNode) {
							continue;
						}
						for(ExpressionNode child : starNode.getChildren()) {
							copies += targetNode.countAppend(child);
							if(copies > maxCopies) {
								return -1;
							}
							targetNode.append(child);
						}
					}
				}
				nextNodes.addAll(currentChildren);
			}
			nodes = nextNodes;
		}
		return copies;
	}
	

	private List<List<String>> filter(Collection<List<String>> paths) {
		List<List<String>> sorted = new ArrayList<>(paths);
		sorted.sort((a, b) -> Integer.compare(a.size(), b.size()));
		
		List<List<String>> filteredPaths = new ArrayList<>(sorted.size());
		
		// filter, comparing parsed paths so that slash and dot notation can be mixed
		// /one/two/three
		// $.one.two.three.four <--- removed
		// /one/two/threes/fours <--- kept
		
		add:
		for(List<String> path : sorted) {
			for (List<String> filteredPath : filteredPaths) {
				if(filteredPath.size() < path.size() && path.subList(0, filteredPath.size()).equals(filteredPath)) {
					continue add;
				}
			}
			filteredPaths.add(path);
		}
		return filteredPaths;
	}
	
	protected static String[] parse(String expression) {
		if(expression.startsWith("$")) {
			expression = expression.substring(1);
		}
		String[] split = expression.split("/|\\.");
		String[] elementPath = new String[split.length - 1];
		for(int k = 0; k < elementPath.length; k++) {
			elementPath[k] = AbstractPathJsonFilter.intern(split[k + 1]);
		}
		return elementPath;
	}

	public ExpressionNode toExpressionNode(List<String> pathsList, List<FilterType> typesList) {
		return toExpressionNode(pathsList.toArray(new String[pathsList.size()]), typesList.toArray(new FilterType[typesList.size()]));
	}
}
