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

import java.io.IOException;

import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.AbstractJsonFilter;
import com.github.skjolber.jsonfilter.core.util.ByteArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayRangesFilter;

/**
 * Max-size filter that produces the same output as {@link MaxSizeJsonFilter}
 * but finds the truncation cut point by scanning <em>backward</em> from the
 * end of the document rather than forward from the start.
 *
 * <p>This is an optimisation for documents that are only slightly larger than
 * {@code maxSize}: the backward scan covers only {@code length - maxSize}
 * characters, whereas the forward scan covers {@code maxSize} characters.
 * Both filters produce identical output for the same input and {@code maxSize}.
 *
 * <p>Algorithm: scan right-to-left tracking bracket depth.  At each
 * {@code }/]/{/[} or {@code ,} position, check whether
 * {@code proposedMark + bracketLevel <= offset + maxSize}.  The first such
 * position (rightmost valid cut) is used as the mark; the head
 * {@code chars[offset..mark)} is then emitted followed by
 * {@link MaxSizeJsonFilter#closeStructure closing brackets}.
 * A final {@link MaxSizeJsonFilter#markToLimit markToLimit} pass may extend
 * the mark to rescue a trailing value that fell just outside the main loop due
 * to whitespace.
 */
public class MaxSizeFromEndJsonFilter extends AbstractJsonFilter {

	/**
	 * Room for closing brackets. Each open level moves the cut one character towards the start of the document, and the number of
	 * levels is not known before the scan. With more levels than this, the whole document is copied.
	 */
	private static final int RESERVED_CLOSING_BRACKETS = 500;

	/**
	 * Max number of characters to search for quotes. Without a limit, a document with one long string or only numbers is
	 * searched all the way to the start, only to be copied in full anyway.
	 */
	private static final int MAX_QUOTE_SEARCH = 4096;

	public MaxSizeFromEndJsonFilter(String pruneMessage, String anonymizeMessage, String truncateMessage, int maxSize) {
		super(-1, maxSize, pruneMessage, anonymizeMessage, truncateMessage);
	}

	public MaxSizeFromEndJsonFilter(int maxSize) {
		this(FILTER_PRUNE_MESSAGE_JSON, FILTER_ANONYMIZE_JSON, FILTER_TRUNCATE_MESSAGE, maxSize);
	}

