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
import com.github.skjolber.jsonfilter.base.AbstractMultiPathJsonFilter;
import com.github.skjolber.jsonfilter.base.path.PathItem;
import com.github.skjolber.jsonfilter.base.path.any.AnyPathFilters;
import com.github.skjolber.jsonfilter.core.util.ByteArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.ByteArrayWhitespaceFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayWhitespaceFilter;

public class PathMaxStringLengthRemoveWhitespaceJsonFilter  extends AbstractMultiPathJsonFilter {

	public PathMaxStringLengthRemoveWhitespaceJsonFilter(int maxStringLength, int maxPathMatches, String[] anonymizes, String[] prunes, String pruneMessage, String anonymizeMessage,
			String truncateMessage) {
		this(maxStringLength, -1, maxPathMatches, anonymizes, prunes, pruneMessage, anonymizeMessage, truncateMessage);
	}
	
	public PathMaxStringLengthRemoveWhitespaceJsonFilter(int maxStringLength, int maxPathMatches, String[] anonymizes, String[] prunes) {
		this(maxStringLength, maxPathMatches, anonymizes, prunes, FILTER_PRUNE_MESSAGE_JSON, FILTER_ANONYMIZE_JSON, FILTER_TRUNCATE_MESSAGE);
	}

	public PathMaxStringLengthRemoveWhitespaceJsonFilter(int maxStringLength, int maxSize, int maxPathMatches, String[] anonymizes,
			String[] prunes, String pruneMessage, String anonymizeMessage, String truncateMessage) {
		super(maxStringLength, maxSize, maxPathMatches, anonymizes, prunes, pruneMessage, anonymizeMessage, truncateMessage);
	}

	@Override
	public boolean process(char[] chars, int offset, int length, StringBuilder output) {
		return process(chars, offset, length, output, null);
	}

	@Override
	public boolean process(byte[] chars, int offset, int length, ResizableByteArrayOutputStream output) {
		return process(chars, offset, length, output, null);
	}
	
