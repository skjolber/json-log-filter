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

	/** Many searches for the next quote are slower than copying the document and scanning the string, for example for embedded JSON. */
	private static final int MAX_ESCAPED_QUOTES = 64;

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
		if(!mustConstrainMaxSize(jsonString.length())) {
			// the document fits, so the output is the input
			if(metrics != null) {
				metrics.onInput(jsonString.length());
				metrics.onOutput(jsonString.length());
			}
			return jsonString;
		}
		StringBuilder output = new StringBuilder(Math.min(maxSize, jsonString.length()));
		return process(jsonString, output, metrics) ? output.toString() : null;
	}

	@Override
	public boolean process(String jsonString, StringBuilder output) {
		return process(jsonString, output, null);
	}

	@Override
	public boolean process(String jsonString, StringBuilder output, JsonFilterMetrics metrics) {
		if(jsonString.length() <= maxSize || (jsonString.charAt(0) != '{' && jsonString.charAt(0) != '[')) {
			// written in full, or starts with whitespace
			return super.process(jsonString, output, metrics);
		}

		return process(getStart(jsonString), 0, jsonString.length(), output, metrics);
	}

	/**
	 * Copy the start of the document, which is the only part which is scanned. The scan stops at max size, but can read beyond it to find
	 * <ul>
	 *   <li>the end of a string: a quote is added if the document has one, otherwise the scan fails, as the string is not terminated.</li>
	 *   <li>whether a value is complete, from the next character which is not whitespace: this character is added.</li>
	 * </ul>
	 * Neither is written, as they are beyond max size. The whole document is copied if there are many escaped quotes.
	 */

	private char[] getStart(String jsonString) {
		int quote = maxSize - 1;
		int count = 0;
		do {
			if(count == MAX_ESCAPED_QUOTES) {
				return jsonString.toCharArray();
			}
			count++;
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
