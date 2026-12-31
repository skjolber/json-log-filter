package com.github.skjolber.jsonfilter.core.util;

import com.github.skjolber.jsonfilter.JsonFilterMetrics;

public class CharArrayWhitespaceSizeFilter extends CharArrayWhitespaceFilter {

	protected int maxSizeLimit;

	protected boolean[] squareBrackets = new boolean[32];
	protected int level;	
	
	protected int mark;
	protected int writtenMark;

	public CharArrayWhitespaceSizeFilter(char[] pruneMessage, char[] anonymizeMessage, char[] truncateMessage) {
		super(pruneMessage, anonymizeMessage, truncateMessage);
	}

	public int getWrittenMark() {
		return writtenMark;
	}

	public void setWrittenMark(int writtenMark) {
		this.writtenMark = writtenMark;
	}
	
	public boolean[] grow(boolean[] squareBrackets) {
		boolean[] next = new boolean[squareBrackets.length + 32];
		System.arraycopy(squareBrackets, 0, next, 0, squareBrackets.length);
		this.squareBrackets = next;
		return next;
	}

	public boolean[] getSquareBrackets() {
		return squareBrackets;
	}
	
	public int getLevel() {
		return level;
	}
	
	public int getMark() {
		return mark;
	}
	
	public void setLevel(int level) {
		this.level = level;
	}
	
	public void setMark(int mark) {
		this.mark = mark;
	}

	public void setMaxSizeLimit(int limit) {
		this.maxSizeLimit = limit;
	}
	
	public int getMaxSizeLimit() {
		return maxSizeLimit;
	}

	public int skipObjectOrArrayMaxSizeMaxStringLength(final char[] chars, int offset, int maxReadLimit, final StringBuilder buffer, int maxStringLength, JsonFilterMetrics metrics) {

		int bracketLevel = getLevel();
		int levelLimit = bracketLevel - 1;
		
		int maxSizeLimit = getMaxSizeLimit();

		boolean[] squareBrackets = getSquareBrackets();

		int mark = getMark();
		int streamMark = getWrittenMark();

		int flushOffset = getFlushOffset();
		
		loop: while(offset < maxSizeLimit) {
			char c = chars[offset];
			if(c <= 0x20) {
				if(flushOffset <= mark) {
					streamMark = buffer.length() + mark - flushOffset; 
				}
				// skip this char and any other whitespace
				buffer.append(chars, flushOffset, offset - flushOffset);
				// the whitespace skips stop at the read limit, so that C2 compiles them as counted loops,
				// without a bounds check and a safepoint poll per character
				do {
					offset++;
					maxSizeLimit++;
				} while(offset < maxReadLimit && chars[offset] <= 0x20);


				flushOffset = offset;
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
					// grow via the field, so that callers see the grown array
					squareBrackets = grow(squareBrackets);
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

				if(bracketLevel == levelLimit) {
					break loop;
				}

				continue;
			case ',' :
				mark = offset;
				break;		
			case '"': {
				int nextOffset = CharArrayRangesFilter.scanQuotedValue(chars, offset);

				int endQuoteIndex = nextOffset;
				
				nextOffset++;

				if(endQuoteIndex - offset < maxStringLength + 2) {
					offset = nextOffset;

					continue;
				}

				colon:
				if(chars[nextOffset] != ':') {
					int whitespace = 0;
					if(chars[nextOffset] <= 0x20) {
						do {
							nextOffset++;
						} while(nextOffset < maxReadLimit && chars[nextOffset] <= 0x20);

						whitespace = nextOffset - endQuoteIndex - 1;

						if(chars[nextOffset] == ':') {
							maxSizeLimit += whitespace;
							break colon;
						}
					}

					if(flushOffset <= mark) {
						streamMark = buffer.length() + mark - flushOffset; 
					}

					// was a value
					// the metrics are updated below, if the value fits
					int removed = CharArrayWhitespaceFilter.addMaxLength(chars, offset, buffer, flushOffset, endQuoteIndex, truncateMessage, maxStringLength, null);
					maxSizeLimit += removed;
					if(endQuoteIndex >= maxSizeLimit) {
						// the value does not fit: remove it, and cut the document at the mark
						buffer.setLength(streamMark);
						flushOffset = mark;
						offset = mark;
						maxSizeLimit = mark;
						break loop;
					}

					if(metrics != null && removed > 0) {
						metrics.onMaxStringLength(1);
					}

					// the whitespace after the value is not written
					maxSizeLimit += whitespace;

					offset = nextOffset;
					flushOffset = nextOffset;

					continue;
				}

				// was a key
				if(flushOffset <= mark) {
					streamMark = buffer.length() + mark - flushOffset; 
				}
				buffer.append(chars, flushOffset, endQuoteIndex - flushOffset + 1);
				buffer.append(':');

				nextOffset++; 
				
				offset = nextOffset;
				
				if(chars[nextOffset] <= 0x20) {
					do {
						nextOffset++;
					} while(nextOffset < maxReadLimit && chars[nextOffset] <= 0x20);
					
					maxSizeLimit += nextOffset - offset;
				}
					
				
				flushOffset = nextOffset;
				offset = nextOffset;

				continue;
			}
			}
			offset++;
		}
		
		setWrittenMark(streamMark);
		setFlushOffset(flushOffset);
		setMark(mark);
		setLevel(bracketLevel);
		setMaxSizeLimit(maxSizeLimit);

		return offset;
	}
	