	public boolean process(final char[] chars, int offset, int length, final StringBuilder buffer, JsonFilterMetrics metrics) {
		if(isNonStructural(chars, offset, length)) {
			// rare, and cannot be handled by the regular scanners
			try {
				CharArrayRangesFilter.filterNonStructural(chars, offset, length, buffer, metrics, maxStringLength, true, pruneJsonValue, anonymizeJsonValue, truncateStringValue);
				return true;
			} catch(Exception e) {
				return false;
			}
		}

		CharArrayWhitespaceFilter filter = new CharArrayWhitespaceFilter(pruneJsonValue, anonymizeJsonValue, truncateStringValue);
		
		AnyPathFilters anyPathFilters = this.anyPathFilters;
		
		int maxStringLength = this.maxStringLength;
		
		int bufferLength = buffer.length();
		
		PathItem pathItem = this.pathItem;

		int level = 0;
		int pathMatches = this.maxPathMatches;
		
		try {
			int limit = CharArrayWhitespaceFilter.skipWhitespaceFromEnd(chars, offset, length + offset);
			
			int flushOffset = offset;

			while(offset < limit) {
				char c = chars[offset];
				if(c <= 0x20) {
					// skip this char and any other whitespace
					buffer.append(chars, flushOffset, offset - flushOffset);
					// the whitespace skips stop at the read limit, so that C2 compiles them as counted loops,
					// without a bounds check and a safepoint poll per character
					do {
						offset++;
					} while(offset < limit && chars[offset] <= 0x20);

					flushOffset = offset;
					c = chars[offset];
				}
				
				switch(c) {
				case '{' :
					if(anyPathFilters == null && level + 1 > pathItem.getLevel()) {
						filter.setFlushOffset(flushOffset);
						
						offset = filter.skipObjectMaxStringLength(chars, offset + 1, maxStringLength, buffer, metrics);
						if(offset > limit) {
							// the object is not closed within the document
							buffer.setLength(bufferLength);
							return false;
						}
						
						flushOffset = filter.getFlushOffset();

						continue;
					}
					level++;
					break;
				case '}' :
					pathItem = pathItem.constrain(level);
					
					level--;
					
					break;
				case '"' :					
					int nextOffset = CharArrayRangesFilter.scanQuotedValue(chars, offset);

					int endQuoteIndex = nextOffset;
					
					// key or value, might be whitespace

					// skip whitespace
					// optimization: scan for highest value
					do {
						nextOffset++;
					} while(nextOffset < limit && chars[nextOffset] <= 0x20);

					if(chars[nextOffset] != ':') {
						// was a value
						if(endQuoteIndex - offset - 1 > maxStringLength) {
							CharArrayWhitespaceFilter.addMaxLength(chars, offset, buffer, flushOffset, endQuoteIndex, filter.getTruncateMessage(), maxStringLength, metrics);
							flushOffset = nextOffset;
						} else if(nextOffset != endQuoteIndex + 1) {
							buffer.append(chars, flushOffset, endQuoteIndex - flushOffset + 1);
							flushOffset = nextOffset;
						}
						
						offset = nextOffset;
						
						continue;
					}

					FilterType filterType = null;
					
					// match again any higher filter
					pathItem = pathItem.constrain(level).matchPath(level, chars, offset + 1, endQuoteIndex);
					if(pathItem.hasType()) {
						// matched
						filterType = pathItem.getType();
						
						pathItem = pathItem.constrain(level);
					}
					
					if(anyPathFilters != null && filterType != FilterType.PRUNE) {
						// prune takes precedence over anonymize
						filterType = FilterType.strongest(filterType, anyPathFilters.matchPath(chars, offset + 1, endQuoteIndex));
					}
					
					if(filterType != null) {
						buffer.append(chars, flushOffset, endQuoteIndex - flushOffset + 1);
						buffer.append(':');
						
						// skip whitespace
						// optimization: scan for highest value
						do {
							nextOffset++;
						} while(nextOffset < limit && chars[nextOffset] <= 0x20);

						if(chars[nextOffset] == '[' || chars[nextOffset] == '{') {
							if(filterType == FilterType.PRUNE) {
								// skip both whitespace and actual content
								if(chars[nextOffset] == '[') {
									offset = CharArrayRangesFilter.skipArray(chars, nextOffset);
								} else {
									offset = CharArrayRangesFilter.skipObject(chars, nextOffset);
								}

								buffer.append(filter.getPruneMessage());
								if(metrics != null) {
									metrics.onPrune(1);
								}

								flushOffset = offset;
							} else {
								filter.setFlushOffset(nextOffset);

								offset = filter.anonymizeObjectOrArray(chars, nextOffset + 1, limit, buffer, metrics);
								
								flushOffset = filter.getFlushOffset();
							}
						} else {
							if(chars[nextOffset] == '"') {
								// quoted value
								offset = CharArrayRangesFilter.scanBeyondQuotedValue(chars, nextOffset);
							} else {
								offset = CharArrayRangesFilter.scanBeyondUnquotedValue(chars, nextOffset);
							}

							if(filterType == FilterType.PRUNE) {
								buffer.append(filter.getPruneMessage());
								if(metrics != null) {
									metrics.onPrune(1);
								}

							} else {
								buffer.append(filter.getAnonymizeMessage());
								if(metrics != null) {
									metrics.onAnonymize(1);
								}

							}
							
							flushOffset = offset;
						}
						
						if(pathMatches != -1) {
							pathMatches--;
							if(pathMatches == 0) {
								// remove whitespace + max string length
								MaxStringLengthRemoveWhitespaceJsonFilter.processMaxStringLength(chars, offset, limit, flushOffset, buffer, metrics, maxStringLength, filter.getTruncateMessage());
								
								if(metrics != null) {
									metrics.onInput(length);
									metrics.onOutput(buffer.length() - bufferLength);
								}
								
								return true;
							}							
						}
					} else {
						if(nextOffset != endQuoteIndex + 1) {
							buffer.append(chars, flushOffset, endQuoteIndex - flushOffset + 1);
							flushOffset = nextOffset;
						}
						offset = nextOffset;
					}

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
		if(isNonStructural(chars, offset, length)) {
			// rare, and cannot be handled by the regular scanners
			try {
				ByteArrayRangesFilter.filterNonStructural(chars, offset, length, output, metrics, maxStringLength, true, pruneJsonValueAsBytes, anonymizeJsonValueAsBytes, truncateStringValueAsBytes);
				return true;
			} catch(Exception e) {
				return false;
			}
		}

		ByteArrayWhitespaceFilter filter = new ByteArrayWhitespaceFilter(pruneJsonValueAsBytes, anonymizeJsonValueAsBytes, truncateStringValueAsBytes);
		
		AnyPathFilters anyPathFilters = this.anyPathFilters;

		int maxStringLength = this.maxStringLength;

		int bufferLength = output.size();

		PathItem pathItem = this.pathItem;

		int level = 0;
		int pathMatches = this.maxPathMatches;

		try {
			int limit = ByteArrayWhitespaceFilter.skipWhitespaceFromEnd(chars, offset, length + offset);

			int flushOffset = offset;

			while(offset < limit) {
				byte c = chars[offset];
				if(c <= 0x20) {
					// skip this char and any other whitespace
					output.write(chars, flushOffset, offset - flushOffset);
					offset = ByteArrayWhitespaceFilter.skipWhitespace(chars, offset);

					flushOffset = offset;
					c = chars[offset];
				}
				
				switch(c) {
				case '{' :
					if(anyPathFilters == null && level + 1 > pathItem.getLevel()) {
						filter.setFlushOffset(flushOffset);
						
						offset = filter.skipObjectMaxStringLength(chars, offset + 1, maxStringLength, output, metrics);
						if(offset > limit) {
							// the object is not closed within the document
							output.setSize(bufferLength);
							return false;
						}
						
						flushOffset = filter.getFlushOffset();
						
						continue;
					}
					level++;

					break;
				case '}' :
					
					pathItem = pathItem.constrain(level);
					
					level--;
					
					break;
				case '"' :					
					int nextOffset = ByteArrayRangesFilter.scanQuotedValue(chars, offset);

					int endQuoteIndex = nextOffset;
					
					// key or value, might be whitespace

					// skip whitespace
					// optimization: scan for highest value
					nextOffset = ByteArrayWhitespaceFilter.skipWhitespace(chars, nextOffset);

					if(chars[nextOffset] != ':') {
						// was a value
						if(endQuoteIndex - offset - 1 > maxStringLength) {
							ByteArrayWhitespaceFilter.addMaxLength(chars, offset, output, flushOffset, endQuoteIndex, filter.getTruncateMessage(), maxStringLength, filter.getDigit(), metrics);
							flushOffset = nextOffset;
						} else if(nextOffset != endQuoteIndex + 1) {
							output.write(chars, flushOffset, endQuoteIndex - flushOffset + 1);
							flushOffset = nextOffset;
						}
						
						offset = nextOffset;
						
						continue;
					}

					FilterType filterType = null;
					
					// match again any higher filter
					pathItem = pathItem.constrain(level).matchPath(level, chars, offset + 1, endQuoteIndex);
					if(pathItem.hasType()) {
						// matched
						filterType = pathItem.getType();
						
						pathItem = pathItem.constrain(level);
					}
					
					if(anyPathFilters != null && filterType != FilterType.PRUNE) {
						// prune takes precedence over anonymize
						filterType = FilterType.strongest(filterType, anyPathFilters.matchPath(chars, offset + 1, endQuoteIndex));
					}
					
					// was a field name
					if(filterType != null) {
						output.write(chars, flushOffset, endQuoteIndex - flushOffset + 1);
						output.write(':');
						
						// skip whitespace
						// optimization: scan for highest value
						nextOffset = ByteArrayWhitespaceFilter.skipWhitespace(chars, nextOffset);

						if(chars[nextOffset] == '[' || chars[nextOffset] == '{') {
							if(filterType == FilterType.PRUNE) {
								// skip both whitespace and actual content
								if(chars[nextOffset] == '[') {
									offset = ByteArrayRangesFilter.skipArray(chars, nextOffset);
								} else {
									offset = ByteArrayRangesFilter.skipObject(chars, nextOffset);
								}
								
								output.write(filter.getPruneMessage());
								if(metrics != null) {
									metrics.onPrune(1);
								}
								
								flushOffset = offset;
							} else {
								filter.setFlushOffset(nextOffset);

								offset = filter.anonymizeObjectOrArray(chars, nextOffset + 1, limit, output, metrics);
								
								flushOffset = filter.getFlushOffset();
							}
						} else {
							if(chars[nextOffset] == '"') {
								// quoted value
								offset = ByteArrayRangesFilter.scanBeyondQuotedValue(chars, nextOffset);
							} else {
								offset = ByteArrayRangesFilter.scanBeyondUnquotedValue(chars, nextOffset);
							}

							if(filterType == FilterType.PRUNE) {
								output.write(filter.getPruneMessage());
								
								if(metrics != null) {
									metrics.onPrune(1);
								}

							} else {
								output.write(filter.getAnonymizeMessage());
								
								if(metrics != null) {
									metrics.onAnonymize(1);
								}

							}
							
							flushOffset = offset;
						}
						
						if(pathMatches != -1) {
							pathMatches--;
							if(pathMatches == 0) {
								// remove whitespace + max string length
								MaxStringLengthRemoveWhitespaceJsonFilter.processMaxStringLength(chars, offset, limit, flushOffset, output, filter.getDigit(), metrics, maxStringLength,
										filter.getTruncateMessage());
								
								if(metrics != null) {
									metrics.onInput(length);
									metrics.onOutput(output.size() - bufferLength);
								}
								
								return true;
							}
						}
					} else {
						if(nextOffset != endQuoteIndex + 1) {
							output.write(chars, flushOffset, endQuoteIndex - flushOffset + 1);
							flushOffset = nextOffset;
						}
						offset = nextOffset;
					}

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
	public boolean isRemovingWhitespace() {
		return true;
	}

}
