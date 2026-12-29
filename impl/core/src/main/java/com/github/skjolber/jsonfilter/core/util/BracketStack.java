package com.github.skjolber.jsonfilter.core.util;

import java.util.Arrays;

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
		return Arrays.copyOf(squareBrackets, Math.min(squareBrackets.length * 2, MAX_LEVELS + 1));
	}

	/**
	 * Get a larger stack, with the same content, without a limit on the number of levels. For the scans from the start
	 * and from the end, which must give the same result, but do not read the same part of the document. They
	 * call {@link #checkLevels(int)} for the levels which are open at the cut, which are the same for both.
	 *
	 * @param squareBrackets full stack
	 * @return larger stack
	 */

	public static boolean[] growWithoutLimit(boolean[] squareBrackets) {
		return Arrays.copyOf(squareBrackets, squareBrackets.length * 2);
	}

	/**
	 * Check the number of levels which must be closed.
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
