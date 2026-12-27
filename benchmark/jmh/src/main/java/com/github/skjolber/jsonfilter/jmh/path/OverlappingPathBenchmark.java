package com.github.skjolber.jsonfilter.jmh.path;

import java.util.Arrays;
import java.util.Random;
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

	private static final int DOCUMENTS = 4096;

	/** Number of expressions, i.e. the depth of the deepest is one or two more. */
	@Param(value={"6", "8", "10", "12", "14"})
	private int paths;

	@Param(value={"0", "1024", "65536"})
	private int maxStarCopies;

	private PathItem root;
	private char[][] names;

	@Setup
	public void init() {
		String[] expressions = OverlappingPathFilterBenchmark.toExpressions(paths);
		FilterType[] types = new FilterType[expressions.length];
		Arrays.fill(types, FilterType.ANON);

		root = new PathItemFactory().create(new ExpressionNodeFactory(maxStarCopies).toExpressionNode(expressions, types));

		Random random = new Random(1);
		names = new char[DOCUMENTS * paths][];
		for(int i = 0; i < names.length; i++) {
			names[i] = new char[] {random.nextBoolean() ? 'x' : 'y'};
		}
	}

	/** One operation is DOCUMENTS random paths, from the root and down. */
	@Benchmark
	public int match() {
		int count = 0;
		int offset = 0;
		for(int i = 0; i < DOCUMENTS; i++) {
			PathItem item = root.matchPath(1, new char[]{'r'}, 0, 1);
			for(int k = 0; k < paths; k++) {
				char[] name = names[offset++];
				// each name is at the next level
				PathItem next = item.matchPath(k + 2, name, 0, 1);
				if(next.getLevel() > k + 2) {
					count++;
				}
				item = next;
			}
		}
		return count;
	}
}
