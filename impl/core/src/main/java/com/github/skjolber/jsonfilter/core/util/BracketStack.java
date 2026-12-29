package com.github.skjolber.jsonfilter.core.util;

import java.util.Arrays;

/**
 * The open objects and arrays, so that a document which is cut can be closed: true for an array.
 */

public final class BracketStack {

	/** Max open levels of objects and arrays where a document is cut, the same as the default max levels in Jackson. */
	public static final int MAX_LEVELS = 500;

	private BracketStack() {
	}

	/**
	 * Get a larger stack, with the same content. The size is doubled, so that the total amount of copying is
	 * proportional to the number of levels.
	 *
	 * @param squareBrackets full stack
	 * @return larger stack
	 */

	public static boolean[] grow(boolean[] squareBrackets) {
		return Arrays.copyOf(squareBrackets, squareBrackets.length * 2);
	}

	/**
	 * Check the number of open levels where a document is cut. This number depends neither on the direction of the
	 * scan nor on how much of the document was read, as opposed to the number of levels seen so far.
	 *
	 * @param level number of open levels
	 * @throws IllegalArgumentException if there are more than {@link #MAX_LEVELS} levels
	 */

	public static void checkLevels(int level) {
		if(level > MAX_LEVELS) {
			throw new IllegalArgumentException("Document has more than " + MAX_LEVELS + " open levels");
		}
	}
}
