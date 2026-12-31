/***************************************************************************
 * Copyright 2022 Thomas Rorvik Skjolberg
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
package com.github.skjolber.jsonfilter.core.ws;

import java.io.IOException;

import com.github.skjolber.jsonfilter.core.util.BracketStack;
import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.core.MaxSizeJsonFilter;
import com.github.skjolber.jsonfilter.core.util.ByteArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.ByteArrayWhitespaceFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayWhitespaceFilter;

public class MaxSizeRemoveWhitespaceJsonFilter extends RemoveWhitespaceJsonFilter {

	public MaxSizeRemoveWhitespaceJsonFilter(int maxSize, String pruneMessage, String anonymizeMessage, String truncateMessage) {
		this(-1, maxSize, pruneMessage, anonymizeMessage, truncateMessage);
	}

	public MaxSizeRemoveWhitespaceJsonFilter(int maxSize) {
		this(maxSize, FILTER_PRUNE_MESSAGE_JSON, FILTER_ANONYMIZE_JSON, FILTER_TRUNCATE_MESSAGE);
	}

	protected MaxSizeRemoveWhitespaceJsonFilter(int maxStringLength, int maxSize, String pruneJson, String anonymizeJson, String truncateJsonString) {
		super(maxStringLength, maxSize, pruneJson, anonymizeJson, truncateJsonString);
	}

	public boolean process(final char[] chars, int offset, int length, final StringBuilder buffer, JsonFilterMetrics metrics) {
		if(!mustConstrainMaxSize(length)) {
			return super.process(chars, offset, length, buffer, metrics);
		}
		
		int bufferLength = buffer.length();

		int maxSizeLimit = offset + maxSize;

		try {
			int maxReadLimit = CharArrayWhitespaceFilter.skipWhitespaceFromEnd(chars, offset, length + offset);
			if(isNonStructural(chars, offset, length)) {
				// there is no smaller valid document
				return super.process(chars, offset, length, buffer, metrics);
			}
			if(maxSizeLimit >= maxReadLimit) {
				// without the trailing whitespace, the document fits
				return super.process(chars, offset, length, buffer, metrics);
			}
			int level = process(chars, offset, offset, buffer, maxSizeLimit, maxReadLimit, 0, new boolean[32], offset, bufferLength);
			
			if(metrics != null) {
				metrics.onInput(length);
				int written = buffer.length() - bufferLength;
				if(level > 0) {
					// the document was cut, i.e. not only whitespace was removed
					metrics.onMaxSize(length - written);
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

	public static int process(final char[] chars, int offset, int flushedOffset, final StringBuilder buffer, int maxSizeLimit, int maxReadLimit, int bracketLevel, boolean[] squareBrackets, int mark,
			int streamMark) {
		loop:
		while(offset < maxSizeLimit) {
			char c = chars[offset];
			if(c <= 0x20) {
				if(flushedOffset <= mark) {
					streamMark = buffer.length() + mark - flushedOffset; 
				}
				
				// skip this char and any other whitespace
				buffer.append(chars, flushedOffset, offset - flushedOffset);
				// with the limit, the skip loops are counted loops, without a bounds check and a safepoint poll per
				// character; the limit is not whitespace, so a run always ends before it
				do {
					offset++;
					maxSizeLimit++;
				} while(offset < maxReadLimit && chars[offset] <= 0x20);

				if(maxSizeLimit >= maxReadLimit) {
					maxSizeLimit = maxReadLimit;
				}

				flushedOffset = offset;
				
				if(offset >= maxSizeLimit) {
					break loop;
				}
				c = chars[offset];
			}

			switch(c) {
				case '{' :
				case '[' :
					// check corner case
					maxSizeLimit--;
					if(offset >= maxSizeLimit) {
						break loop;
					}

					squareBrackets[bracketLevel] = c == '[';
					
					bracketLevel++;
					if(bracketLevel >= squareBrackets.length) {
						squareBrackets = BracketStack.grow(squareBrackets);
					}
					
					offset++;
					mark = offset;

					continue;
				case '}' :
				case ']' :
					bracketLevel--;
					maxSizeLimit++;
					if(maxSizeLimit >= maxReadLimit) {
						maxSizeLimit = maxReadLimit;
					}
					
					offset++;
					mark = offset;

					continue;
				case ',' :
					mark = offset;
					break;
				case '"' :
					// avoid escaped double quotes
					// also avoid to count escaped double slash an escape character
					offset = CharArrayRangesFilter.scanBeyondQuotedValue(chars, offset);
					continue;
				default:
			}
			offset++;
		}				

		CharArrayWhitespaceFilter.checkWithinDocument(offset, maxReadLimit);

		int kept = mark;
		if(bracketLevel > 0) {
			markLimit:
			if(mark <= maxSizeLimit) {
				int markLimit = MaxSizeJsonFilter.markToLimit(chars, offset, maxReadLimit, maxSizeLimit, mark);
				if(markLimit != -1 && markLimit <= maxSizeLimit) {
					kept = markLimit;
					if(markLimit >= flushedOffset) {
						buffer.append(chars, flushedOffset, markLimit - flushedOffset);
					}
					break markLimit;
				} else {
					if(mark >= flushedOffset) {
						streamMark = buffer.length() + mark - flushedOffset; 
						
						buffer.append(chars, flushedOffset, mark - flushedOffset);
					}					
				}
				buffer.setLength(streamMark);
			}
			MaxSizeJsonFilter.closeStructure(bracketLevel, squareBrackets, buffer);
		} else {
			buffer.append(chars, flushedOffset, offset - flushedOffset);
		}
		
		// report a cut only if content was dropped, not just whitespace
		return bracketLevel > 0 && MaxSizeJsonFilter.hasContent(chars, kept, maxReadLimit) ? bracketLevel : 0;
	}

	public boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output, JsonFilterMetrics metrics) {
		if(!mustConstrainMaxSize(length)) {
			return super.process(chars, offset, length, output, metrics);
		}

		int bufferLength = output.size();
		
		int maxSizeLimit = offset + maxSize;

		try {
			int maxReadLimit = ByteArrayWhitespaceFilter.skipWhitespaceFromEnd(chars, offset, length + offset);
			if(isNonStructural(chars, offset, length)) {
				// there is no smaller valid document
				return super.process(chars, offset, length, output, metrics);
			}
			if(maxSizeLimit >= maxReadLimit) {
				// without the trailing whitespace, the document fits
				return super.process(chars, offset, length, output, metrics);
			}
			
			int level = process(chars, offset, offset, output, maxSizeLimit, maxReadLimit, 0, new boolean[32], offset, bufferLength);
			
			if(metrics != null) {
				metrics.onInput(length);
				int written = output.size() - bufferLength;
				int totalSize = length;
				if(level > 0) {
					// the document was cut, i.e. not only whitespace was removed
					metrics.onMaxSize(length - written);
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

	public static int process(byte[] chars, int offset, int flushedOffset, ResizableByteArrayOutputStream stream, int maxSizeLimit, int maxReadLimit, int bracketLevel, boolean[] squareBrackets,
			int mark, int streamMark) throws IOException {
		loop:
		while(offset < maxSizeLimit) {
			
			byte c = chars[offset];
			if(c <= 0x20) {
				if(flushedOffset <= mark) {
					streamMark = stream.size() + mark - flushedOffset; 
				}
				// skip this char and any other whitespace
				stream.write(chars, flushedOffset, offset - flushedOffset);
				maxSizeLimit -= offset;
				offset = ByteArrayWhitespaceFilter.skipWhitespace(chars, offset);
				maxSizeLimit += offset;

				if(maxSizeLimit >= maxReadLimit) {
					maxSizeLimit = maxReadLimit;
				}
			
				flushedOffset = offset;

				if(offset >= maxSizeLimit) {
					break loop;
				}
				c = chars[offset];
			}
			
			switch(c) {
				case '{' :
				case '[' :
					// check corner case
					maxSizeLimit--;
					if(offset >= maxSizeLimit) {
						break loop;
					}

					squareBrackets[bracketLevel] = c == '[';
					
					bracketLevel++;
					if(bracketLevel >= squareBrackets.length) {
						squareBrackets = BracketStack.grow(squareBrackets);
					}
					
					offset++;
					mark = offset;
					
					continue;
				case '}' :
				case ']' :
					bracketLevel--;
					maxSizeLimit++;
					if(maxSizeLimit >= maxReadLimit) {
						maxSizeLimit = maxReadLimit;
					}
					
					offset++;
					mark = offset;
					
					continue;
				case ',' :
					mark = offset;
					break;
				case '"' :
					// avoid escaped double quotes
					// also avoid to count escaped double slash an escape character
					offset = ByteArrayRangesFilter.scanBeyondQuotedValue(chars, offset);
					continue;
				default : // do nothing
			}
			offset++;
		}

		CharArrayWhitespaceFilter.checkWithinDocument(offset, maxReadLimit);

		int kept = mark;
		if(bracketLevel > 0) {
			markLimit:
			if(mark <= maxSizeLimit) {
				int markLimit = MaxSizeJsonFilter.markToLimit(chars, offset, maxReadLimit, maxSizeLimit, mark);
				if(markLimit != -1 && markLimit <= maxSizeLimit) {
					kept = markLimit;
					if(markLimit >= flushedOffset) {
						stream.write(chars, flushedOffset, markLimit - flushedOffset);
					}
					break markLimit;
				} else {
					if(mark >= flushedOffset) {
						streamMark = stream.size() + mark - flushedOffset; 
						
						stream.write(chars, flushedOffset, mark - flushedOffset);
					}
				}
				stream.setSize(streamMark);
			}
			MaxSizeJsonFilter.closeStructure(bracketLevel, squareBrackets, stream);
		} else {
			stream.write(chars, flushedOffset, offset - flushedOffset);
		}
		
		// report a cut only if content was dropped, not just whitespace
		return bracketLevel > 0 && MaxSizeJsonFilter.hasContent(chars, kept, maxReadLimit) ? bracketLevel : 0;
	}

	@Override
	public boolean process(char[] chars, int offset, int length, StringBuilder output) {
		return process(chars, offset, length, output, null);
	}

	@Override
	public boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output) {
		return process(chars, offset, length, output, null);
	}
	
	@Override
	public boolean isRemovingWhitespace() {
		return true;
	}
}
