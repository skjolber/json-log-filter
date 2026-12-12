package com.github.skjolber.jsonfilter.fuzz;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Tools for a finding of {@link CoreFuzzTest} or {@link CoreFuzzRandomTest}, run only when asked for (paths relative to support/fuzz):
 * <ul>
 * <li>{@code -Dfuzz.replay=files or directories, comma separated}: print the signature of each input, or ok and the rules it passed by;
 * fails if one has a finding.</li>
 * <li>{@code -Dfuzz.minimize=file}: delete chunks of the document for as long as the finding keeps its signature, for at most
 * {@code -Dfuzz.minimize.duration} seconds (default 120), and write the result to the file with .min appended, and a .txt which
 * describes it.</li>
 * </ul>
 */

public class CoreFuzzTriageTest {

	@Test
	@EnabledIfSystemProperty(named = "fuzz.replay", matches = ".+")
	public void replay() throws IOException {
		List<Path> inputs = new ArrayList<>();
		for(String name : System.getProperty("fuzz.replay").split(",")) {
			Path path = Paths.get(name.trim());
			if(Files.isDirectory(path)) {
				try (Stream<Path> files = Files.list(path)) {
					files.filter(p -> Files.isRegularFile(p) && !p.toString().endsWith(".txt")).sorted().forEach(inputs::add);
				}
			} else {
				inputs.add(path);
			}
		}
		int failed = 0;
		for(Path input : inputs) {
			if(!CoreFuzzInputs.replay(input)) {
				failed++;
			}
		}
		assertTrue(failed == 0, failed + " of " + inputs.size() + " inputs have a finding");
	}

	@Test
	@EnabledIfSystemProperty(named = "fuzz.minimize", matches = ".+")
	public void minimize() throws IOException {
		Path input = Paths.get(System.getProperty("fuzz.minimize"));
		assertTrue(CoreFuzzInputs.minimize(input, input.resolveSibling(input.getFileName() + ".min"), Long.getLong("fuzz.minimize.duration", 120)),
				input + " has no finding");
	}
}
