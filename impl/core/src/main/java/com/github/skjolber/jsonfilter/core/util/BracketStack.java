package com.github.skjolber.jsonfilter.core.util;

import java.util.Arrays;

/**
 * The open objects and arrays, so that a document which is cut can be closed: true for an array.
 * The stack does not grow beyond {@link #MAX_SIZE}.
 */

public final class BracketStack {

	/**
	 * Max size of the stack. A stack is full when the number of levels is its size, so this is for documents with
	 * less than 512 levels of objects and arrays.
	 */
	public static final int MAX_SIZE = 512;

	private BracketStack() {
	}

	/**
	 * Get a larger stack, with the same content. The size is doubled, so that the total amount of copying is
	 * proportional to the number of levels.
	 *
	 * @param squareBrackets full stack
	 * @return larger stack
	 * @throws IllegalArgumentException if the stack already has the max size
	 */

	public static boolean[] grow(boolean[] squareBrackets) {
		if(squareBrackets.length >= MAX_SIZE) {
			throw new IllegalArgumentException("Document has " + MAX_SIZE + " levels or more");
		}
		return Arrays.copyOf(squareBrackets, squareBrackets.length * 2);
	}
}
