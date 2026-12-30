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
import java.io.OutputStream;

import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.AbstractJsonFilter;
import com.github.skjolber.jsonfilter.core.util.ByteArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayRangesFilter;

public class MaxSizeJsonFilter extends AbstractJsonFilter {

	public MaxSizeJsonFilter(String pruneMessage, String anonymizeMessage, String truncateMessage, int maxSize) {
		super(-1, maxSize, pruneMessage, anonymizeMessage, truncateMessage);
	}

	public MaxSizeJsonFilter(int maxSize) {
		this(FILTER_PRUNE_MESSAGE_JSON, FILTER_ANONYMIZE_JSON, FILTER_TRUNCATE_MESSAGE, maxSize);
	}

	@Override
	public String process(String jsonString) {
		return process(jsonString, (JsonFilterMetrics)null);
	}

	@Override
	public String process(String jsonString, JsonFilterMetrics metrics) {
		if(!mustConstrainMaxSize(jsonString.length()) || isNonStructural(jsonString)) {
			// the document fits, or there is no smaller valid document, so the output is the input
			addMetrics(metrics, jsonString.length(), jsonString.length());
			return jsonString;
		}
		if(jsonString.length() <= maxSize) {
			// a subclass constrains a document which fits
			return super.process(jsonString, metrics);
		}

		try {
			StringBuilder brackets = new StringBuilder();
			int end = scan(jsonString, maxSize, brackets);
			String result = jsonString.substring(0, end).concat(brackets.toString());

			addMetrics(metrics, jsonString.length(), result.length());
			return result;
		} catch(Exception e) {
			return null;
		}
	}

	@Override
	public boolean process(String jsonString, StringBuilder output) {
		return process(jsonString, output, null);
	}

	@Override
	public boolean process(String jsonString, StringBuilder output, JsonFilterMetrics metrics) {
		if(!mustConstrainMaxSize(jsonString.length()) || isNonStructural(jsonString)) {
			// the document fits, or there is no smaller valid document, so the output is the input
			output.append(jsonString);
			addMetrics(metrics, jsonString.length(), jsonString.length());
			return true;
		}
		if(jsonString.length() <= maxSize) {
			// a subclass constrains a document which fits
			return super.process(jsonString, output, metrics);
		}

		int bufferLength = output.length();

		try {
			StringBuilder brackets = new StringBuilder();
			int end = scan(jsonString, maxSize, brackets);
			output.append(jsonString, 0, end).append(brackets);

			addMetrics(metrics, jsonString.length(), output.length() - bufferLength);
			return true;
		} catch(Exception e) {
			// do not leave partial output in the buffer
			output.setLength(bufferLength);
			return false;
		}
	}

	static void addMetrics(JsonFilterMetrics metrics, int read, int written) {
		if(metrics != null) {
			metrics.onInput(read);
			if(written < read) {
				metrics.onMaxSize(read - written);
			}
			metrics.onOutput(written);
		}
	}

	/**
	 * Forward scan directly on the {@code String}, so that it is not copied to an array first. This is the same scan as in
	 * {@link #processMaxSize(char[], int, int, int, StringBuilder)}.
	 *
	 * @param brackets gets the closing brackets to write after the content to keep
	 * @return end of the content to keep
	 */

	private static int scan(String jsonString, int maxSize, StringBuilder brackets) {
		int offset = 0;
		int limit = maxSize; // less one for each open bracket

		int bracketLevel = 0;
		boolean[] squareBrackets = new boolean[32];

		int mark = 0;

		loop:
		while(offset < limit) {
			char c = jsonString.charAt(offset);
			switch(c) {
				case '{':
				case '[':
					limit--;
					if(offset >= limit) {
						break loop;
					}
					if(bracketLevel >= squareBrackets.length) {
						squareBrackets = Arrays.copyOf(squareBrackets, squareBrackets.length * 2);
					}
					squareBrackets[bracketLevel] = c == '[';
					bracketLevel++;

					mark = offset + 1;
					break;
				case '}':
				case ']':
					bracketLevel--;
					limit++;

					mark = offset + 1;
					break;
				case ',':
					mark = offset;
					break;
				case '"':
					offset = findNextQuote(jsonString, offset, limit);
					break;
				default:
			}
			offset++;
		}

		if(bracketLevel > 0) {
			closeStructure(bracketLevel, squareBrackets, brackets);
			return findEnd(jsonString, offset, limit, mark);
		}
		if(offset > maxSize) {
			// more content after the end of the root object or array, and beyond max size
			throw new IllegalArgumentException("Expected end of document");
		}
		return offset;
	}

