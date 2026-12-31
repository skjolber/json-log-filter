package com.github.skjolber.jsonfilter.core.util;

import java.util.Arrays;

/**
 * The open objects and arrays, so that a document which is cut can be closed: true for an array.
 * The stack does not grow beyond {@link #MAX_LEVELS} levels.
 */

public final class BracketStack {

	/** Max levels of objects and arrays, the same as the default max levels in Jackson. */
	public static final int MAX_LEVELS = 500;

	private BracketStack() {
	}

	/**
	 * Get a larger stack, with the same content. The size is doubled, so that the total amount of copying is
	 * proportional to the number of levels, up to {@link #MAX_LEVELS} levels.
	 *
	 * @param squareBrackets full stack
	 * @return larger stack
	 * @throws IllegalArgumentException if the stack already has room for {@link #MAX_LEVELS} levels
	 */

	public static boolean[] grow(boolean[] squareBrackets) {
		// the stack is full when the level is its length, so one more than the max levels
		if(squareBrackets.length > MAX_LEVELS) {
			throw new IllegalArgumentException("Document has more than " + MAX_LEVELS + " levels");
		}
		return Arrays.copyOf(squareBrackets, Math.min(squareBrackets.length * 2, MAX_LEVELS + 1));
	}
}
