package com.github.skjolber.jsonfilter.core;

/**
 * How core path filters account for replacements that can increase the output size.
 * Both modes scan a document once.
 */
public enum MaxSizeMode {
	/**
	 * Stop checking the size when the remaining input fits. Later replacements can
	 * take the output over the target. This is the default.
	 */
	LENIENT,

	/** Keep checking the remaining budget while path replacements can grow the output. */
	STRICT
}
