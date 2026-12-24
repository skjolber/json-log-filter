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

import java.io.IOException;
import java.util.Arrays;

import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.AbstractJsonFilter;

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
 * <p>The scan returns the last complete prefix that fits and the brackets
 * needed to close it. Path filters can use the same scan before writing
 * their replacements, or on an already compacted output buffer.
 */
public class MaxSizeFromEndJsonFilter extends AbstractJsonFilter {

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

	protected static void processMaxSizeFromEnd(char[] chars, int offset, int length, int maxSizeLimit, StringBuilder buffer) {
		Cut cut = findCut(chars, offset, offset + length, maxSizeLimit, new boolean[16], null);
		buffer.append(chars, offset, cut.mark() - offset);
		MaxSizeJsonFilter.closeStructure(cut.level(), cut.squareBrackets(), buffer);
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
		Cut cut = findCut(chars, offset, offset + length, maxSizeLimit, new boolean[16], null);
		output.write(chars, offset, cut.mark() - offset);
		MaxSizeJsonFilter.closeStructure(cut.level(), cut.squareBrackets(), output);
	}

	/** A prefix ending just before mark, followed by level closing brackets in reverse stack order. */
	public record Cut(int mark, int level, boolean[] squareBrackets) {
	}

	/** Replacements are consumed from the end, so a cut cannot split a replacement or expose a pruned value. */
	public interface Replacements {
		/** Exclusive end of the last replacement, or -1 if none remain. */
		int lastReplacementEnd();

		/** Remove the last replacement and return the position to resume scanning from. */
		int discardLastReplacement();

		/** The size difference still to apply to the input. Already written replacements need no adjustment. */
		default int getRemovedLength() {
			return 0;
		}
	}

	/**
	 * Find a cut in [start, end). The limit is an absolute position adjusted for
	 * the replacements in that slice. Reuse the caller's bracket stack and
	 * discard replacements beyond the cut. Pass null for unfiltered input.
	 * <br>
	 * The byte-array and StringBuilder variants repeat this loop. One loop for all
	 * input types has to check the type for every character it reads, which is
	 * slow once the JVM has seen more than one of the types.
	 */
	public static Cut findCut(char[] chars, int start, int end, int limit, boolean[] squareBrackets, Replacements replacements) {
		if(end <= limit) {
			return new Cut(end, 0, squareBrackets);
		}
		int pos = end;
		while(pos > start && chars[pos - 1] <= 0x20) {
			pos--;
		}
		if(pos < limit) {
			// The root fits. Keep trailing whitespace up to the limit.
			return new Cut(limit, 0, squareBrackets);
		}

		int originalLimit = limit;
		if(replacements != null) {
			originalLimit -= replacements.getRemovedLength();
		}

		int level = 0;
		// Scan each untouched span with the same loop as a document without replacements.
		while(pos > start) {
			int boundary = start;
			if(replacements != null) {
				boundary = Math.max(start, replacements.lastReplacementEnd());
				if(boundary > pos) {
					throw new IllegalArgumentException("Replacement outside the input slice");
				}
			}

			boolean truncatedString = false;
			span:
			while(pos > boundary) {
				char c = chars[--pos];
				switch(c) {
					case '}':
					case ']':
						if(level == squareBrackets.length) {
							squareBrackets = Arrays.copyOf(squareBrackets, level * 2);
						}
						squareBrackets[level++] = c == ']';
						// Like a comma, a closing bracket ends the previous value.
					case ',':
						if(pos < limit - level) {
							return new Cut(pos, level, squareBrackets);
						}
						while(pos > boundary && chars[pos - 1] <= 0x20) {
							pos--;
						}
						if(pos <= limit - level) {
							if(pos == limit - level && pos > boundary) {
								// The forward scan stops before a closing bracket exactly at the limit.
								char previous = chars[pos - 1];
								if(previous == '}' || previous == ']') {
									continue;
								}
							}
							return new Cut(pos, level, squareBrackets);
						}
						break;
					case '{':
					case '[':
						if(pos + 1 <= limit - level) {
							return new Cut(pos + 1, level, squareBrackets);
						}
						level--;
						break;
					case '"':
						// A string truncation ends just before the original closing quote.
						if(pos == boundary) {
							truncatedString = true;
							break span;
						}
						pos = scanBackwardBeyondQuotedValue(chars, pos);
						break;
				}
			}
			if(pos <= start) {
				break;
			}
			pos = replacements.discardLastReplacement();
			limit = originalLimit + replacements.getRemovedLength();
			if(truncatedString) {
				pos = scanBackwardBeyondQuotedValue(chars, pos);
			}
		}
		return new Cut(start, 0, squareBrackets);
	}

