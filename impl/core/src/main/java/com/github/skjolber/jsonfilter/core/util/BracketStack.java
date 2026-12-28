package com.github.skjolber.jsonfilter.core.util;

/**
 * The open objects and arrays, so that a document which is cut can be closed: true for an array.
 */

public final class BracketStack {

	/** Max levels of objects and arrays, the same as the default in Jackson. */
	public static final int MAX_LEVELS = 500;

	private BracketStack() {
	}

	/**
	 * Get a larger stack, with the same content. The size is doubled, so that the total amount of copying is
	 * proportional to the number of levels.
	 *
	 * @param squareBrackets full stack
	 * @return larger stack
	 * @throws IllegalArgumentException if there are more than {@link #MAX_LEVELS} levels
	 */

	public static boolean[] grow(boolean[] squareBrackets) {
		if(squareBrackets.length > MAX_LEVELS) {
			throw new IllegalArgumentException("Document has more than " + MAX_LEVELS + " levels");
		}
		// the stack is grown when full, so there is one more than the max number of levels
		boolean[] next = new boolean[Math.min(squareBrackets.length * 2, MAX_LEVELS + 1)];
		System.arraycopy(squareBrackets, 0, next, 0, squareBrackets.length);
		return next;
	}
}
