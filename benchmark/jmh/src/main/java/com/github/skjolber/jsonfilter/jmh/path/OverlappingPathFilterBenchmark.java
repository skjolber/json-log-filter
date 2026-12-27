package com.github.skjolber.jsonfilter.jmh.path;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.base.AbstractMultiPathJsonFilter;
import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;
import com.github.skjolber.jsonfilter.base.path.ExpressionNodeFactory;
import com.github.skjolber.jsonfilter.base.path.PathItemFactory;
import com.github.skjolber.jsonfilter.core.DefaultJsonFilterFactory;

/**
 * Filters with overlapping wildcards, on varied documents, so that all parts of the path tree are visited.
 * <br><br>
 * In a service, filtering is a small part of the work, so the path tree is often no longer in the CPU caches when the
 * next document is filtered. The cold benchmark does the same, by reading a large array before each document. Compare
 * results for the same benchmark and set only, the documents differ between sets.
 */

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 10, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(3)
public class OverlappingPathFilterBenchmark {

	private static final int DOCUMENTS = 512;

	/** See {@linkplain OverlappingPaths} */
	@Param(value={"deep-6", "deep-10", "deep-14", "keys-10-5", "sections-40"})
	private String set;

	/** Limit for merging wildcards, i.e. zero is never and 65536 is always. The filters use 1024. */
	@Param(value={"1024", "65536"})
	private int maxStarCopies;

	private JsonFilter filter;
	private char[][] documents;
	private int next;

	private final StringBuilder output = new StringBuilder(256 * 1024);

	/** Larger than the CPU caches */
	@State(Scope.Thread)
	public static class ColdCaches {
		private final byte[] memory = new byte[128 * 1024 * 1024];

		@Setup(Level.Invocation)
		public void flush() {
			for(int i = 0; i < memory.length; i += 64) {
				memory[i]++;
			}
		}
	}

	@Setup
	public void init() throws Exception {
		OverlappingPaths paths = new OverlappingPaths(set);
		String[] expressions = paths.getExpressions();

		DefaultJsonFilterFactory factory = new DefaultJsonFilterFactory();
		factory.setAnonymize(expressions);
		filter = factory.newJsonFilter();

		// the limit is not configurable for filters
		FilterType[] types = new FilterType[expressions.length];
		Arrays.fill(types, FilterType.ANON);
		Field field = AbstractMultiPathJsonFilter.class.getDeclaredField("pathItem");
		field.setAccessible(true);
		field.set(filter, new PathItemFactory().create(new ExpressionNodeFactory(maxStarCopies).toExpressionNode(expressions, types)));

		documents = new char[DOCUMENTS][];
		for(int i = 0; i < DOCUMENTS; i++) {
			documents[i] = paths.nextDocument().toCharArray();
		}

		// flushing the caches takes so long that there are too few calls during warmup for the filter to be compiled
		for(int i = 0; i < 200 * DOCUMENTS; i++) {
			filterNext();
		}
	}

	private int filterNext() {
		char[] document = documents[next];
		next = (next + 1) % DOCUMENTS;

		output.setLength(0);
		if(!filter.process(document, 0, document.length, output)) {
			throw new IllegalStateException();
		}
		return output.length();
	}

	@Benchmark
	public int warm() {
		return filterNext();
	}

	@Benchmark
	public int cold(ColdCaches caches) {
		return filterNext();
	}
}
