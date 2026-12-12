package com.github.skjolber.jsonfilter.fuzz;

/** Random inputs for {@link PathFuzzTarget}, see {@link AbstractFuzzRandomTest}: 50,000 in the build, as each builds several filters. */

public class PathFuzzRandomTest extends AbstractFuzzRandomTest {

	public PathFuzzRandomTest() {
		super(CoreFuzzInputs.PATH, 50000);
	}
}
