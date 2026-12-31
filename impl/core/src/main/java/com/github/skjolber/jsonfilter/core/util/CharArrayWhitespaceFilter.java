package com.github.skjolber.jsonfilter.core.util;

import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.base.AbstractRangesFilter;

public class CharArrayWhitespaceFilter {

	protected final char[] pruneMessage;
	protected final char[] anonymizeMessage;
	protected final char[] truncateMessage;

	protected int flushOffset;
	protected byte[] digit = new byte[11];

	public CharArrayWhitespaceFilter(char[] pruneMessage, char[] anonymizeMessage, char[] truncateMessage) {
		this.pruneMessage = pruneMessage;
		this.anonymizeMessage = anonymizeMessage;
		this.truncateMessage = truncateMessage;
	}
	
	public void setFlushOffset(int start) {
		this.flushOffset = start;
	}
	
	public int getFlushOffset() {
		return flushOffset;
	}
	
	/**
	 * Skip a run of whitespace.
	 *
	 * @param chars input
	 * @param offset index of a whitespace character
	 * @return index of the first character after offset which is not whitespace
	 */

	public static int skipWhitespace(final char[] chars, int offset) {
		// unrolled: one loop test and safepoint poll per four characters, as there is no limit to count to
		while(true) {
			if(chars[offset + 1] > 0x20) {
				return offset + 1;
			}
			if(chars[offset + 2] > 0x20) {
				return offset + 2;
			}
			if(chars[offset + 3] > 0x20) {
				return offset + 3;
			}
			if(chars[offset + 4] > 0x20) {
				return offset + 4;
			}
			offset += 4;
		}
	}

