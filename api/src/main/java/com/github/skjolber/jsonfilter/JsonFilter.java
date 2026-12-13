/***************************************************************************
 * Copyright 2020 Thomas Rorvik Skjolberg
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *	   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * 
 */

package com.github.skjolber.jsonfilter;

/**
 * Filters JSON documents: masks (anonymizes), removes (prunes) or truncates values, and limits the size of the
 * document, typically before the document is handed on to another system, such as logging. <br>
 * <br>
 * Filters are thread-safe: create one and reuse it. Filters are created by a builder, for example the
 * {@code DefaultJsonLogFilterBuilder} of the core module (for JSON which is known to be valid) or the
 * {@code JacksonJsonLogFilterBuilder} of the Jackson module (for JSON from untrusted parties):
 * <pre>{@code
 * JsonFilter filter = DefaultJsonLogFilterBuilder.anonymizeKeys("password", "ssn");
 *
 * String filtered = filter.process(json); // null if the document could not be filtered
 * }</pre>
 * The {@code process} methods which return a document return {@code null}, and those which write to an output
 * return {@code false}, when the document could not be filtered, for example because it is not valid JSON. The
 * caller then decides what to log in its place.
 *
 * @author Thomas Rorvik Skjolberg
 * 
 */

public interface JsonFilter {

	/**
	 * Filter JSON characters to an output StringBuilder.
	 * 
	 * @param chars characters containing JSON to be filtered
	 * @return a String instance if filtering was successful, null otherwise.
	 */

	default String process(char[] chars) {
		return process(chars, null);
	}

	/**
	 * Filter JSON characters to an output StringBuilder.
	 * 
	 * @param chars characters containing JSON to be filtered
	 * @param filterMetrics filter metrics. These are also updated if filtering is not successful; it is then up to the caller to reset them.
	 * @return a String instance if filtering was successful, null otherwise.
	 */

	String process(char[] chars, JsonFilterMetrics filterMetrics);

	
	/**
	 * Filter JSON characters.
	 * 
	 * @param chars characters containing JSON to be filtered
	 * @return a StringBuilder instance filtering was successful, null otherwise.
	 */

	default String process(String chars) {
		return process(chars, (JsonFilterMetrics)null);
	}
	
	/**
	 * Filter JSON characters.
	 * 
	 * @param chars characters containing JSON to be filtered
	 * @param filterMetrics filter metrics. These are also updated if filtering is not successful; it is then up to the caller to reset them.
	 * @return a StringBuilder instance filtering was successful, null otherwise.
	 */

	String process(String chars, JsonFilterMetrics filterMetrics);

	/**
	 * Filter JSON characters to an output StringBuilder.
	 * 
	 * @param chars characters containing JSON to be filtered
	 * @param output the buffer to which filtered JSON is appended
	 * @return true if filtering was successful. If false, the output buffer is unaffected.
	 */

	default boolean process(String chars, StringBuilder output) {
		return process(chars, output, null);
	}


	/**
	 * Filter JSON characters to an output StringBuilder.
	 * 
	 * @param chars characters containing JSON to be filtered
	 * @param output the buffer to which filtered JSON is appended
	 * @param filterMetrics filter metrics. These are also updated if filtering is not successful; it is then up to the caller to reset them.
	 * @return true if filtering was successful. If false, the output buffer is unaffected.
	 */

	boolean process(String chars, StringBuilder output, JsonFilterMetrics filterMetrics);
	
	/**
	 * Filter JSON characters to an output StringBuilder.
	 * 
	 * @param chars characters containing JSON to be filtered
	 * @param offset the offset within the chars where the JSON starts
	 * @param length the length of the JSON within the chars
	 * @param output the buffer to which filtered JSON is appended
	 * @return true if filtering was successful. If false, the output buffer is unaffected.
	 */

	default boolean process(char[] chars, int offset, int length, StringBuilder output) {
		return process(chars, offset, length, output, null);
	}

	/**
	 * Filter JSON characters to an output StringBuilder.
	 * 
	 * @param chars characters containing JSON to be filtered
	 * @param offset the offset within the chars where the JSON starts
	 * @param length the length of the JSON within the chars
	 * @param output the buffer to which filtered JSON is appended
	 * @param filterMetrics filter metrics. These are also updated if filtering is not successful; it is then up to the caller to reset them.
	 * @return true if filtering was successful. If false, the output buffer is unaffected.
	 */

	boolean process(char[] chars, int offset, int length, StringBuilder output, JsonFilterMetrics filterMetrics);

	/**
	 * Filter JSON characters.
	 * 
	 * @param chars characters containing JSON to be filtered
	 * @return a byte array instance if filtering was successful, null otherwise.
	 */

	default byte[] process(byte[] chars) {
		return process(chars, null);
	}


	/**
	 * Filter JSON characters.
	 * 
	 * @param chars characters containing JSON to be filtered
	 * @param filterMetrics filter metrics. These are also updated if filtering is not successful; it is then up to the caller to reset them.
	 * @return a byte array instance if filtering was successful, null otherwise.
	 */

	byte[] process(byte[] chars, JsonFilterMetrics filterMetrics);

	/**
	 * Filter JSON characters to an output StringBuilder.
	 * 
	 * @param chars characters containing JSON to be filtered
	 * @param offset the offset within the chars where the JSON starts
	 * @param length the length of the JSON within the chars
	 * @return a byte array instance if filtering was successful, null otherwise.
	 */

	default byte[] process(byte[] chars, int offset, int length) {
		return process(chars, offset, length, (JsonFilterMetrics)null);
	}
	
	/**
	 * Filter JSON characters to an output StringBuilder.
	 * 
	 * @param chars characters containing JSON to be filtered
	 * @param offset the offset within the chars where the JSON starts
	 * @param length the length of the JSON within the chars
	 * @param filterMetrics filter metrics. These are also updated if filtering is not successful; it is then up to the caller to reset them.
	 * @return a byte array instance if filtering was successful, null otherwise.
	 */

	byte[] process(byte[] chars, int offset, int length, JsonFilterMetrics filterMetrics);

	/**
	 * Filter JSON characters to a {@linkplain ResizableByteArrayOutputStream}
	 * 
	 * @param chars bytes containing JSON to be filtered
	 * @param offset the offset within the chars where the JSON starts
	 * @param length the length of the JSON within the chars
	 * @param output output
	 * @return true if filtering was successful, false otherwise.
	 */
	
	default boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output) {
		return process(chars, offset, length, output, null);
	}

	/**
	 * Filter JSON characters to a {@linkplain ResizableByteArrayOutputStream}
	 * 
	 * @param chars bytes containing JSON to be filtered
	 * @param offset the offset within the chars where the JSON starts
	 * @param length the length of the JSON within the chars
	 * @param filterMetrics filter metrics. These are also updated if filtering is not successful; it is then up to the caller to reset them.
	 * @return true if filtering was successful, false otherwise.
	 */
	
	boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output, JsonFilterMetrics filterMetrics);

	/**
	 * Check if validation
	 * 
	 * @return true if the processing returns true only if the input is valid json
	 */
	
	default boolean isValidating() {
		return false;
	}

	/**
	 * 
	 * Check if compacting, as in not containing any linebreaks.
	 * 
	 * @return true if the processing returns a compacted value
	 */

	default boolean isRemovingLinebreaksInStrings() {
		return false;
	}

	/**
	 * 
	 * Check if removing whitespaces.
	 * 
	 * @return true if the processing returns a compacted value
	 */

	default boolean isRemovingWhitespace() {
		return false;
	}

}
