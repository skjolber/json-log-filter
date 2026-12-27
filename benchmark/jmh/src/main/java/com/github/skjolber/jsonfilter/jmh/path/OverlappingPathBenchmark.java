package com.github.skjolber.jsonfilter.jmh.path;

import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;
import com.github.skjolber.jsonfilter.base.path.ExpressionNodeFactory;
import com.github.skjolber.jsonfilter.base.path.PathItem;
import com.github.skjolber.jsonfilter.base.path.PathItemFactory;

/**
 * Matching of path expressions with wildcards at different depths, using a tree of all the combinations, or, if they
 * are above the limit, resolving the overlap when matching. A limit of zero always does the latter.
 * <br><br>
 * The names are random, so all parts of the tree are visited. Large trees do not fit in the CPU caches.
 */

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 10, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(3)
public class OverlappingPathBenchmark {

	private static final int PATHS = 4096;

	/** See {@linkplain OverlappingPaths} */
	@Param(value={"deep-6", "deep-10", "deep-14", "keys-10-5", "sections-40"})
	private String set;

	@Param(value={"0", "1024", "65536"})
	private int maxStarCopies;

	private PathItem root;
	private char[][][] names;

	@Setup
	public void init() {
		OverlappingPaths paths = new OverlappingPaths(set);
		String[] expressions = paths.getExpressions();
		FilterType[] types = new FilterType[expressions.length];
		Arrays.fill(types, FilterType.ANON);

		root = new PathItemFactory().create(new ExpressionNodeFactory(maxStarCopies).toExpressionNode(expressions, types));

		names = new char[PATHS][][];
		for(int i = 0; i < names.length; i++) {
			String[] path = paths.nextPath();
			names[i] = new char[path.length][];
			for(int k = 0; k < path.length; k++) {
				names[i][k] = path[k].toCharArray();
			}
		}
		int hits = match();
		if(hits < PATHS / 10 || hits > PATHS * 9 / 10) {
			throw new IllegalStateException("Expected both hits and misses, got " + hits + " hits for " + PATHS + " paths");
		}
	}

	/** One operation is PATHS random paths, from the root and down. */
	@Benchmark
	public int match() {
		int count = 0;
		for(char[][] path : names) {
			PathItem item = root;
			for(int k = 0; k < path.length; k++) {
				item = item.matchPath(k + 1, path[k], 0, path[k].length);
				if(item.hasType()) {
					count++;
					break;
				}
			}
		}
		return count;
	}
}
