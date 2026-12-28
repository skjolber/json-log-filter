package com.github.skjolber.jsonfilter.jmh;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.core.MaxSizeJsonFilter;
import com.github.skjolber.jsonfilter.jackson.JacksonMaxSizeJsonFilter;

public class BenchmarkRunnerTest {

	@TempDir
	Path directory;

	@Test
	public void testBytesAreComparable() throws Exception {
		// 5 characters, but 6 bytes
		Files.write(directory.resolve("test.json"), "[\"\u00e9\"]".getBytes(StandardCharsets.UTF_8));
		File file = directory.toFile();

		for(int maxSize = 5; maxSize <= 6; maxSize++) {
			JacksonBenchmarkRunner jackson = new JacksonBenchmarkRunner(file, true, new JacksonMaxSizeJsonFilter(maxSize), false);
			BenchmarkRunner<JsonFilter> core = new BenchmarkRunner<>(file, true, new MaxSizeJsonFilter(maxSize), false);

			// an empty array if max size is less than the size in bytes
			int expected = maxSize == 5 ? 2 : 6;
			assertEquals(expected, core.benchmarkBytes());
			assertEquals(expected, jackson.benchmarkBytes());
			assertEquals(5, jackson.benchmarkBytesToChars());
		}
	}
}