	public int anonymizeObjectOrArray(char[] chars, int offset, int limit, StringBuilder buffer, JsonFilterMetrics metrics) {
		int level = 1;

		// stop processing with level is zero

		int flushOffset = getFlushOffset();

		while(true) {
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
				case '[' : 
				case '{' : {
					level++;
					break;
				}
	
				case ']' : 
				case '}' : {
					level--;
					
					if(level == 0) {
						setFlushOffset(flushOffset);
						
						return offset + 1;
					}
					break;
				}
				case ',' : {
					break;
				}
				case ' ' : 
				case '\t' : 
				case '\n' : 
				case '\r' : {
					break;
				}
				case '"' : {
					int nextOffset = CharArrayRangesFilter.scanBeyondQuotedValue(chars, offset);
					
					int postQuoteIndex = nextOffset;
					
					// key or value

					// skip whitespace
					// optimization: scan for highest value
					while(chars[nextOffset] <= 0x20) {
						nextOffset++;
					}

					if(chars[nextOffset] == ':') {
						// was a key
						offset = nextOffset + 1;

						if(nextOffset != postQuoteIndex) {
							buffer.append(chars, flushOffset, postQuoteIndex - flushOffset);
							buffer.append(':');
							
							flushOffset = offset;			
						}
						continue;
					} 
					// was a value
					buffer.append(chars, flushOffset, offset - flushOffset);
					buffer.append(anonymizeMessage);
					
					if(metrics != null) {
						metrics.onAnonymize(1);
					}
					
					offset = nextOffset;
					flushOffset = nextOffset;
					
					continue;
				}
				default : {
					// scalar value
					buffer.append(chars, flushOffset, offset - flushOffset);

					int nextOffset = offset;
					do {
						nextOffset++;
					} while(chars[nextOffset] != ',' && chars[nextOffset] != '}' && chars[nextOffset] != ']');

					buffer.append(anonymizeMessage);

					if(metrics != null) {
						metrics.onAnonymize(1);
					}

					offset = nextOffset;
					flushOffset = nextOffset;
					
					continue;
				}
			}
			offset++;
		}
	}
	
	public static int process(char[] chars, int offset, int limit, StringBuilder output) {
		int start = offset;
		
		while(offset < limit) {
			char c = chars[offset];
			if(c == '"') {
				offset = CharArrayRangesFilter.scanBeyondQuotedValue(chars, offset);
				continue;
			} else if(c <= 0x20) {
				// skip this char and any other whitespace
				output.append(chars, start, offset - start);
				// with the limit, this is a counted loop, without a bounds check and a safepoint poll per character;
				// the limit is not whitespace, so the run always ends before it
				// the whitespace skips stop at the read limit, so that C2 compiles them as counted loops,
				// without a bounds check and a safepoint poll per character
				do {
					offset++;
				} while(offset < limit && chars[offset] <= 0x20);
				
				start = offset;
				
				continue;
			}
			offset++;
		}
		checkWithinDocument(offset, limit);
		output.append(chars, start, offset - start);
		
		return offset;
	}

	/**
	 * Find the first whitespace outside of strings, so that a document without any can be returned as it is.
	 *
	 * @param chars input
	 * @param offset start offset
	 * @param limit end offset
	 * @return index of the first whitespace character, or limit if there is none
	 */

	public static int findWhitespace(char[] chars, int offset, int limit) {
		while(offset < limit) {
			char c = chars[offset];
			if(c == '"') {
				offset = CharArrayRangesFilter.scanBeyondQuotedValue(chars, offset);
			} else if(c <= 0x20) {
				return offset;
			} else {
				offset++;
			}
		}
		checkWithinDocument(offset, limit);
		return limit;
	}
	
	/**
	 * Find the end of the document, without whitespace.
	 *
	 * @param chars input
	 * @param offset start of the document
	 * @param limit end of the document
	 * @return index after the last character which is not whitespace, or offset if there is none
	 */

	public static int skipWhitespaceFromEnd(char[] chars, int offset, int limit) {
		// skip backwards so that we can jump over whitespace without checking limit
		while(limit > offset && chars[limit - 1] <= 0x20) {
			limit--;
		}

		return limit;
	}

	public static int skipWhitespaceFromEnd(char[] chars, int limit) {
		return skipWhitespaceFromEnd(chars, 0, limit);
	}
	
	public int skipObjectMaxStringLength(final char[] chars, int offset, int maxStringLength, final StringBuilder buffer, JsonFilterMetrics metrics) {
		int level = 1;

		int flushOffset = getFlushOffset();

		loop: while(true) {
			char c = chars[offset];
			if(c <= 0x20) {
				// skip this char and any other whitespace
				buffer.append(chars, flushOffset, offset - flushOffset);
				// the whitespace skips stop at the end of the array, so that C2 compiles them as counted loops,
				// without a bounds check and a safepoint poll per character
				do {
					offset++;
				} while(offset < chars.length && chars[offset] <= 0x20);

				flushOffset = offset;
				c = chars[offset];
			}
			
			switch(c) {
			case '"': {
				int nextOffset = CharArrayRangesFilter.scanQuotedValue(chars, offset);
				
				int endQuoteIndex = nextOffset;
				
				// key or value, might be followed by whitespace
				nextOffset++;
				
				if(chars[nextOffset] != ':') {

					if(chars[nextOffset] <= 0x20) {
						do {
							nextOffset++;
						} while(nextOffset < chars.length && chars[nextOffset] <= 0x20);

						if(chars[nextOffset] == ':') {
							// whitespace before colon
							buffer.append(chars, flushOffset, endQuoteIndex - flushOffset + 1);
							buffer.append(':');
							
							nextOffset++;

							if(chars[nextOffset] <= 0x20) {
								// whitespace before and after colon
								do {
									nextOffset++;
								} while(nextOffset < chars.length && chars[nextOffset] <= 0x20);
							} else {
								// whitespace before colon, but not after
							}

							flushOffset = nextOffset;
							offset = nextOffset;
							continue;
						}

						if(endQuoteIndex - offset < maxStringLength + 2) {
							// was a value, followed by whitespace
							buffer.append(chars, flushOffset, endQuoteIndex - flushOffset + 1);

							flushOffset = nextOffset;
							offset = nextOffset;
							continue;
						}
					} 
					
					// was a value
					if(endQuoteIndex - offset >= maxStringLength + 2) {
						CharArrayWhitespaceFilter.addMaxLength(chars, offset, buffer, flushOffset, endQuoteIndex, truncateMessage, maxStringLength, metrics);
						
						flushOffset = nextOffset;
					}
						
					offset = nextOffset;
					
					continue;
				} else {
					// was a key
					nextOffset++;

					if(chars[nextOffset] > 0x20) {
						// no whitespace before or after colon
						
						offset = nextOffset;
						continue;
					}

					// whitespace after colon, but not before
					buffer.append(chars, flushOffset, endQuoteIndex - flushOffset + 1);
					buffer.append(':');
					
					do {
						nextOffset++;
					} while(nextOffset < chars.length && chars[nextOffset] <= 0x20);
					
					flushOffset = nextOffset;
					offset = nextOffset;
				}
				continue;			
			}
			case '{' :
				level++;

				break;
			case '}' :
				level--;

				if(level == 0) {
					offset++;
					break loop;
				}
				break;
			}
			offset++;
		}
		
		buffer.append(chars, flushOffset, offset - flushOffset);
		
		setFlushOffset(offset);
		
		return offset;
	}
	
	public int getPruneMessageLength() {
		return pruneMessage.length;
	}

	public int getAnonymizeMessageLength() {
		return anonymizeMessage.length;
	}
	
	public char[] getAnonymizeMessage() {
		return anonymizeMessage;
	}
	
	public char[] getPruneMessage() {
		return pruneMessage;
	}
	
	public char[] getTruncateMessage() {
		return truncateMessage;
	}
		
	public static int addMaxLength(final char[] chars, int offset, final StringBuilder buffer, int flushOffset, int endQuoteIndex, char[] truncateStringValue, int maxStringLength,
			JsonFilterMetrics metrics) {
		// was a value
		int aligned = CharArrayRangesFilter.getStringAlignment(chars, offset + maxStringLength + 1);
		
		int removed = endQuoteIndex - aligned;
		
		// if truncate message + digits is smaller than the actual payload, trim it.
		int remove = removed - truncateStringValue.length - AbstractRangesFilter.lengthToDigits(removed);
		if(remove > 0) {
			buffer.append(chars, flushOffset, aligned - flushOffset);
			buffer.append(truncateStringValue);
			buffer.append(endQuoteIndex - aligned);
			buffer.append('"');
			
			if(metrics != null) {
				metrics.onMaxStringLength(1);
			}
			return remove;
		} else {
			buffer.append(chars, flushOffset, endQuoteIndex - flushOffset + 1);
			
			return 0;
		}
	}

	/**
	 * Check that filtering stopped within the document. The scans for strings and brackets have no limit, so if the
	 * document is not complete, and the array continues after it, they continue there too. That content must not be
	 * written.
	 *
	 * @param offset where filtering stopped
	 * @param limit end of the document
	 * @throws IllegalArgumentException if beyond the end of the document
	 */

	public static void checkWithinDocument(int offset, int limit) {
		if(offset > limit) {
			throw new IllegalArgumentException("Unexpected end of document");
		}
	}

}
