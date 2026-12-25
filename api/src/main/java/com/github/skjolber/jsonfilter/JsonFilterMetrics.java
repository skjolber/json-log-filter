package com.github.skjolber.jsonfilter;

/**
 * 
 * Interface for recording the filtering operation.
 * <br>
 * Metrics are recorded while filtering, so they are also updated if filtering is not successful,
 * i.e. the filter returns false or null. It is then up to the caller to reset them.
 *
 */

public interface JsonFilterMetrics {

	/**
	 * Record string value truncated
	 * 
	 * @param count number of values, or -1 if unknown count
	 */
	
	void onMaxStringLength(int count);
	
	/**
	 * Record document truncated by max size.
	 * <br>
	 * The count is approximate, and can include whitespace which a filter removes: the core filters also record
	 * the whitespace they remove around a document which is a single string, number, true, false or null.
	 * It can also be more than what was left out, even more than the input: the core filters leave out the
	 * leading whitespace of a document which is over max size, and some of them then count all of the document.
	 * 
	 * @param count approximate size of the input left out, in characters or bytes like the input size, or -1 if unknown
	 */
	
	void onMaxSize(int count);
	
	/**
	 * Record value(s) pruned (deleted)
	 * 
	 * @param count number of values, or -1 if unknown count
	 */
	
	void onPrune(int count);
	
	/**
	 * Record value(s) anonymized
	 * 
	 * @param count number of values, or -1 if unknown count
	 */
	
	void onAnonymize(int count);

	/**
	 * Record filter operation
	 * 
	 * @param inputSize total input size in characters or bytes
	 */
	
	void onInput(int inputSize);

	/**
	 * Record filter operation
	 * 
	 * @param outputSize total output size in characters or bytes
	 */
	
	void onOutput(int outputSize);
}
