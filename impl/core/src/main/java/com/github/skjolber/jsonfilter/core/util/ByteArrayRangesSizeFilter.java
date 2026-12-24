package com.github.skjolber.jsonfilter.core.util;

import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.core.MaxSizeFromEndJsonFilter;

public class ByteArrayRangesSizeFilter extends ByteArrayRangesFilter {

	private boolean[] squareBrackets = new boolean[32];
	private int mark;
	private int level;
	private int maxSizeLimit = -1;

	public ByteArrayRangesSizeFilter(int initialCapacity, int length, byte[] pruneMessage, byte[] anonymizeMessage,
			byte[] truncateMessage) {
		super(initialCapacity, length, pruneMessage, anonymizeMessage, truncateMessage);
	}

	/**
	 * An initially fitting input or suffix can outgrow the limit after path filtering.
	 * Reuse its ranges and allocate bracket storage only if a cut is needed.
	 */
	public static ByteArrayRangesFilter enforceMaxSize(byte[] chars, int end, int maxSize, ByteArrayRangesFilter ranges) {
		if(ranges == null || ranges.getMaxOutputLength() <= maxSize) {
			return ranges;
		}
		int excess = ranges.getMaxOutputLength() - maxSize;
		ByteArrayRangesSizeFilter filter;
		if(ranges instanceof ByteArrayRangesSizeFilter) {
			filter = (ByteArrayRangesSizeFilter) ranges;
		} else {
			filter = new ByteArrayRangesSizeFilter(ranges);
		}
		filter.trimFromEnd(chars, end, end - excess);
		return filter;
	}

	private ByteArrayRangesSizeFilter(ByteArrayRangesFilter source) {
		super(source);
	}

	/** true if prune and anonymize messages make the output larger than the input, so that the rest of the document cannot be kept without max size checks */
	protected boolean replacementGrowth;

	public void setReplacementGrowth(boolean replacementGrowth) {
		this.replacementGrowth = replacementGrowth;
	}

	public boolean isReplacementGrowth() {
		return replacementGrowth;
	}

	/**
	 * Locate the last complete value that fits after path filtering. The limit
	 * is an absolute input position adjusted for the recorded replacements.
	 * Moving past a replacement undoes its adjustment. A pruned subtree is
	 * atomic, even if the original JSON contains potential cut points.
	 */
	public void trimFromEnd(byte[] chars, int end, int limit) {
		level = 0;
		if(end <= limit) {
			return;
		}

		int pos = end;
		int start = end - maxLength;
		while(pos > start && chars[pos - 1] <= 0x20) {
			pos--;
		}
		if(pos <= limit) {
			// Only trailing whitespace overflows.
			deleteTail(limit, end);
			return;
		}

		int originalLimit = limit - removedLength;
		int depth = 0;
		while(pos > start) {
			if(filterIndex > 0 && pos == filter[filterIndex - 2]) {
				pos = discardLastReplacement(pruneMessage.length, anonymizeMessage.length, truncateMessage.length);
				limit = originalLimit + removedLength;
				continue;
			}

			switch(chars[--pos]) {
				case '}':
				case ']':
					if(depth == squareBrackets.length) {
						grow(squareBrackets);
					}
					squareBrackets[depth++] = chars[pos] == ']';
					// Like a comma, a closing bracket ends the previous value.
				case ',':
					while(pos > limit - depth && chars[pos - 1] <= 0x20) {
						pos--;
					}
					if(pos <= limit - depth) {
						level = depth;
						deleteTail(pos, end);
						return;
					}
					break;
				case '{':
				case '[':
					if(pos + 1 <= limit - depth) {
						level = depth;
						deleteTail(pos + 1, end);
						return;
					}
					depth--;
					break;
				case '"':
					// A string truncation ends just before the closing quote.
					if(filterIndex > 0 && pos == filter[filterIndex - 2]) {
						pos = discardLastReplacement(pruneMessage.length, anonymizeMessage.length, truncateMessage.length);
						limit = originalLimit + removedLength;
					}
					pos = MaxSizeFromEndJsonFilter.scanBackwardBeyondQuotedValue(chars, pos);
					break;
			}
		}
		deleteTail(start, end);
	}

	/**
	 * A copy of {@link ByteArrayRangesFilter#addMaxLength(byte[], int, int, int)} for the max size scanning loop of
	 * MaxStringLengthMaxSizeJsonFilter. HotSpot profiles branches per method, so if both that loop and the
	 * plain max string length loop, which takes over when the rest of the document fits, inline the same method,
	 * they share the profile of the rarely taken alignment branches, and that profile decides how each loop is
	 * compiled. With its own copy, each loop gets its own profile and code.
	 *
	 * @param chars input
	 * @param start index of the first byte to remove
	 * @param end index of the closing quote
	 * @param length number of bytes removed, excluding the alignment
	 * @return true if the value was truncated
	 */

