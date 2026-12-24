package com.github.skjolber.jsonfilter.jmh;

import static java.nio.charset.StandardCharsets.UTF_8;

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

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.core.DefaultJsonLogFilterBuilder;

/**
 * An early match in a 16 KB document. Either the path match limit leaves
 * only size filtering to do, or the replacement makes a fitting input grow.
 */
@State(Scope.Thread)
@OutputTimeUnit(TimeUnit.SECONDS)
@BenchmarkMode(Mode.Throughput)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(1)
public class PathMaxSizeAfterMatchBenchmark {

	@Param({"nearEnd", "smallLimit", "replacementGrowth"})
	public String scenario;

	private JsonFilter filter;
	private byte[] bytes;
	private char[] chars;
	private StringBuilder output;

	@Setup
	public void setup() {
		String json = "{\"s\":1,\"v\":[" + "{\"a\":\"example\",\"n\":123},".repeat(680) + "0]}";
		bytes = json.getBytes(UTF_8);
		chars = json.toCharArray();
		output = new StringBuilder(json.length());
		DefaultJsonLogFilterBuilder builder = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizeKeys("s");
		switch(scenario) {
			case "nearEnd":
				builder.withMaxPathMatches(1).withMaxSize(json.length() - 16);
				break;
			case "smallLimit":
				builder.withMaxPathMatches(1).withMaxSize(256);
				break;
			case "replacementGrowth":
				builder.withMaxSize(json.length());
				break;
			default:
				throw new IllegalArgumentException(scenario);
		}
		filter = builder.build();
	}

	@Benchmark
	public byte[] bytes() {
		return filter.process(bytes);
	}

	@Benchmark
	public StringBuilder chars() {
		output.setLength(0);
		if(!filter.process(chars, 0, chars.length, output)) {
			throw new IllegalStateException();
		}
		return output;
	}
}