	@Override
	public String process(String jsonString) {
		if(!mustConstrainMaxSize(jsonString.length())) {
			// the document fits, so the output is the input
			return jsonString;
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
		return super.process(jsonString, metrics);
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
		if (!mustConstrainMaxSize(length) || isNonStructural(chars, offset, length)) {
			if (chars.length < offset + length) {
				return false;
			}
			buffer.append(chars, offset, length);

			if (metrics != null) {
				metrics.onInput(length);
				metrics.onOutput(length);
			}

			return true;
		}

		int bufferLength = buffer.length();

		try {
			processMaxSizeFromEnd(chars, offset, length, offset + maxSize, buffer);

			if (metrics != null) {
				metrics.onInput(length);
				int written = buffer.length() - bufferLength;
				int totalSize = length;
				if (written < totalSize) {
					metrics.onMaxSize(totalSize - written);
				}
				metrics.onOutput(buffer.length() - bufferLength);
			}
			return true;
		} catch (Exception e) {
			// do not leave partial output in the buffer
			buffer.setLength(bufferLength);
			return false;
		}
	}

	/**
	 * Process an object or array which is larger than max size, copying only the end of it. The start is written directly
	 * from the {@code String}.
	 */

	boolean processEnd(String jsonString, StringBuilder buffer, JsonFilterMetrics metrics) {
		int bufferLength = buffer.length();

		try {
			int scanLimit = getEndScanLimit(jsonString);
			if(scanLimit == 0 || !processEnd(jsonString, scanLimit, buffer)) {
				char[] chars = jsonString.toCharArray();
				processMaxSizeFromEnd(chars, 0, chars.length, maxSize, buffer);
			}

			if(metrics != null) {
				int written = buffer.length() - bufferLength;

				metrics.onInput(jsonString.length());
				if(written < jsonString.length()) {
					metrics.onMaxSize(jsonString.length() - written);
				}
				metrics.onOutput(written);
			}
			return true;
		} catch(Exception e) {
			// do not leave partial output in the buffer
			buffer.setLength(bufferLength);
			return false;
		}
	}

	/**
	 * Write the document up to the scan limit directly, and scan a copy of the rest.
	 *
	 * @return false if there is no place to cut the document after the scan limit, i.e. it has very many levels or is not valid
	 */

	private boolean processEnd(String jsonString, int scanLimit, StringBuilder buffer) {
		int bufferLength = buffer.length();

		char[] chars = new char[jsonString.length() - scanLimit];
		jsonString.getChars(scanLimit, jsonString.length(), chars, 0);

		buffer.append(jsonString, 0, scanLimit);
		try {
			processMaxSizeFromEnd(chars, 0, chars.length, maxSize - scanLimit, buffer);

			// at least a closing bracket is written after the scan limit
			if(buffer.length() > bufferLength + scanLimit) {
				return true;
			}
		} catch(ArrayIndexOutOfBoundsException e) {
			// a string starts before the scan limit
		}
		buffer.setLength(bufferLength);
		return false;
	}

	/**
	 * Find the lowest offset the scan from the end can reach. The scan moves towards the start of the document, so everything
	 * before this offset is kept without being read.<br><br>
	 *
	 * The scan stops at the first comma or opening bracket where the content before it and the closing brackets fit within
	 * max size. For example, if max size is within a value:
	 *
	 * <pre>
	 * ,"key" : "some value"
	 * ^        ^    ^ max size, less room for closing brackets
	 * |        | 1. leave the quoted value
	 * | 2. skip the field name, to the comma where the scan stops
	 * </pre>
	 *
	 * @return offset, or zero if it was not found nearby, so that the whole document must be copied
	 */

	private int getEndScanLimit(String jsonString) {
		int offset = maxSize - RESERVED_CLOSING_BRACKETS;
		int searchLimit = Math.max(0, offset - MAX_QUOTE_SEARCH);

		// leave any quoted value
		do {
			offset = findPreviousQuote(jsonString, offset, searchLimit);
			if(offset == -1) {
				return 0;
			}
		} while(!isStartOfString(jsonString, offset));

		offset = skipWhitespaceBackward(jsonString, offset - 1);
		if(jsonString.charAt(offset) == ':') {
			// skip the field name
			offset = findPreviousQuote(jsonString, offset, searchLimit);
			offset = findPreviousQuote(jsonString, offset, searchLimit);
			if(offset == -1) {
				return 0;
			}
			offset = skipWhitespaceBackward(jsonString, offset - 1);
		}

		char c = jsonString.charAt(offset);
		return c == ',' || c == '{' || c == '[' ? offset : 0;
	}

	/** Find the previous quote which is not escaped, or -1 if there is none after the limit. */
	private static int findPreviousQuote(String jsonString, int offset, int limit) {
		while(--offset > limit) {
			if(jsonString.charAt(offset) == '"' && !CompositeMaxSizeJsonFilter.isEscaped(jsonString, offset)) {
				return offset;
			}
		}
		return -1;
	}

	/**
	 * Whether a quote must be the start of a string, as the end of a string is always followed by a comma, colon or closing
	 * bracket. This is false for the start of a string which begins with one of those, as it could be either.
	 */

	private static boolean isStartOfString(String jsonString, int quote) {
		int offset = quote + 1;
		while(offset < jsonString.length() - 1 && jsonString.charAt(offset) <= 0x20) {
			offset++;
		}
		char c = jsonString.charAt(offset);
		return c != ',' && c != ':' && c != ']' && c != '}';
	}

	private static int skipWhitespaceBackward(String jsonString, int offset) {
		while(offset > 0 && jsonString.charAt(offset) <= 0x20) {
			offset--;
		}
		return offset;
	}

	/**
	 * Core backward-scan implementation (char variant).
	 *
	 * @param maxSizeLimit  {@code offset + maxSize} — the same value passed by
	 *                      {@link MaxSizeJsonFilter#processMaxSize}
	 */
	protected static void processMaxSizeFromEnd(final char[] chars, int offset, int length, int maxSizeLimit, final StringBuilder buffer) {
		int end = offset + length;
		int flushOffset = offset;
		int pos = end - 1;

		int bracketLevel = 0;
		boolean[] squareBrackets = new boolean[32];

		int mark = offset;
		int markBracketLevel = 0;

		loop:
		while (pos >= offset) {
			switch (chars[pos]) {
				case '}':
				case ']': {
					int blBefore = bracketLevel;
					squareBrackets[bracketLevel] = (chars[pos] == ']');
					bracketLevel++;
					if (bracketLevel >= squareBrackets.length) {
						boolean[] next = new boolean[squareBrackets.length + 32];
						System.arraycopy(squareBrackets, 0, next, 0, squareBrackets.length);
						squareBrackets = next;
					}
					pos--;
					// Strict < because B_forward = B_backward+1; equivalence: pos+2+blBefore < maxSizeLimit
					if (pos + 2 + blBefore < maxSizeLimit) {
						mark = pos + 2;
						markBracketLevel = blBefore;
						break loop;
					}
					continue;
				}
				case '{':
				case '[': {
					int blBefore = bracketLevel;
					bracketLevel--;
					pos--;
					// <= because B_forward = B_backward for opening brackets (symmetric match)
					if (pos + 2 + blBefore <= maxSizeLimit) {
						mark = pos + 2;
						markBracketLevel = blBefore;
						break loop;
					}
					continue;
				}
				case ',':
					// Strict < mirrors the forward filter: the forward loop exits at offset==maxSizeLimit
					// before the comma, so a comma at exactly the budget boundary is excluded.
					if (pos + bracketLevel < maxSizeLimit) {
						mark = pos;
						markBracketLevel = bracketLevel;
						break loop;
					}
					break;
				case '"':
					pos = scanBackwardBeyondQuotedValue(chars, pos);
					break;
				default:
			}
			pos--;
		}

		if (markBracketLevel > 0) {
			// exitPos mirrors the forward scan's maxSizeLimit-adjusted exit position
			int exitPos = maxSizeLimit - markBracketLevel;
			int markLimit = MaxSizeJsonFilter.markToLimit(chars, forwardExitOffset(chars, mark, exitPos, end), end, exitPos, mark);
			if (markLimit != -1) {
				buffer.append(chars, flushOffset, markLimit - flushOffset);
			} else {
				buffer.append(chars, flushOffset, mark - flushOffset);
			}
			MaxSizeJsonFilter.closeStructure(markBracketLevel, squareBrackets, buffer);
		} else if (mark > flushOffset) {
			// root structure closed within budget, only trailing whitespace exceeds it:
			// the forward scan keeps whitespace up to the limit
			buffer.append(chars, flushOffset, Math.min(maxSizeLimit, end) - flushOffset);
		}
		// else: structured data with budget too tight for any content → output empty (matches forward filter)
	}

	public boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output) {
		return process(chars, offset, length, output, null);
	}