	/** Find the end of a string, or the limit if it does not end before it. */
	private static int findNextQuote(String jsonString, int offset, int limit) {
		do {
			offset++;
		} while(offset < limit && (jsonString.charAt(offset) != '"' || isEscaped(jsonString, offset)));
		return offset;
	}

	/** Find the end of the content to keep: after the last value if it is complete and fits, otherwise the mark. */
	private static int findEnd(String jsonString, int offset, int limit, int mark) {
		if(offset > limit) {
			// the last string does not fit
			return mark;
		}
		int end = offset;
		while(end > mark && jsonString.charAt(end - 1) <= 0x20) {
			end--;
		}
		if(end == mark || (end == mark + 1 && jsonString.charAt(mark) == ',')) {
			return mark;
		}

		// a value is followed by a comma or closing bracket, as opposed to a field name
		while(offset < jsonString.length() && jsonString.charAt(offset) <= 0x20) {
			offset++;
		}
		if(offset < jsonString.length()) {
			char c = jsonString.charAt(offset);
			if(c == ',' || c == ']' || c == '}') {
				return end;
			}
		}
		return mark;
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
		if(!mustConstrainMaxSize(length) || isNonStructural(chars, offset, length)) {
			if(chars.length < offset + length) {
				return false;
			}
			buffer.append(chars, offset, length);
			
			if(metrics != null) {
				metrics.onInput(length);
				metrics.onOutput(length);
			}
			
			return true;
		}

		int bufferLength = buffer.length();
		
		try {
			processMaxSize(chars, offset, length, offset + maxSize, buffer);
			
			if(metrics != null) {
				metrics.onInput(length);
				int written = buffer.length() - bufferLength;
				int totalSize = length;
				if(written < totalSize) {
					metrics.onMaxSize(totalSize - written);
				}					
				metrics.onOutput(buffer.length() - bufferLength);
			}
			return true;
		} catch(Exception e) {
			// do not leave partial output in the buffer
			buffer.setLength(bufferLength);
			return false;
		}			
	}

	protected static void processMaxSize(final char[] chars, int offset, int length, int maxSizeLimit, final StringBuilder buffer) {
		int flushOffset = offset;
		
		int bracketLevel = 0;
		
		boolean[] squareBrackets = new boolean[32];

		int mark = offset;

			loop:
			while(offset < maxSizeLimit) {
				switch(chars[offset]) {
					case '{' :
					case '[' :
						// check corner case
						maxSizeLimit--;
						if(offset >= maxSizeLimit) {
							break loop;
						}

						squareBrackets[bracketLevel] = chars[offset] == '[';
						
						bracketLevel++;
						if(bracketLevel >= squareBrackets.length) {
							boolean[] next = new boolean[squareBrackets.length + 32];
							System.arraycopy(squareBrackets, 0, next, 0, squareBrackets.length);
							squareBrackets = next;
						}
						
						offset++;
						mark = offset;

						continue;
					case '}' :
					case ']' :
						bracketLevel--;
						maxSizeLimit++;
						
						offset++;
						mark = offset;

						continue;
					case ',' :
						mark = offset;
						break;
					case '"' :
						offset = CharArrayRangesFilter.scanBeyondQuotedValue(chars, offset);
						continue;
						
					default:
				}
				offset++;
			}
			
			if(bracketLevel > 0) {
				int markLimit = markToLimit(chars, offset, flushOffset + length, maxSizeLimit, mark);
				if(markLimit != -1) {
					buffer.append(chars, flushOffset, markLimit - flushOffset);
				} else {
					buffer.append(chars, flushOffset, mark - flushOffset);
				}
				
				closeStructure(bracketLevel, squareBrackets, buffer);
			} else {
				if(offset > maxSizeLimit + bracketLevel) {
					// more content after the end of the root object or array, and beyond the original limit
					throw new IllegalArgumentException("Expected end of document");
				}
				buffer.append(chars, flushOffset, offset - flushOffset);				
			}
	}