	/** Byte-array variant of {@link #findCut(char[], int, int, int, boolean[], Replacements)}. */
	public static Cut findCut(byte[] bytes, int start, int end, int limit, boolean[] squareBrackets, Replacements replacements) {
		if(end <= limit) {
			return new Cut(end, 0, squareBrackets);
		}
		int pos = end;
		while(pos > start && (bytes[pos - 1] & 0xff) <= 0x20) {
			pos--;
		}
		if(pos < limit) {
			// The root fits. Keep trailing whitespace up to the limit.
			return new Cut(limit, 0, squareBrackets);
		}

		int originalLimit = limit;
		if(replacements != null) {
			originalLimit -= replacements.getRemovedLength();
		}

		int level = 0;
		// Scan each untouched span with the same loop as a document without replacements.
		while(pos > start) {
			int boundary = start;
			if(replacements != null) {
				boundary = Math.max(start, replacements.lastReplacementEnd());
				if(boundary > pos) {
					throw new IllegalArgumentException("Replacement outside the input slice");
				}
			}

			boolean truncatedString = false;
			span:
			while(pos > boundary) {
				int c = bytes[--pos] & 0xff;
				switch(c) {
					case '}':
					case ']':
						if(level == squareBrackets.length) {
							squareBrackets = Arrays.copyOf(squareBrackets, level * 2);
						}
						squareBrackets[level++] = c == ']';
						// Like a comma, a closing bracket ends the previous value.
					case ',':
						if(pos < limit - level) {
							return new Cut(pos, level, squareBrackets);
						}
						while(pos > boundary && (bytes[pos - 1] & 0xff) <= 0x20) {
							pos--;
						}
						if(pos <= limit - level) {
							if(pos == limit - level && pos > boundary) {
								// The forward scan stops before a closing bracket exactly at the limit.
								int previous = bytes[pos - 1] & 0xff;
								if(previous == '}' || previous == ']') {
									continue;
								}
							}
							return new Cut(pos, level, squareBrackets);
						}
						break;
					case '{':
					case '[':
						if(pos + 1 <= limit - level) {
							return new Cut(pos + 1, level, squareBrackets);
						}
						level--;
						break;
					case '"':
						// A string truncation ends just before the original closing quote.
						if(pos == boundary) {
							truncatedString = true;
							break span;
						}
						pos = scanBackwardBeyondQuotedValue(bytes, pos);
						break;
				}
			}
			if(pos <= start) {
				break;
			}
			pos = replacements.discardLastReplacement();
			limit = originalLimit + replacements.getRemovedLength();
			if(truncatedString) {
				pos = scanBackwardBeyondQuotedValue(bytes, pos);
			}
		}
		return new Cut(start, 0, squareBrackets);
	}

	/** Find a cut directly in a compacted buffer without copying it to a character array. */
	public static Cut findCut(StringBuilder buffer, int start, int end, int limit, boolean[] squareBrackets, Replacements replacements) {
		if(end <= limit) {
			return new Cut(end, 0, squareBrackets);
		}
		int pos = end;
		while(pos > start && buffer.charAt(pos - 1) <= 0x20) {
			pos--;
		}
		if(pos < limit) {
			// The root fits. Keep trailing whitespace up to the limit.
			return new Cut(limit, 0, squareBrackets);
		}

		int originalLimit = limit;
		if(replacements != null) {
			originalLimit -= replacements.getRemovedLength();
		}

		int level = 0;
		// Scan each untouched span with the same loop as a document without replacements.
		while(pos > start) {
			int boundary = start;
			if(replacements != null) {
				boundary = Math.max(start, replacements.lastReplacementEnd());
				if(boundary > pos) {
					throw new IllegalArgumentException("Replacement outside the input slice");
				}
			}

			boolean truncatedString = false;
			span:
			while(pos > boundary) {
				char c = buffer.charAt(--pos);
				switch(c) {
					case '}':
					case ']':
						if(level == squareBrackets.length) {
							squareBrackets = Arrays.copyOf(squareBrackets, level * 2);
						}
						squareBrackets[level++] = c == ']';
						// Like a comma, a closing bracket ends the previous value.
					case ',':
						if(pos < limit - level) {
							return new Cut(pos, level, squareBrackets);
						}
						while(pos > boundary && buffer.charAt(pos - 1) <= 0x20) {
							pos--;
						}
						if(pos <= limit - level) {
							if(pos == limit - level && pos > boundary) {
								// The forward scan stops before a closing bracket exactly at the limit.
								char previous = buffer.charAt(pos - 1);
								if(previous == '}' || previous == ']') {
									continue;
								}
							}
							return new Cut(pos, level, squareBrackets);
						}
						break;
					case '{':
					case '[':
						if(pos + 1 <= limit - level) {
							return new Cut(pos + 1, level, squareBrackets);
						}
						level--;
						break;
					case '"':
						// A string truncation ends just before the original closing quote.
						if(pos == boundary) {
							truncatedString = true;
							break span;
						}
						pos = skipQuotedValue(buffer, pos);
						break;
				}
			}
			if(pos <= start) {
				break;
			}
			pos = replacements.discardLastReplacement();
			limit = originalLimit + replacements.getRemovedLength();
			if(truncatedString) {
				pos = skipQuotedValue(buffer, pos);
			}
		}
		return new Cut(start, 0, squareBrackets);
	}

	private static int skipQuotedValue(StringBuilder buffer, int pos) {
		while(true) {
			while(buffer.charAt(--pos) != '"') {
				// Skip punctuation inside the string.
			}
			int before = pos;
			while(before > 0 && buffer.charAt(before - 1) == '\\') {
				before--;
			}
			if(((pos - before) & 1) == 0) {
				return pos;
			}
			pos = before;
		}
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
			while (slashOffset >= 0 && chars[slashOffset] == '\\') slashOffset--;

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
			while (slashOffset >= 0 && chars[slashOffset] == '\\') slashOffset--;

			if ((pos - slashOffset) % 2 == 1) {
				return pos;
			}
		}
	}
}
