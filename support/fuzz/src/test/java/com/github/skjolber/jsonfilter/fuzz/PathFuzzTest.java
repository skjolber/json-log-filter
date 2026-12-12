package com.github.skjolber.jsonfilter.fuzz;

import java.io.IOException;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Timeout;

import com.code_intelligence.jazzer.junit.DictionaryFile;
import com.code_intelligence.jazzer.junit.FuzzTest;

/**
 * Coverage guided fuzzing of {@link PathFuzzTarget} (the path module) with Jazzer, like {@link CoreFuzzTest}.
 * <ul>
 * <li>In the build (regression mode), {@link #check(byte[])} runs the inputs in src/test/resources/com/github/skjolber/jsonfilter/fuzz/PathFuzzTestInputs/check
 * (described in PathFuzzTestInputs.txt next to it): each must pass.</li>
 * <li>With the environment variable {@code JAZZER_FUZZ=1}, it fuzzes, for {@code -Djazzer.max_duration} (default 5 minutes). Jazzer keeps the
 * inputs it finds interesting in .cifuzz-corpus, and writes a finding to the inputs directory above, where it fails the build until it is
 * fixed or explained (see AGENTS.md).</li>
 * </ul>
 * Instrumentation is configured in junit-platform.properties.
 */

public class PathFuzzTest {

	@BeforeAll
	public static void seedCorpus() throws IOException {
		CoreFuzzInputs.seedCorpus(PathFuzzTest.class);
	}

	@AfterAll
	public static void statistics() {
		System.out.println("Fuzz target: " + PathFuzzTarget.STATISTICS);
	}

	/** Throws on the first difference, an exception class per check, so that Jazzer keeps findings of different checks apart. */

	@Timeout(30) // for each input; when fuzzing, an input which takes longer is a finding
	@DictionaryFile(resourcePath = "fuzz.dict")
	@FuzzTest
	public void check(byte[] data) {
		PathFuzzTarget.fuzzerTestOneInput(data);
	}
}
