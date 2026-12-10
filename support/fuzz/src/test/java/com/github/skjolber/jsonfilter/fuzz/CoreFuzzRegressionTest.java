package com.github.skjolber.jsonfilter.fuzz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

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
}
