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
package com.github.skjolber.jsonfilter.core;

import java.util.Arrays;

import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.AbstractJsonFilter;

/**
 * Max-size filter that automatically selects between scanning from the start
 * ({@link MaxSizeJsonFilter}) and scanning from the end
 * ({@link MaxSizeFromEndJsonFilter}) to minimise the number of characters
 * that must be processed.
 *
 * <ul>
 *   <li>Forward scan ({@link MaxSizeJsonFilter}) processes approximately
 *       {@code maxSize} characters.</li>
 *   <li>Backward scan ({@link MaxSizeFromEndJsonFilter}) processes
 *       approximately {@code length - maxSize} characters.</li>
 * </ul>
 *
 * <p>The cheaper scan is chosen: forward when {@code maxSize <= length - maxSize}
 * (i.e. the document is at least twice the limit), backward otherwise.
 * Both scans produce identical output for the same input.
 */
public class CompositeMaxSizeJsonFilter extends AbstractJsonFilter {

	/** How far beyond the max size to copy, for a string or whitespace which continues there. */
	private static final int READ_AHEAD = 4096;

	private final MaxSizeJsonFilter forwardFilter;
	private final MaxSizeFromEndJsonFilter backwardFilter;

	public CompositeMaxSizeJsonFilter(String pruneMessage, String anonymizeMessage, String truncateMessage, int maxSize) {
		super(-1, maxSize, pruneMessage, anonymizeMessage, truncateMessage);
		this.forwardFilter = new MaxSizeJsonFilter(pruneMessage, anonymizeMessage, truncateMessage, maxSize);
		this.backwardFilter = new MaxSizeFromEndJsonFilter(pruneMessage, anonymizeMessage, truncateMessage, maxSize);
	}

	public CompositeMaxSizeJsonFilter(int maxSize) {
		this(FILTER_PRUNE_MESSAGE_JSON, FILTER_ANONYMIZE_JSON, FILTER_TRUNCATE_MESSAGE, maxSize);
	}

	@Override
	public String process(String jsonString) {
		if(!mustConstrainMaxSize(jsonString.length())) {
			// the document fits, so the output is the input
			return jsonString;
		}
		if(isStartSufficient(jsonString)) {
			StringBuilder output = new StringBuilder(maxSize);
			if(scanStart(jsonString, output)) {
				return output.toString();
			}
		}
		return super.process(jsonString);
	}

	@Override
	public String process(String jsonString, JsonFilterMetrics metrics) {
		if(!mustConstrainMaxSize(jsonString.length())) {
			// the document fits, so the output is the input
			if(metrics != null) {
				metrics.onInput(jsonString.length());
				metrics.onOutput(jsonString.length());
			}
			return jsonString;
		}
		if(isStartSufficient(jsonString)) {
			StringBuilder output = new StringBuilder(maxSize);
			if(scanStart(jsonString, output)) {
				return onStart(jsonString, output, 0, metrics) ? output.toString() : null;
			}
		}
		return super.process(jsonString, metrics);
	}

	@Override
	public boolean process(String jsonString, StringBuilder output) {
		if(isStartSufficient(jsonString) && scanStart(jsonString, output)) {
			return true;
		}
		return super.process(jsonString, output);
	}

	@Override
	public boolean process(String jsonString, StringBuilder output, JsonFilterMetrics metrics) {
		int outputLength = output.length();
		if(isStartSufficient(jsonString) && scanStart(jsonString, output)) {
			return onStart(jsonString, output, outputLength, metrics);
		}
		return super.process(jsonString, output, metrics);
	}

	/**
	 * Whether to try with only the start of the document: the forward scan stops around the max size, so for a large
	 * document, there is no need to copy all the characters out of the string.
	 *
	 * @param jsonString document
	 * @return true if the forward scan is used, and the start is less than the whole document
	 */

	private boolean isStartSufficient(String jsonString) {
		if(getClass() != CompositeMaxSizeJsonFilter.class) {
			// subclasses can override the methods for characters, and expect the whole document
			return false;
		}
		int length = jsonString.length();
		if(!mustConstrainMaxSize(length) || maxSize > length - maxSize || length - maxSize <= READ_AHEAD) {
			return false;
		}
		// other documents can be written in full, or have leading whitespace
		char c = jsonString.charAt(0);
		return c == '{' || c == '[';
	}

	/**
	 * Filter using only the start of the document. The scan gets the length of the whole document, so if it needs more
	 * than the start, it reads beyond the array and fails, without leaving any output.
	 *
	 * @param jsonString document
	 * @param output output
	 * @return true if the start was sufficient, false if the whole document must be used
	 */

	private boolean scanStart(String jsonString, StringBuilder output) {
		char[] chars = new char[maxSize + READ_AHEAD];
		jsonString.getChars(0, chars.length, chars, 0);

		int outputLength = output.length();
		try {
			MaxSizeJsonFilter.processMaxSize(chars, 0, jsonString.length(), maxSize, output);
			return true;
		} catch(Exception e) {
			output.setLength(outputLength);
			return false;
		}
	}

	/**
	 * Report metrics, once the scan has succeeded. If this fails, so does the filter, as for the other methods: the
	 * document must not be filtered again, as that would report it twice.
	 *
	 * @param jsonString document
	 * @param output output
	 * @param outputLength length of the output before the document was filtered
	 * @param metrics metrics, or null
	 * @return true if successful
	 */

	private boolean onStart(String jsonString, StringBuilder output, int outputLength, JsonFilterMetrics metrics) {
		if(metrics == null) {
			return true;
		}
		try {
			int length = jsonString.length();
			int written = output.length() - outputLength;

			metrics.onInput(length);
			if(written < length) {
				metrics.onMaxSize(length - written);
			}
			metrics.onOutput(written);
			return true;
		} catch(Exception e) {
			output.setLength(outputLength);
			return false;
		}
	}

	@Override
	public byte[] process(byte[] chars, int offset, int length) {
		return process(chars, offset, length, (JsonFilterMetrics)null);
	}

	@Override
	public byte[] process(byte[] chars, int offset, int length, JsonFilterMetrics metrics) {
		if(!mustConstrainMaxSize(length) && offset + length <= chars.length) {
			// the document fits, so the output is a copy of the input, without the output stream's copy
			if(metrics != null) {
				metrics.onInput(length);
				metrics.onOutput(length);
			}
			return Arrays.copyOfRange(chars, offset, offset + length);
		}
		return super.process(chars, offset, length, metrics);
	}

	public boolean process(final char[] chars, int offset, int length, final StringBuilder buffer) {
		return process(chars, offset, length, buffer, null);
	}

	public boolean process(final char[] chars, int offset, int length, final StringBuilder buffer, JsonFilterMetrics metrics) {
		if (!mustConstrainMaxSize(length) || maxSize <= length - maxSize || (chars[offset] != '{' && chars[offset] != '[')) {
			return forwardFilter.process(chars, offset, length, buffer, metrics);
		} else {
			return backwardFilter.process(chars, offset, length, buffer, metrics);
		}
	}

	public boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output) {
		return process(chars, offset, length, output, null);
	}

	public boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output, JsonFilterMetrics metrics) {
		if (!mustConstrainMaxSize(length) || maxSize <= length - maxSize || (chars[offset] != '{' && chars[offset] != '[')) {
			return forwardFilter.process(chars, offset, length, output, metrics);
		} else {
			return backwardFilter.process(chars, offset, length, output, metrics);
		}
	}
}
