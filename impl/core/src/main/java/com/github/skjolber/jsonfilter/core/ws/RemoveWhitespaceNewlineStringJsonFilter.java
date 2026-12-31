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

import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.AbstractJsonFilter;
import com.github.skjolber.jsonfilter.core.util.ByteArrayWhitespaceFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayWhitespaceFilter;

/**
 * 
 * A special filter which also replaces line breaks (line feeds and carriage returns) in string values, with a space for each.
 * 
 */

public class RemoveWhitespaceNewlineStringJsonFilter extends AbstractJsonFilter {

	public RemoveWhitespaceNewlineStringJsonFilter(String pruneMessage, String anonymizeMessage, String truncateMessage) {
		super(-1, -1, pruneMessage, anonymizeMessage, truncateMessage);
	}

	public RemoveWhitespaceNewlineStringJsonFilter() {
		this(FILTER_PRUNE_MESSAGE_JSON, FILTER_ANONYMIZE_JSON, FILTER_TRUNCATE_MESSAGE);
	}

	public boolean process(final char[] chars, int offset, int length, final StringBuilder buffer, JsonFilterMetrics metrics) {	
		int bufferLength = buffer.length();
		
		try {
			int limit = CharArrayWhitespaceFilter.skipWhitespaceFromEnd(chars, offset, length + offset);
			
			int flushOffset = offset;
			
			while(offset < limit) {
				char c = chars[offset];
				if(c == '"') {
					
					while(true) {
						do {
							// tight inner loop for skipping normal chars. 
							// the loop will exit on regular space :-(
							do {
								offset++;
							} while(chars[offset] > '"');
							
							if(chars[offset] == '\n' || chars[offset] == '\r') {
								buffer.append(chars, flushOffset, offset - flushOffset); // not including last char (line break)
								buffer.append(' '); // convert line break to space
								flushOffset = offset + 1;
								continue;
							}
						} while(chars[offset] != '"');

						if(chars[offset - 1] != '\\') {
							break;
						}

						// is there an even number of quotes behind?
						int slashOffset = offset - 2;
						while(chars[slashOffset] == '\\') {
							slashOffset--;
						}
						if((offset - slashOffset) % 2 == 1) {
							break;
						}						
					}
					
					offset++;
					buffer.append(chars, flushOffset, offset - flushOffset);
					
					flushOffset = offset;
					
					continue;
				} else if(c <= 0x20) {
					// skip this char and any other whitespace
					buffer.append(chars, flushOffset, offset - flushOffset);
					do {
						offset++;
					} while(chars[offset] <= 0x20);
					
					flushOffset = offset;
					
					continue;
				}
				offset++;
			}
			CharArrayWhitespaceFilter.checkWithinDocument(offset, limit);
			buffer.append(chars, flushOffset, offset - flushOffset);
			
			if(metrics != null) {
				metrics.onInput(length);
				metrics.onOutput(buffer.length() - bufferLength);
			}
			
			return true;
		} catch(Exception e) {
			// do not leave partial output in the buffer
			buffer.setLength(bufferLength);
			return false;
		}
	}
	
	public boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output, JsonFilterMetrics metrics) {
		int bufferLength = output.size();
		
		try {
			int limit = ByteArrayWhitespaceFilter.skipWhitespaceFromEnd(chars, offset, length + offset);
			
			int flushOffset = offset;
			
			while(offset < limit) {
				byte c = chars[offset];
				if(c == '"') {
					
					while(true) {
						do {
							// tight inner loop for skipping normal chars. 
							// the loop will exit on regular space :-(
							do {
								offset++;
							} while(chars[offset] > '"');
							
							if(chars[offset] == '\n' || chars[offset] == '\r') {
								output.write(chars, flushOffset, offset - flushOffset); // not including last char (line break)
								output.write(' '); // convert line break to space
								flushOffset = offset + 1;
								continue;
							}
						} while(chars[offset] != '"');

						if(chars[offset - 1] != '\\') {
							break;
						}

						// is there an even number of quotes behind?
						int slashOffset = offset - 2;
						while(chars[slashOffset] == '\\') {
							slashOffset--;
						}
						if((offset - slashOffset) % 2 == 1) {
							break;
						}						
					}
					
					offset++;
					output.write(chars, flushOffset, offset - flushOffset);
					
					flushOffset = offset;
					
					continue;
				} else if(c <= 0x20) {
					// skip this char and any other whitespace
					output.write(chars, flushOffset, offset - flushOffset);
					offset = ByteArrayWhitespaceFilter.skipWhitespace(chars, offset);
					
					flushOffset = offset;
					
					continue;
				}
				offset++;
			}
			CharArrayWhitespaceFilter.checkWithinDocument(offset, limit);
			output.write(chars, flushOffset, offset - flushOffset);
			
			if(metrics != null) {
				metrics.onInput(length);
				metrics.onOutput(output.size() - bufferLength);
			}
			
			return true;
		} catch(Exception e) {
			// do not leave partial output in the buffer
			output.setSize(bufferLength);
			return false;
		}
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

	@Override
	public boolean isRemovingLinebreaksInStrings() {
		return true;
	}

}