	public boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output, JsonFilterMetrics metrics) {
		if (!mustConstrainMaxSize(length) || isNonStructural(chars, offset, length)) {
			if (chars.length < offset + length) {
				return false;
			}
			output.write(chars, offset, length);

			if (metrics != null) {
				metrics.onInput(length);
				metrics.onOutput(length);
			}

			return true;
		}

		int bufferLength = output.size();

		try {
			processMaxSizeFromEnd(chars, offset, length, offset + maxSize, output);

			if (metrics != null) {
				metrics.onInput(length);
				int written = output.size() - bufferLength;
				int totalSize = length;
				if (written < totalSize) {
					metrics.onMaxSize(totalSize - written);
				}
				metrics.onOutput(output.size() - bufferLength);
			}
			return true;
		} catch (Exception e) {
			// do not leave partial output in the buffer
			output.setSize(bufferLength);
			return false;
		}
	}

	private static void processMaxSizeFromEnd(byte[] chars, int offset, int length, int maxSizeLimit, ResizableByteArrayOutputStream output) throws IOException {
		int end = offset + length;
		int flushOffset = offset;
		int pos = end - 1;

		int bracketLevel = 0;
		boolean[] squareBrackets = new boolean[32];

		int mark = offset;
		int markBracketLevel = 0;

		loop:
		while (pos >= offset) {
			switch (chars[pos]) {
				case '}':
				case ']': {
					int blBefore = bracketLevel;
					squareBrackets[bracketLevel] = (chars[pos] == ']');
					bracketLevel++;
					if (bracketLevel >= squareBrackets.length) {
						boolean[] next = new boolean[squareBrackets.length + 32];
						System.arraycopy(squareBrackets, 0, next, 0, squareBrackets.length);
						squareBrackets = next;
					}
					pos--;
					if (pos + 2 + blBefore < maxSizeLimit) {
						mark = pos + 2;
						markBracketLevel = blBefore;
						break loop;
					}
					continue;
				}
				case '{':
				case '[': {
					int blBefore = bracketLevel;
					bracketLevel--;
					pos--;
					if (pos + 2 + blBefore <= maxSizeLimit) {
						mark = pos + 2;
						markBracketLevel = blBefore;
						break loop;
					}
					continue;
				}
				case ',':
					// Strict < mirrors the forward filter
					if (pos + bracketLevel < maxSizeLimit) {
						mark = pos;
						markBracketLevel = bracketLevel;
						break loop;
					}
					break;
				case '"':
					pos = scanBackwardBeyondQuotedValue(chars, pos);
					break;
				default:
			}
			pos--;
		}

		if (markBracketLevel > 0) {
			int exitPos = maxSizeLimit - markBracketLevel;
			int markLimit = MaxSizeJsonFilter.markToLimit(chars, forwardExitOffset(chars, mark, exitPos, end), end, exitPos, mark);
			if (markLimit != -1) {
				output.write(chars, flushOffset, markLimit - flushOffset);
			} else {
				output.write(chars, flushOffset, mark - flushOffset);
			}
			MaxSizeJsonFilter.closeStructure(markBracketLevel, squareBrackets, output);
		} else if (mark > flushOffset) {
			// root structure closed within budget, only trailing whitespace exceeds it
			output.write(chars, flushOffset, Math.min(maxSizeLimit, end) - flushOffset);
		}
		// else: structured data with budget too tight for any content → output empty (matches forward filter)
	}

	/**
	 * Returns the offset at which the forward scan stops, so that {@link MaxSizeJsonFilter#markToLimit}
	 * gets the same input as in the forward scan. The mark is the last cut point, so between it and
	 * the exit position there is at most a field name, a colon and (part of) a value. If the exit position
	 * is within a string, the forward scan stops after that string.
	 */
	private static int forwardExitOffset(final char[] chars, int offset, int exitPos, int end) {
		while (offset < exitPos && offset < end) {
			if (chars[offset] == '"') {
				offset = CharArrayRangesFilter.scanBeyondQuotedValue(chars, offset);
			} else {
				offset++;
			}
		}
		return offset;
	}

	private static int forwardExitOffset(final byte[] chars, int offset, int exitPos, int end) {
		while (offset < exitPos && offset < end) {
			if (chars[offset] == '"') {
				offset = ByteArrayRangesFilter.scanBeyondQuotedValue(chars, offset);
			} else {
				offset++;
			}
		}
		return offset;
	}

	/**
	 * Scans backward from the closing {@code '"'} at {@code pos} and returns the
	 * position of the matching opening {@code '"'}.  Escape sequences
	 * ({@code \"}) are handled by counting consecutive backslashes.
	 */
	public static int scanBackwardBeyondQuotedValue(final char[] chars, int pos) {
		while (true) {
			// unrolled: one loop test and safepoint poll per four characters, which also
			// makes the speed much less dependent on where the JIT places the loop
			while (true) {
				if (chars[pos - 1] == '"') {
					pos -= 1;
					break;
				}
				if (chars[pos - 2] == '"') {
					pos -= 2;
					break;
				}
				if (chars[pos - 3] == '"') {
					pos -= 3;
					break;
				}
				if (chars[pos - 4] == '"') {
					pos -= 4;
					break;
				}
				pos -= 4;
			}

			int slashOffset = pos - 1;
			while (slashOffset >= 0 && chars[slashOffset] == '\\') {
				slashOffset--;
			}

			// odd distance means zero or even backslashes → unescaped opening quote
			if ((pos - slashOffset) % 2 == 1) {
				return pos;
			}
		}
	}

	/**
	 * Byte-array variant of {@link #scanBackwardBeyondQuotedValue(char[], int)}.
	 */
	public static int scanBackwardBeyondQuotedValue(final byte[] chars, int pos) {
		while (true) {
			// unrolled: one loop test and safepoint poll per four characters, which also
			// makes the speed much less dependent on where the JIT places the loop
			while (true) {
				if (chars[pos - 1] == '"') {
					pos -= 1;
					break;
				}
				if (chars[pos - 2] == '"') {
					pos -= 2;
					break;
				}
				if (chars[pos - 3] == '"') {
					pos -= 3;
					break;
				}
				if (chars[pos - 4] == '"') {
					pos -= 4;
					break;
				}
				pos -= 4;
			}

			int slashOffset = pos - 1;
			while (slashOffset >= 0 && chars[slashOffset] == '\\') {
				slashOffset--;
			}

			if ((pos - slashOffset) % 2 == 1) {
				return pos;
			}
		}
	}
}