	public boolean addMaxLengthMaxSize(byte[] chars, int start, int end, int length) {
		if(length < 0) {
			throw new IllegalArgumentException("Negative length " + length);
		}

		int alignedStart = getStringAlignmentMaxSize(chars, start);

		length += start - alignedStart;

		// if truncate message + digits is smaller than the actual payload, trim it.
		int remove = end - alignedStart - truncateMessage.length - lengthToDigits(length); // max integer
		if(remove > 0) {
			addMaxLength(alignedStart, end, length);

			this.removedLength += remove;

			return true;
		}
		return false;
	}

	/**
	 * The alignment for {@link #addMaxLengthMaxSize(byte[], int, int, int)}.
	 * The common case comes first: the cut can only split a multi-byte character or an escape if the byte
	 * before the cut is not ASCII, or a backslash is among the six bytes before it.
	 * The rest is left to {@link #getStringAlignment(byte[], int)}, which rarely runs.
	 * <br>
	 * This is a separate method so that where the call is cold, C2 keeps it out of line, like the call to
	 * getStringAlignment(..) it replaces. Inlining it there changes how the max size loop is compiled.
	 *
	 * @param chars input
	 * @param start index of the first byte to remove
	 * @return start, moved backwards if needed
	 */

	private static int getStringAlignmentMaxSize(byte[] chars, int start) {
		if(start > 6
				&& chars[start - 1] >= 0 // ASCII
				&& chars[start - 1] != '\\' && chars[start - 2] != '\\' && chars[start - 3] != '\\'
				&& chars[start - 4] != '\\' && chars[start - 5] != '\\' && chars[start - 6] != '\\') {
			return start;
		}
		return getStringAlignment(chars, start);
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
	
	@Override
	protected int getCloseStructureLength() {
		// one bracket per open object or array
		return Math.max(level, 0);
	}

	public void closeStructure(ResizableByteArrayOutputStream output) {
		for(int i = level - 1; i >= 0; i--) {
			if(squareBrackets[i]) {
				output.write(']');
			} else {
				output.write('}');
			}
		}
	}	
	
	public void setSquareBrackets(boolean[] squareBrackets) {
		this.squareBrackets = squareBrackets;
	}

	public int skipObjectOrArrayMaxSizeMaxStringLength(byte[] chars, int offset, int maxSizeLimit, int maxReadLimit, int maxStringLength) {
		int level = getLevel();
		int levelLimit = level - 1;
		
		boolean[] squareBrackets = getSquareBrackets();
		int mark = getMark();

		loop:
		while(offset < maxSizeLimit) {
			switch(chars[offset]) {
				case '{' :
				case '[' :
				{
					maxSizeLimit--;
					if(offset >= maxSizeLimit) {
						break loop;
					}
					
					squareBrackets[level] = chars[offset] == '[';
					
					level++;
					if(level >= squareBrackets.length) {
						squareBrackets = grow(squareBrackets);
					}

					offset++;
					mark = offset;

					continue;
				}
				case ']' :
				case '}' : {
					level--;
					maxSizeLimit++;

					offset++;
					mark = offset;

					if(level == levelLimit) {
						break loop;
					}
					continue;
				}
				case ',' :
					mark = offset;
					break;
				case '"' : {
					int nextOffset = scanBeyondQuotedValue(chars, offset);

					if(nextOffset - offset <= maxStringLength) {
						offset = nextOffset;
						
						continue;
					}
					// is this a field name or a value? A field name must be followed by a colon
					
					// special case: no whitespace
					if(chars[nextOffset] == ':') {
						// key
						offset = nextOffset + 1;
						
						continue;
					} else {
						// most likely there is now no whitespace, but a comma, end array or end object
						
						// legal whitespaces are:
						// space: 0x20
						// tab: 0x09
						// carriage return: 0x0D
						// newline: 0x0A
						
						int end = nextOffset - 1;
						if(chars[nextOffset] <= 0x20) {
							// fast-forward over whitespace
							// optimization: scan for highest value
							nextOffset = ByteArrayWhitespaceFilter.skipWhitespace(chars, nextOffset);

							if(chars[nextOffset] == ':') {
								// was a key
								offset = nextOffset + 1;
								continue;
							}
						}
						
						if(offset + maxStringLength > maxSizeLimit) {
							offset = nextOffset;
							
							break loop;
						}

						int removedLength = getRemovedLength();
						if(addMaxLength(chars, offset + maxStringLength - 1, end, -(offset + maxStringLength - end - 1))) {
							// increment limit since we removed something
							maxSizeLimit += getRemovedLength() - removedLength;
	
							if(maxSizeLimit > maxReadLimit) {
								maxSizeLimit = maxReadLimit;
							}
							
							if(nextOffset > maxSizeLimit) {
								if(end < maxSizeLimit) {
									// the truncated string fits, but not the whitespace after it:
									// keep the truncated string, and cut the document after it
									mark = end + 1;
									offset = nextOffset;

									break loop;
								}
								// even with the truncation, the string does not fit
								maxSizeLimit -= getRemovedLength() - removedLength;

								removeLastFilter();
								
								offset = nextOffset;
								
								break loop;
							}
						}
						
						offset = nextOffset;
						
						if(nextOffset <= maxSizeLimit) {
							mark = offset;
						}
					}
					
					continue;
				}
				default : // do nothing
			}
			offset++;
		}
		
		setLevel(level);
		setMark(mark);
		setMaxSizeLimit(maxSizeLimit);

		return offset;
	}

	public int anonymizeSubtree(byte[] chars, int offset, int maxSizeLimit) {
		int levelLimit = getLevel();
		
		int level = getLevel();
		
		boolean[] squareBrackets = getSquareBrackets();
		int mark = getMark();

		loop:
		while(offset < maxSizeLimit) {
			switch(chars[offset]) {
				case '[' : 
				case '{' : {
					maxSizeLimit--;
					if(offset >= maxSizeLimit) {
						break loop;
					}
					
					squareBrackets[level] = chars[offset] == '[';
					
					level++;
					if(level >= squareBrackets.length) {
						squareBrackets = grow(squareBrackets);
					}
					
					offset++;
					mark = offset;

					continue;
				}
	
				case ']' : 
				case '}' : {
					level--;
					maxSizeLimit++;
					
					offset++;
					mark = offset;

					if(level == levelLimit) {
						// level same as before
						setMark(mark);
						setMaxSizeLimit(maxSizeLimit);
						
						return offset;
					}
					continue;
				}
				case ',' : {
					mark = offset;
					break;
				}
				case ' ' : 
				case '\t' : 
				case '\n' : 
				case '\r' : {
					break;
				}
				case '"' : {
					int nextOffset = scanBeyondQuotedValue(chars, offset);
	
					// is this a field name or a value? A field name must be followed by a colon
					
					// special case: no whitespace
					if(chars[nextOffset] == ':') {
						// key
						offset = nextOffset + 1;
					} else {
						// most likely there is now no whitespace, but a comma, end array or end object
						
						// legal whitespaces are:
						// space: 0x20
						// tab: 0x09 \t
						// carriage return: 0x0D \r
						// newline: 0x0A \n
						
						if(chars[nextOffset] > 0x20) {						
							// was a value
							if(offset + getAnonymizeMessageLength() <= maxSizeLimit) {
								
								int removedLength = getRemovedLength();
								addAnon(offset, nextOffset);
								maxSizeLimit += getRemovedLength() - removedLength;

								if(nextOffset <= maxSizeLimit) {
									mark = nextOffset;
								} else {
									maxSizeLimit -= getRemovedLength() - removedLength;
									
									removeLastFilter();
									
									break loop;
								}
							} else {
								// the anonymized value does not fit: stop at the start of the value, so that
								// neither the caller nor markToLimit(..) can include the raw value
								maxSizeLimit = offset;
								break loop;
							}

							offset = nextOffset;
						} else {
							// fast-forward over whitespace
							int end = nextOffset;
	
							// optimization: scan for highest value
							// space: 0x20
							// tab: 0x09
							// carriage return: 0x0D
							// newline: 0x0A
	
							nextOffset = ByteArrayWhitespaceFilter.skipWhitespace(chars, nextOffset);
							
							if(chars[nextOffset] == ':') {
								// key
								offset = nextOffset + 1;
							} else {
								// value
								if(offset + getAnonymizeMessageLength() <= maxSizeLimit) {
									
									int removedLength = getRemovedLength();
									addAnon(offset, end);
									maxSizeLimit += getRemovedLength() - removedLength;
	
									if(end <= maxSizeLimit) {
										mark = end;
									} else {
										maxSizeLimit -= getRemovedLength() - removedLength;
										
										removeLastFilter();
										break loop;
									}
								} else {
									// the anonymized value does not fit: stop at the start of the value, so that
									// neither the caller nor markToLimit(..) can include the raw value
									maxSizeLimit = offset;

									break loop;
								}
								offset = nextOffset;
							}
						}
					}
					
					continue;
				}
				default : {
					// scalar value
					int nextOffset = scanBeyondUnquotedValue(chars, offset);

					if(offset + getAnonymizeMessageLength() <= maxSizeLimit) {
						
						int removedLength = getRemovedLength();
						addAnon(offset, nextOffset);
						maxSizeLimit += getRemovedLength() - removedLength;

						if(nextOffset <= maxSizeLimit) {
							mark = nextOffset;
						} else {
							maxSizeLimit -= getRemovedLength() - removedLength;

							removeLastFilter();
							break loop;
						}
					} else {
						// the anonymized value does not fit: stop at the start of the value, so that
						// neither the caller nor markToLimit(..) can include the raw value
						maxSizeLimit = offset;
						
						break loop;
					}

					offset = nextOffset;
					
					continue;
				}
			}
			offset++;
		}

		setLevel(level);
		setMark(mark);
		setMaxSizeLimit(maxSizeLimit);
		
		return offset;
	}

	public void setMaxSizeLimit(int maxSizeLimit) {
		this.maxSizeLimit = maxSizeLimit;
	}
	
	public int getMaxSizeLimit() {
		return maxSizeLimit;
	}
}
