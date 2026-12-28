package com.github.skjolber.jsonfilter.jmh.path;

import java.util.Random;

/**
 * Expressions with overlapping wildcards, and random documents to go with them. All parts of the path tree are visited.
 */

class OverlappingPaths {

	/** number of object names above the deepest and most shallow keys */
	private final int depth;
	private final int minDepth;
	private final String[] expressions;
	/** field names for objects, by level */
	private final String[][] names;
	private final Random random = new Random(1);

	/**
	 * @param set one of <br>
	 * deep-n: the same name at n different depths, i.e. <code>$.r.x.id</code>, <code>$.r.*.x.id</code>, <code>$.r.*.*.x.id</code> <br>
	 * keys-n-m: n keys at each of m levels, i.e. <code>$.key0</code>, <code>$.*.key0</code>. Nothing to copy when merging. <br>
	 * sections-n: n sections with a key each, plus n keys in any section, i.e. <code>$.section0.own0</code> and <code>$.*.key0</code>
	 */
	OverlappingPaths(String set) {
		String[] parts = set.split("-");
		int count = Integer.parseInt(parts[1]);
		switch(parts[0]) {
		case "deep" :
			minDepth = 2;
			depth = count + 2;
			expressions = new String[count];
			for(int i = 0; i < count; i++) {
				expressions[i] = "$.r" + ".*".repeat(i) + ".x.id";
			}
			names = new String[depth][];
			for(int i = 0; i < depth; i++) {
				names[i] = i == 0 ? new String[] {"r"} : new String[] {"x", "y"};
			}
			break;
		case "keys" :
			minDepth = 0;
			depth = Integer.parseInt(parts[2]) - 1;
			expressions = new String[count * (depth + 1)];
			for(int i = 0; i < expressions.length; i++) {
				expressions[i] = "$" + ".*".repeat(i / count) + ".key" + i % count;
			}
			names = new String[depth][];
			for(int i = 0; i < depth; i++) {
				names[i] = new String[] {"customer", "order", "product", "address"};
			}
			break;
		case "sections" :
			minDepth = 1;
			depth = 1;
			expressions = new String[2 * count];
			names = new String[][] {new String[count]};
			for(int i = 0; i < count; i++) {
				expressions[2 * i] = "$.section" + i + ".own" + i;
				expressions[2 * i + 1] = "$.*.key" + i;
				names[0][i] = "section" + i;
			}
			break;
		default : throw new IllegalArgumentException(set);
		}
	}

	String[] getExpressions() {
		return expressions;
	}

	/** Field names from the root and down to a value, at a random level */
	String[] nextPath() {
		int length = minDepth + random.nextInt(depth - minDepth + 1);
		String[] path = new String[length + 1];
		for(int i = 0; i < length; i++) {
			path[i] = pick(names[i]);
		}
		path[length] = nextKey();
		return path;
	}

	String nextDocument() {
		StringBuilder builder = new StringBuilder();
		appendObject(builder, 0);
		return builder.toString();
	}

	private void appendObject(StringBuilder builder, int level) {
		builder.append("{\"").append(nextKey()).append("\":\"value\"");
		if(level < depth) {
			int count = level == 0 || random.nextInt(3) == 0 ? 2 : 1;
			for(int i = 0; i < count; i++) {
				builder.append(",\"").append(pick(names[level])).append("\":");
				appendObject(builder, level + 1);
			}
		}
		builder.append('}');
	}

	/** A key from the expressions, or another key */
	private String nextKey() {
		if(random.nextInt(3) == 0) {
			return "other";
		}
		String expression = pick(expressions);
		return expression.substring(expression.lastIndexOf('.') + 1);
	}

	private String pick(String[] values) {
		return values[random.nextInt(values.length)];
	}
}
