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

		return processConstrained(chars, offset, length, buffer, metrics, null);
	}

	// Only used for the forward scan of an object or array at least twice the size limit.
	boolean processPrefix(String source, StringBuilder buffer, JsonFilterMetrics metrics) {
		char[] prefix = new char[maxSize + 2];
		source.getChars(0, maxSize, prefix, 0);
		// Stop the unbounded quote scanner even if a trailing backslash escapes the first quote.
		// These sentinels are private to the scan and never included in the output.
		prefix[maxSize] = prefix[maxSize + 1] = '"';
		return processConstrained(prefix, 0, source.length(), buffer, metrics, source);
	}

	private boolean processConstrained(char[] chars, int offset, int length, StringBuilder buffer, JsonFilterMetrics metrics, String source) {
		int bufferLength = buffer.length();
		try {
			if(!processMaxSize(chars, offset, length, offset + maxSize, buffer, source)) {
				return false;
			}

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
		processMaxSize(chars, offset, length, maxSizeLimit, buffer, null);
	}

	private static boolean processMaxSize(char[] chars, int offset, int length, int maxSizeLimit, StringBuilder buffer, String source) {
		int prefixLength = maxSizeLimit;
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
			
		int end = offset;
		if(source != null && offset > prefixLength) {
			// A sentinel ended the scan. The value cannot fit, but an unterminated
			// string must still fail. The second sentinel means that the first
			// character after the prefix is escaped, so skip that character too.
			if(bracketLevel <= 0 || !hasClosingQuote(source, offset - 1)) {
				return false;
			}
			end = mark;
		} else if(bracketLevel > 0) {
			int markLimit = markToLimit(chars, offset, flushOffset + length, maxSizeLimit, mark, source);
			end = markLimit == -1 ? mark : markLimit;
		}
		buffer.append(chars, flushOffset, end - flushOffset);
		closeStructure(bracketLevel, squareBrackets, buffer);
		return true;
	}

	private static boolean hasClosingQuote(String source, int start) {
		int quote;
		while((quote = source.indexOf('"', start)) != -1) {
			int backslashes = 0;
			for(int i = quote - 1; i >= start && source.charAt(i) == '\\'; i--) {
				backslashes++;
			}
			if(backslashes % 2 == 0) {
				return true;
			}
			start = quote + 1;
		}
		return false;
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
		return markToLimit(chars, offset, maxReadLimit, maxSizeLimit, mark, null);
	}

	private static int markToLimit(char[] chars, int offset, int maxReadLimit, int maxSizeLimit, int mark, String source) {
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
					// Check the terminator in the original input if whitespace extends past the prefix.
					for(int next = offset; next < maxReadLimit; next++) {
						char c = source == null ? chars[next] : source.charAt(next);
						if(c > 0x20) {
							return c == ',' || c == ']' || c == '}' ? previousOffset + 1 : -1;
						}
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
