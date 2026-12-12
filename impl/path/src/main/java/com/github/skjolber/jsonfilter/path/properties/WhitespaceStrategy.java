package com.github.skjolber.jsonfilter.path.properties;

/**
 * Strategy for dealing with whitespace: when to remove it.
 * Whitespace removal comes at a performance cost and is usually not necessary for response payloads.
 * <p>
 * When whitespace is not to be removed, the non-validating (core) filters keep it, and so do the validating (Jackson) filters
 * which only validate: no anonymize, prune or max string length, and a document within the max size. The other validating
 * filters write the document with Jackson's generator, which removes whitespace whatever the strategy.
 */

public enum WhitespaceStrategy {
	
	/** Never remove whitespace **/
	NEVER,
	/** Always remove whitespace. **/
	ALWAYS,
	/**
	 * Remove whitespace only from a document over the max size, so that more of it fits; without a max size, the same as {@link #NEVER}.
	 */
	ON_DEMAND
	;
	
}
