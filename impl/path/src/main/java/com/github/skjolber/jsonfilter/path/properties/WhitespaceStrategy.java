package com.github.skjolber.jsonfilter.path.properties;

/**
 * Strategy for dealing with whitespace.
 * Whitespace removal comes at a performance cost and is usually not necessary for response payloads.
 */

public enum WhitespaceStrategy {
	
	/** Never remove whitespace **/
	NEVER,
	/** Always remove whitespace. **/
	ALWAYS,
	/**
	 * Remove whitespace only from a document over the max size, so that more of it fits. A document within the max size keeps its
	 * whitespace, linebreaks included; without a max size, the same as {@link #NEVER}.
	 */
	ON_DEMAND
	;
	
}
