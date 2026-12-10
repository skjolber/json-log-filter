package com.github.skjolber.jsonfilter.asm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Replays the inputs of {@link AsmFuzzTarget} in src/test/resources/asm-fuzz (findings of the fuzzer, once fixed),
 * and some random ones, without Jazzer.
 */

public class AsmFuzzRegressionTest {

	private static final Path INPUTS = Paths.get("src/test/resources/asm-fuzz");

	@Test
	public void replay() throws IOException {
		assertTrue(NativeLibrary.isAvailable(), () -> "Native library unavailable: " + NativeLibrary.getUnavailableCause());
		List<Path> files;
		try (Stream<Path> stream = Files.list(INPUTS)) {
			files = stream.filter(p -> !p.getFileName().toString().endsWith(".txt")).sorted().toList();
		}
		for(Path file : files) {
			byte[] data = Files.readAllBytes(file);
			assertNull(AsmFuzzTarget.check(data), () -> file + ": " + AsmFuzzTarget.decode(data));
		}
		System.out.println("Replayed " + files.size() + " inputs");
	}

	@Test
	public void random() throws IOException {
		assertTrue(NativeLibrary.isAvailable(), () -> "Native library unavailable: " + NativeLibrary.getUnavailableCause());
		AsmFuzzInputs inputs = new AsmFuzzInputs(AsmFuzzInputs.corpus(16 * 1024));
		Random random = new Random(7);
		long before = AsmFuzzTarget.STATISTICS.inputs;
		for(int i = 0; i < 50000; i++) {
			byte[] data = AsmFuzzInputs.input(AsmFuzzInputs.header(random), inputs.document(random));
			assertNull(AsmFuzzTarget.check(data), () -> "Input " + AsmFuzzTarget.decode(data));
		}
		assertEquals(50000, AsmFuzzTarget.STATISTICS.inputs - before);
		System.out.println(AsmFuzzTarget.STATISTICS);
	}
}