	/**
	 * Whether there is content after the given offset, i.e. anything other than whitespace and closing brackets.
	 * Used to tell whether a max-size cut dropped anything.
	 *
	 * @param chars input
	 * @param offset start offset
	 * @param limit end offset
	 * @return true if content follows
	 */

	public static boolean hasContent(final char[] chars, int offset, int limit) {
		while(offset < limit) {
			char c = chars[offset];
			if(c > 0x20 && c != '}' && c != ']') {
				return true;
			}
			offset++;
		}
		return false;
	}

	public static boolean hasContent(final byte[] chars, int offset, int limit) {
		while(offset < limit) {
			byte c = chars[offset];
			if((c > 0x20 || c < 0) && c != '}' && c != ']') {
				return true;
			}
			offset++;
		}
		return false;
	}

	public static int markToLimit(final char[] chars, int offset, int maxReadLimit, int maxSizeLimit, int mark) {
		// see whether we can include the last value,
		// which might otherwise be excluded by size exceeded due to whitespace
		// or as a corner case. 
		// note: offset is never in the middle of a field name or string value
		//
		// | Overview:                                                 
		// |-----------------------------------------------------------|
		// | [\n  {\n    "key" : [\n      "a"\n    ]\n  }\n]           |
		// |                     ^           ^   ^                     | 
		// |                mark ╯           |   |                     |
		// |                    desired mark ╯   ╰  max reached        |
		// |-----------------------------------------------------------|
		
		int previousOffset = offset - 1;
		
		// include the mark itself, which may be a single character value after an opening bracket
		while(mark <= previousOffset) {
			if(chars[previousOffset] > 0x20) {
				// Opening brackets cannot be rescued: they start a structure whose
				// closing bracket is not included in the output, producing invalid JSON.
				// A comma is a mark, and cannot end the output.
				if(chars[previousOffset] == '{' || chars[previousOffset] == '[' || chars[previousOffset] == ',') {
					break;
				}
				if(previousOffset < maxSizeLimit) {
					// check if there is a proper terminator
					// after the current offset
					
					int nextOffset = offset;
					
					while(nextOffset < maxReadLimit) {
						if(chars[nextOffset] > 0x20) {
							switch(chars[nextOffset]) {
							case ',':
							case ']':
							case '}': {
								// chars[nextOffset] must be a value of some sorts
								return previousOffset + 1;
							}
							default : {
								// do nothing
							}
							
							}
							break;
						}
						nextOffset++;
					}									
				}
				
				break;
			}
			previousOffset--;
		}
		return -1;
	}