	public int anonymizeObjectOrArrayMaxSize(final char[] chars, int offset, int maxReadLimit, final StringBuilder buffer, JsonFilterMetrics metrics) {
		int bracketLevel = getLevel();
		
		int levelLimit = bracketLevel - 1;

		int maxSizeLimit = getMaxSizeLimit();

		boolean[] squareBrackets = getSquareBrackets();

		int mark = getMark();
		int writtenMark = getWrittenMark();

		int flushOffset = getFlushOffset();
		
		loop: while(offset < maxSizeLimit) {
			char c = chars[offset];
			if(c <= 0x20) {
				if(flushOffset <= mark) {
					writtenMark = buffer.length() + mark - flushOffset; 
				}
				// skip this char and any other whitespace
				buffer.append(chars, flushOffset, offset - flushOffset);
				// the whitespace skips stop at the read limit, so that C2 compiles them as counted loops,
				// without a bounds check and a safepoint poll per character
				do {
					offset++;
					maxSizeLimit++;
				} while(offset < maxReadLimit && chars[offset] <= 0x20);


				flushOffset = offset;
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
					// grow via the field, so that callers see the grown array
					squareBrackets = grow(squareBrackets);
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

				if(bracketLevel == levelLimit) {
					break loop;
				}

				continue;
			case ',' :
				mark = offset;
				break;
			case '"': {
				int nextOffset = CharArrayRangesFilter.scanQuotedValue(chars, offset);

				int endQuoteIndex = nextOffset;
				nextOffset++;
				
				// key or value

				// skip whitespace
				// optimization: scan for highest value
				while(chars[nextOffset] <= 0x20) {
					nextOffset++;
				}
				
				if(chars[nextOffset] == ':') {
					if(endQuoteIndex + 1 >= maxSizeLimit) { // whitespace before the colon is not written
						offset = nextOffset;
						break loop;
					}

					// was a key
					offset = nextOffset + 1;

					if(nextOffset != endQuoteIndex + 1) {
						// did skip whitespace
						if(flushOffset <= mark) {
							writtenMark = buffer.length() + mark - flushOffset; 
						}
						buffer.append(chars, flushOffset, endQuoteIndex - flushOffset + 1);
						buffer.append(':');
						
						maxSizeLimit += nextOffset - endQuoteIndex - 1;
						
						flushOffset = offset;
					}
					continue;
				}
				
				if(offset + anonymizeMessage.length > maxSizeLimit ) {
					// the anonymized value does not fit: stop at the start of the value, so that
					// neither the caller nor markToLimit(..) can include (part of) the raw value
					maxSizeLimit = offset;
					break loop;
				}
				
				// was a value
				if(flushOffset <= mark) {
					writtenMark = buffer.length() + mark - flushOffset; 
				}
				buffer.append(chars, flushOffset, offset - flushOffset);
				buffer.append(anonymizeMessage);
				
				maxSizeLimit += nextOffset - offset - anonymizeMessage.length;
				
				if(metrics != null) {
					metrics.onAnonymize(1);
				}
				offset = nextOffset;
				flushOffset = nextOffset;				

				continue;
			}
			default : {
				// scalar value
				if(offset + anonymizeMessage.length > maxSizeLimit) {
					// the anonymized value does not fit: stop at the start of the value
					maxSizeLimit = offset;
					break loop;
				}
				if(flushOffset <= mark) {
					writtenMark = buffer.length() + mark - flushOffset; 
				}
				buffer.append(chars, flushOffset, offset - flushOffset);

				int nextOffset = offset;
				do {
					nextOffset++;
				} while(chars[nextOffset] != ',' && chars[nextOffset] != '}' && chars[nextOffset] != ']');

				buffer.append(anonymizeMessage);

				maxSizeLimit += nextOffset - offset - anonymizeMessage.length;
				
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
		
		setWrittenMark(writtenMark);
		setFlushOffset(flushOffset);
		setMark(mark);
		setLevel(bracketLevel);
		setMaxSizeLimit(maxSizeLimit);
		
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
	
}
