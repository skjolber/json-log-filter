package com.github.skjolber.jsonfilter.fuzz;

/** Random inputs for {@link CoreFuzzTarget}, see {@link AbstractFuzzRandomTest}: 100,000 in the build. */

public class CoreFuzzRandomTest extends AbstractFuzzRandomTest {

	public CoreFuzzRandomTest() {
		super(CoreFuzzInputs.CORE, 100000);
	}
}