	public boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output) {
		return process(chars, offset, length, output, null);
	}

	public boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output, JsonFilterMetrics metrics) {		
		if(!mustConstrainMaxSize(length) || isNonStructural(chars, offset, length)) {
			if(chars.length < offset + length) {
				return false;
			}
			output.write(chars, offset, length);
			
			if(metrics != null) {
				metrics.onInput(length);
				metrics.onOutput(length);
			}
			
			return true;
		}
		
		int bufferLength = output.size();
		
		try {
			processMaxSize(chars, offset, length, offset + maxSize, output);
			
			if(metrics != null) {
				metrics.onInput(length);
				int written = output.size() - bufferLength;
				int totalSize = length;
				if(written < totalSize) {
					metrics.onMaxSize(totalSize - written);
				}					
				metrics.onOutput(output.size() - bufferLength);
			}
			return true;
		} catch(Exception e) {
			// do not leave partial output in the buffer
			output.setSize(bufferLength);
			return false;
		}
	}

	private static void processMaxSize(byte[] chars, int offset, int length, int maxSizeLimit, ResizableByteArrayOutputStream output) throws IOException {
		int flushOffset = offset;

		int bracketLevel = 0;
		
		boolean[] squareBrackets = new boolean[32];

		int mark = offset;

		loop:
		while(offset < maxSizeLimit) {
			switch(chars[offset]) {
				case '{' :
				case '[' :
					// check corner case
					maxSizeLimit--;
					if(offset >= maxSizeLimit) {
						break loop;
					}

					squareBrackets[bracketLevel] = chars[offset] == '[';
					
					bracketLevel++;
					if(bracketLevel >= squareBrackets.length) {
						boolean[] next = new boolean[squareBrackets.length + 32];
						System.arraycopy(squareBrackets, 0, next, 0, squareBrackets.length);
						squareBrackets = next;
					}
					
					offset++;
					mark = offset;
					
					continue;
				case '}' :
				case ']' :
					bracketLevel--;
					maxSizeLimit++;
					
					offset++;
					mark = offset;
					
					continue;
				case ',' :
					mark = offset;
					break;
				case '"' :
					offset = ByteArrayRangesFilter.scanBeyondQuotedValue(chars, offset);
					continue;
				default : // do nothing
			}
			offset++;
		}

		if(bracketLevel > 0) {
			int markLimit = markToLimit(chars, offset, flushOffset + length, maxSizeLimit, mark);
			if(markLimit != -1) {
				output.write(chars, flushOffset, markLimit - flushOffset);
			} else {
				output.write(chars, flushOffset, mark - flushOffset);
			}
			
			closeStructure(bracketLevel, squareBrackets, output);
		} else {
			if(offset > maxSizeLimit + bracketLevel) {
				// more content after the end of the root object or array, and beyond the original limit
				throw new IllegalArgumentException("Expected end of document");
			}
			output.write(chars, flushOffset, offset - flushOffset);
		}
	}

	public static int markToLimit(byte[] chars, int offset, int maxReadLimit, int maxSizeLimit, int mark) {
		// see whether we can include the last value,
		// which might otherwise be excluded by size exceeded due to whitespace
		// or as a corner case. 
		// note: offset is never in the middle of a field name or string value
		//
		// | Overview:                                                 
		// |-----------------------------------------------------------|
		// | [\n  {\n    "key" : [\n      "a"\n    ]\n  }\n]           |
		// |                     ^           ^   ^                     | 
		// |                mark ╯           |   |                     |
		// |                    desired mark ╯   ╰  max reached        |
		// |-----------------------------------------------------------|
		
		int previousOffset = offset - 1;
		
		// include the mark itself, which may be a single character value after an opening bracket
		while(mark <= previousOffset) {
			if(chars[previousOffset] > 0x20 || chars[previousOffset] < 0) { // note: negative because could be UTF-8 multi characther
				// Opening brackets cannot be rescued: they start a structure whose
				// closing bracket is not included in the output, producing invalid JSON.
				// A comma is a mark, and cannot end the output.
				if(chars[previousOffset] == '{' || chars[previousOffset] == '[' || chars[previousOffset] == ',') {
					break;
				}
				if(previousOffset < maxSizeLimit) {
					// check if there is a proper terminator
					// after the current offset
					
					int nextOffset = offset;
					
					while(nextOffset < maxReadLimit) {
						if(chars[nextOffset] > 0x20 || chars[nextOffset] < 0) {
							switch(chars[nextOffset]) {
							case ',':
							case ']':
							case '}': {
								// chars[nextOffset] must be a value of some sorts
								return previousOffset + 1;
							}
							default : {
								// do nothing
							}
							
							}
							break;
						}
						nextOffset++;
					}									
				}
				
				break;
			}
			previousOffset--;
		}
		return -1;
	}

	/** Whether there is an odd number of backslashes before the quote. */
	static boolean isEscaped(String jsonString, int quote) {
		int offset = quote - 1;
		while(offset >= 0 && jsonString.charAt(offset) == '\\') {
			offset--;
		}
		return (quote - offset) % 2 == 0;
	}

	public static void closeStructure(int level, boolean[] squareBrackets, final StringBuilder buffer) {
		for(int i = level - 1; i >= 0; i--) {
			if(squareBrackets[i]) {
				buffer.append(']');
			} else {
				buffer.append('}');
			}
		}
	}
	
	public static void closeStructure(int level, boolean[] squareBrackets, OutputStream output) throws IOException {
		for(int i = level - 1; i >= 0; i--) {
			if(squareBrackets[i]) {
				output.write(']');
			} else {
				output.write('}');
			}
		}
	}
}
