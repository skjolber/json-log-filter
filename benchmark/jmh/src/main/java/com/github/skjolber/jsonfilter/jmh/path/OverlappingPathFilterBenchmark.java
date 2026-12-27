package com.github.skjolber.jsonfilter.jmh.path;

import java.util.Random;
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
import com.github.skjolber.jsonfilter.core.DefaultJsonFilterFactory;

/**
 * Filters with wildcards at different depths, on varied documents, so that all parts of the path tree are visited.
 * <br><br>
 * In a service, filtering is a small part of the work, so the path tree is often no longer in the CPU caches when the
 * next document is filtered. The cold benchmark does the same, by reading a large array before each document. Compare
 * results for the same benchmark and number of paths only; the documents grow with the number of paths.
 */

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 10, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(3)
public class OverlappingPathFilterBenchmark {

	private static final int DOCUMENTS = 512;

	/** Number of expressions, i.e. the depth of the deepest is one or two more. */
	@Param(value={"4", "8", "10", "12", "14"})
	private int paths;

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

	/** The same name at different depths */
	static String[] toExpressions(int count) {
		String[] expressions = new String[count];
		StringBuilder prefix = new StringBuilder("$.r");
		for(int i = 0; i < count; i++) {
			expressions[i] = prefix + ".x.id";
			prefix.append(".*");
		}
		return expressions;
	}

	@Setup
	public void init() {
		DefaultJsonFilterFactory factory = new DefaultJsonFilterFactory();
		factory.setAnonymize(toExpressions(paths));
		filter = factory.newJsonFilter();

		Random random = new Random(1);
		documents = new char[DOCUMENTS][];
		for(int i = 0; i < DOCUMENTS; i++) {
			StringBuilder builder = new StringBuilder();
			builder.append("{\"r\":");
			appendDocument(random, builder, 0, paths + 1);
			builder.append('}');
			documents[i] = builder.toString().toCharArray();
		}
	}

	private static void appendDocument(Random random, StringBuilder builder, int level, int depth) {
		builder.append("{\"id\":\"1\"");
		if(level < depth) {
			int count = random.nextInt(3) == 0 ? 2 : 1;
			for(int i = 0; i < count; i++) {
				builder.append(",\"").append(random.nextBoolean() ? 'x' : 'y').append("\":");
				appendDocument(random, builder, level + 1, depth);
			}
		}
		builder.append('}');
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
