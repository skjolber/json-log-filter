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
 *
 * <p>The {@code String} methods do not always call the character methods, so a subclass
 * which overrides the character methods must override the {@code String} methods too.
 */
public class CompositeMaxSizeJsonFilter extends AbstractJsonFilter {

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
		return process(jsonString, (JsonFilterMetrics)null);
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
			// max size is at most half the length of the document
			StringBuilder output = new StringBuilder(maxSize);
			return processStart(jsonString, output, metrics) ? output.toString() : null;
		}
		return super.process(jsonString, metrics);
	}

	@Override
	public boolean process(String jsonString, StringBuilder output) {
		return process(jsonString, output, null);
	}

	@Override
	public boolean process(String jsonString, StringBuilder output, JsonFilterMetrics metrics) {
		if(isStartSufficient(jsonString)) {
			return processStart(jsonString, output, metrics);
		}
		return super.process(jsonString, output, metrics);
	}

	/**
	 * Whether to copy only the start of the document: when it is scanned from the start, and is an object or array.
	 * Other documents are not cut in the same way: there is no smaller valid document for a single value, and leading
	 * whitespace is left to the regular scan.
	 */

	private boolean isStartSufficient(String jsonString) {
		return isScanFromStart(jsonString.length()) && isObjectOrArray(jsonString.charAt(0));
	}

	/** Whether the scan from the start reads the least, i.e. the document is at least twice the max size. */
	private boolean isScanFromStart(int length) {
		return maxSize <= length - maxSize;
	}

	private static boolean isObjectOrArray(int c) {
		return c == '{' || c == '[';
	}

	private boolean processStart(String jsonString, StringBuilder output, JsonFilterMetrics metrics) {
		return forwardFilter.process(getStart(jsonString), 0, jsonString.length(), output, metrics);
	}

	/**
	 * Copy the start of the document, for the scan from the start. The scan stops at max size, but can read beyond it to find
	 * <ul>
	 *   <li>the end of a string: a quote is added if the document has one, otherwise the scan fails, as the string is not terminated.</li>
	 *   <li>whether a value is complete, from the next character which is not whitespace: this character is added.</li>
	 * </ul>
	 * Neither is written, as they are beyond max size.
	 */

	private char[] getStart(String jsonString) {
		int quote = maxSize - 1;
		do {
			quote = jsonString.indexOf('"', quote + 1);
		} while(quote != -1 && isEscaped(jsonString, quote));

		int next = maxSize;
		while(next < jsonString.length() - 1 && jsonString.charAt(next) <= 0x20) {
			next++;
		}
		char c = jsonString.charAt(next);

		char[] chars = new char[quote != -1 ? maxSize + 2 : maxSize + 1];
		jsonString.getChars(0, maxSize, chars, 0);
		// must neither end a string, escape the quote nor be whitespace
		chars[maxSize] = c == '"' || c == '\\' || c <= 0x20 ? ':' : c;
		if(quote != -1) {
			chars[maxSize + 1] = '"';
		}
		return chars;
	}

	private static boolean isEscaped(String jsonString, int quote) {
		int offset = quote - 1;
		while(offset >= 0 && jsonString.charAt(offset) == '\\') {
			offset--;
		}
		return (quote - offset) % 2 == 0;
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
		if (!mustConstrainMaxSize(length) || isScanFromStart(length) || !isObjectOrArray(chars[offset])) {
			return forwardFilter.process(chars, offset, length, buffer, metrics);
		} else {
			return backwardFilter.process(chars, offset, length, buffer, metrics);
		}
	}

	public boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output) {
		return process(chars, offset, length, output, null);
	}

	public boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output, JsonFilterMetrics metrics) {
		if (!mustConstrainMaxSize(length) || isScanFromStart(length) || !isObjectOrArray(chars[offset])) {
			return forwardFilter.process(chars, offset, length, output, metrics);
		} else {
			return backwardFilter.process(chars, offset, length, output, metrics);
		}
	}
}
