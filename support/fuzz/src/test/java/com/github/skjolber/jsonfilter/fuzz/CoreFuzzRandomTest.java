package com.github.skjolber.jsonfilter.fuzz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Paths;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Random JSON-aware inputs for {@link CoreFuzzTarget} ({@link CoreFuzzInputs}, without Jazzer and without coverage guidance), which reach
 * documents that are valid JSON far more often than Jazzer does.
 * <ul>
 * <li>In the build, 100,000 inputs with a fixed seed: each must pass.</li>
 * <li>With {@code -Dfuzz.duration=seconds}, inputs for that long instead, which go on after a finding and save the first three of each
 * signature to {@code -Dfuzz.findings} (default target/fuzz/findings). With {@code -Dfuzz.seed}, and with {@code -Dfuzz.mode=baseline}
 * the test documents as they are, with random configurations.</li>
 * </ul>
 */

public class CoreFuzzRandomTest {

	@Test
	@DisabledIfSystemProperty(named = "fuzz.duration", matches = ".+")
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

	@Test
	@EnabledIfSystemProperty(named = "fuzz.duration", matches = ".+")
	public void fuzz() throws IOException {
		String mode = System.getProperty("fuzz.mode", "random");
		if(!mode.equals("random") && !mode.equals("baseline")) {
			throw new IllegalArgumentException("Expected fuzz.mode random or baseline, not " + mode);
		}
		long seed = Long.getLong("fuzz.seed", System.nanoTime());
		int signatures = CoreFuzzInputs.run(mode.equals("random"), Long.getLong("fuzz.duration"), seed, Paths.get(System.getProperty("fuzz.findings", "target/fuzz/findings")));
		assertEquals(0, signatures, () -> "Findings with seed " + seed + ", see above");
	}
}
