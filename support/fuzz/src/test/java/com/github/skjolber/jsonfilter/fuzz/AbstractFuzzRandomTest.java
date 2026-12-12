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
 * Random JSON-aware inputs for a fuzz target ({@link CoreFuzzInputs}, without Jazzer and without coverage guidance), which reach documents
 * that are valid JSON far more often than Jazzer does.
 * <ul>
 * <li>In the build, a number of inputs with a fixed seed: each must pass.</li>
 * <li>With {@code -Dfuzz.duration=seconds}, inputs for that long instead, which go on after a finding and save the first three of each
 * signature to {@code -Dfuzz.findings} (default target/fuzz/findings). With {@code -Dfuzz.seed}, and with {@code -Dfuzz.mode=baseline}
 * the test documents as they are, with random configurations.</li>
 * </ul>
 */

public abstract class AbstractFuzzRandomTest {

	private final CoreFuzzInputs.Target target;
	private final int inputs;

	protected AbstractFuzzRandomTest(CoreFuzzInputs.Target target, int inputs) {
		this.target = target;
		this.inputs = inputs;
	}

	@Test
	@DisabledIfSystemProperty(named = "fuzz.duration", matches = ".+")
	public void random() throws IOException {
		CoreFuzzInputs generator = new CoreFuzzInputs(CoreFuzzInputs.corpus(16 * 1024));
		Random random = new Random(7);
		long before = target.statistics().inputs;
		for(int i = 0; i < inputs; i++) {
			byte[] data = generator.input(random);
			assertNull(target.check(data), () -> "Input " + target.decode(data));
		}
		assertEquals(inputs, target.statistics().inputs - before);
		System.out.println(target.statistics());
	}

	@Test
	@EnabledIfSystemProperty(named = "fuzz.duration", matches = ".+")
	public void fuzz() throws IOException {
		String mode = System.getProperty("fuzz.mode", "random");
		if(!mode.equals("random") && !mode.equals("baseline")) {
			throw new IllegalArgumentException("Expected fuzz.mode random or baseline, not " + mode);
		}
		long seed = Long.getLong("fuzz.seed", System.nanoTime());
		int signatures = CoreFuzzInputs.run(target, mode.equals("random"), Long.getLong("fuzz.duration"), seed,
				Paths.get(System.getProperty("fuzz.findings", "target/fuzz/findings")));
		assertEquals(0, signatures, () -> "Findings with seed " + seed + ", see above");
	}
}
