package com.github.skjolber.jsonfilter.fuzz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.core.DefaultJsonLogFilterBuilder;

/**
 * Replays the inputs of {@link CoreFuzzTarget} in src/test/resources/fuzz (see the README.txt there), and some random ones, without
 * Jazzer.
 */

public class CoreFuzzRegressionTest {

	private static final Path INPUTS = Paths.get("src/test/resources/fuzz");

	@Test
	public void replay() throws IOException {
		List<Path> files;
		try (Stream<Path> stream = Files.list(INPUTS)) {
			files = stream.filter(p -> !p.getFileName().toString().endsWith(".txt")).sorted().toList();
		}
		for(Path file : files) {
			byte[] data = Files.readAllBytes(file);
			assertNull(CoreFuzzTarget.check(data), () -> file + ": " + CoreFuzzTarget.decode(data));
		}
		System.out.println("Replayed " + files.size() + " inputs");
	}

	@Test
	public void random() throws IOException {
		CoreFuzzInputs inputs = new CoreFuzzInputs(CoreFuzzInputs.corpus(16 * 1024));
		Random random = new Random(7);
		long before = CoreFuzzTarget.STATISTICS.inputs;
		for(int i = 0; i < 100000; i++) {
			byte[] data = inputs.input(random);
			assertNull(CoreFuzzTarget.check(data), () -> "Input " + CoreFuzzTarget.decode(data));
		}
		assertEquals(100000, CoreFuzzTarget.STATISTICS.inputs - before);
		System.out.println(CoreFuzzTarget.STATISTICS);
	}

	/**
	 * A known bug, which {@link CoreFuzzTarget#check} lets pass: with max string length 0, a document which is a single string, which
	 * starts with a hex digit, is rejected. If this test fails because the bug is fixed, remove that rule (see AGENTS.md).
	 */
	/**
	 * A known bug, which {@link CoreFuzzTarget#knownThrow} lets pass: a \\u escape without its hex digits, which is not valid JSON, makes the
	 * filters throw. If this test fails because the bug is fixed, remove that rule (see AGENTS.md).
	 */
	@Test
	public void knownBugThrowsOnInvalidUnicodeEscape() {
		String document = "{\",n\\uD8D\\u\"\\\"00e\"}";
		JsonFilter filter = DefaultJsonLogFilterBuilder.createInstance().withMaxStringLength(0).build();
		assertThrows(IndexOutOfBoundsException.class, () -> filter.process(document));
		assertThrows(IndexOutOfBoundsException.class, () -> filter.process(document.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	public void knownBugMaxStringLengthZero() {
		JsonFilter filter = DefaultJsonLogFilterBuilder.createInstance().withMaxStringLength(0).build();
		assertNull(filter.process("\"asd\""));
		assertNull(filter.process("\"asd\"".getBytes(StandardCharsets.UTF_8)));
		assertEquals("\"xyz\"", filter.process("\"xyz\""));
	}

	/**
	 * A known bug, which {@link CoreFuzzTarget#lastStringUntruncated} lets pass: with max size, the last string is not truncated. If this
	 * test fails because the bug is fixed, remove that rule (see AGENTS.md).
	 */
	@Test
	public void knownBugLastStringNotTruncated() {
		String document = "{\"x\":{\"y\":{\"k\":\"abcdefghijklmnopqrstuvw\"  ,\"n\":null}}}";
		JsonFilter filter = DefaultJsonLogFilterBuilder.createInstance().withMaxStringLength(15).withAnonymizePaths("/a/c").withMaxSize(43).build();
		String bug = "{\"x\":{\"y\":{\"k\":\"abcdefghijklmnopqrstuvw\"}}}";
		assertEquals(bug, filter.process(document));
		assertEquals(bug, new String(filter.process(document.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
	}
}
