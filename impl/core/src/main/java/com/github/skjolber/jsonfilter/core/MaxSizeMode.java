package com.github.skjolber.jsonfilter.core;

/**
 * How core path filters account for replacements that can increase the output size.
 * Both modes match paths once.
 */
public enum MaxSizeMode {
	/**
	 * Stop checking the size when the remaining input fits. Later replacements can
	 * take the output over the target. This is the default.
	 */
	LENIENT,

	/** Enforce the size limit even when path replacements grow the output. */
	STRICT
}
