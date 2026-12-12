package com.github.skjolber.jsonfilter.fuzz;

import java.util.List;

import com.github.skjolber.jsonfilter.test.truth.MaxSizeJsonFilterAssertion;

/**
 * The rules of {@link MaxSizeJsonFilterAssertion} for the output with a max size, which the directory tests apply to every max size of
 * the test documents: a single JSON value whose tokens are a prefix of the output without max size, which closes what is open.
 */

public class MaxSizeRules extends MaxSizeJsonFilterAssertion {

	private MaxSizeRules() {
	}

	/** @return null, or what is wrong with the output */
	public static String failure(byte[] output, int maxSize, byte[] input, List<String> expected, boolean complete) {
		return getMaxSizeFailure(output, maxSize, getLeadingWhitespace(input) + 2, expected, complete);
	}

	/** @return null, or what is wrong with the output */
	public static String failure(String output, int maxSize, String input, List<String> expected, boolean complete) {
		return getMaxSizeFailure(output, maxSize, getLeadingWhitespace(input) + 2, expected, complete);
	}

	/** @return the size below which the output with max size may be empty: the leading whitespace and the smallest value */
	public static int minimumSize(byte[] input) {
		return getLeadingWhitespace(input) + 2;
	}

	/** @return the tokens (type and text), or null if not a single JSON value */
	public static List<String> tokens(byte[] json) {
		return getTokens(json);
	}

	/** @return the tokens (type and text), or null if not a single JSON value */
	public static List<String> tokens(String json) {
		return getTokens(json);
	}
}
