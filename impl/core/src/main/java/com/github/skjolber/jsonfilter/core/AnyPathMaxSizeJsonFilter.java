package com.github.skjolber.jsonfilter.core;

import java.util.Objects;

import com.github.skjolber.jsonfilter.base.path.any.AnyPathFilters;
import com.github.skjolber.jsonfilter.core.util.ByteArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.ByteArrayRangesSizeFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayRangesSizeFilter;

public class AnyPathMaxSizeJsonFilter extends AnyPathJsonFilter {
	
	private final boolean strictMaxSize;

	public AnyPathMaxSizeJsonFilter(int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes, String pruneMessage, String anonymizeMessage, String truncateMessage) {
		this(maxSize, maxPathMatches, anonymizes, prunes, pruneMessage, anonymizeMessage, truncateMessage, MaxSizeMode.LENIENT);
	}

	public AnyPathMaxSizeJsonFilter(int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes, String pruneMessage, String anonymizeMessage, String truncateMessage, MaxSizeMode maxSizeMode) {
		super(-1, maxSize, maxPathMatches, anonymizes, prunes, pruneMessage, anonymizeMessage, truncateMessage);
		this.strictMaxSize = Objects.requireNonNull(maxSizeMode, "maxSizeMode") == MaxSizeMode.STRICT;
	}

	public AnyPathMaxSizeJsonFilter(int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes) {
		this(maxSize, maxPathMatches, anonymizes, prunes, FILTER_PRUNE_MESSAGE_JSON, FILTER_ANONYMIZE_JSON, FILTER_TRUNCATE_MESSAGE);
	}

	public AnyPathMaxSizeJsonFilter(int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes, MaxSizeMode maxSizeMode) {
		this(maxSize, maxPathMatches, anonymizes, prunes, FILTER_PRUNE_MESSAGE_JSON, FILTER_ANONYMIZE_JSON, FILTER_TRUNCATE_MESSAGE, maxSizeMode);
	}
	
	@Override
	public CharArrayRangesFilter ranges(final char[] chars, int offset, int length) {
		if(!mustConstrainMaxSize(length, strictMaxSize)) {
			return super.ranges(chars, offset, length);
		}

		final CharArrayRangesSizeFilter filter = getCharArrayRangesBracketFilter(-1, length);
		filter.setReplacementGrowth(strictMaxSize);

		try {
			int end = offset + length;
			if(strictMaxSize && length <= maxSize) {
				if(maxPathMatches == -1) {
					rangesAnyPath(chars, offset, end, anyPathFilters, filter);
				} else {
					rangesAnyPath(chars, offset, end, maxPathMatches, anyPathFilters, filter);
				}
			} else {
				int start = MaxSizeJsonFilter.startOfDocument(chars, offset, length, maxSize, filter);
				filter.setMark(start);
				rangesAnyPathMaxSize(chars, start, end, start + maxSize, anyPathFilters, maxPathMatches, filter);
			}
			if(filter.isReplacementGrowth() && filter.getMaxOutputLength() > maxSize) {
				filter.trimFromEnd(chars, end, offset + maxSize + filter.getRemovedLength());
			}
			return filter;
		} catch(Exception e) {
			return null;
		}
	}

	@Override
	public ByteArrayRangesFilter ranges(final byte[] chars, int offset, int length) {
		if(!mustConstrainMaxSize(length, strictMaxSize)) {
			return super.ranges(chars, offset, length);
		}

		final ByteArrayRangesSizeFilter filter = getByteArrayRangesBracketFilter(-1, length);
		filter.setReplacementGrowth(strictMaxSize);
		
		try {
			int end = offset + length;
			if(strictMaxSize && length <= maxSize) {
				if(maxPathMatches == -1) {
					rangesAnyPath(chars, offset, end, anyPathFilters, filter);
				} else {
					rangesAnyPath(chars, offset, end, maxPathMatches, anyPathFilters, filter);
				}
			} else {
				int start = MaxSizeJsonFilter.startOfDocument(chars, offset, length, maxSize, filter);
				filter.setMark(start);
				rangesAnyPathMaxSize(chars, start, end, start + maxSize, anyPathFilters, maxPathMatches, filter);
			}
			if(filter.isReplacementGrowth() && filter.getMaxOutputLength() > maxSize) {
				filter.trimFromEnd(chars, end, offset + maxSize + filter.getRemovedLength());
			}
			return filter;
		} catch(Exception e) {
			return null;
		}
	}

	protected static CharArrayRangesSizeFilter rangesAnyPathMaxSize(final char[] chars, int offset, int maxReadLimit, int maxSizeLimit, AnyPathFilters anyPathFilters, int pathMatches,
			CharArrayRangesSizeFilter filter) {

		boolean[] squareBrackets = filter.getSquareBrackets();
		int bracketLevel = filter.getLevel();
		int mark = filter.getMark();
		
		loop:
		while(offset < maxSizeLimit) {
			switch(chars[offset]) {
				case '[' :
				case '{' :
					maxSizeLimit--;
					if(offset >= maxSizeLimit) {
						break loop;
					}
					
					squareBrackets[bracketLevel] = chars[offset] == '[';
					bracketLevel++;
					
					if(bracketLevel >= squareBrackets.length) {
						squareBrackets = filter.grow(squareBrackets);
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

					if(bracketLevel == 0) {
						// root structure closed: the document fit, only whitespace can follow
						break loop;
					}
					continue;
				case ',' :
					mark = offset;
					break;
				case '"' :
					int nextOffset = CharArrayRangesFilter.scanQuotedValue(chars, offset);
					
					int quoteEndIndex = nextOffset;
					
					// is this a field name or a value? A field name must be followed by a colon
					
					// skip over whitespace
					// optimization: scan for highest value
					// space: 0x20
					// tab: 0x09
					// carriage return: 0x0D
					// newline: 0x0A

					while(chars[++nextOffset] <= 0x20);
					
					if(chars[nextOffset] != ':') {
						// was a text value
						offset = nextOffset;
						
						continue;
					}
					// was a field name
					
					// skip colon
					while(chars[++nextOffset] <= 0x20);
					
					FilterType filterType = anyPathFilters.matchPath(chars, offset + 1, quoteEndIndex);
					if(filterType != null) {
						int removedLength = filter.getRemovedLength();
						
						if(filterType == FilterType.PRUNE) {
							// is there space within max size?
							if(nextOffset + filter.getPruneMessageLength() > maxSizeLimit) {
								break loop;
							}
							if(chars[nextOffset] == '[' || chars[nextOffset] == '{') {
								offset = CharArrayRangesFilter.skipObjectOrArray(chars, nextOffset);
							} else {
								if(chars[nextOffset] == '"') {
									// quoted value
									offset = CharArrayRangesFilter.scanQuotedValue(chars, nextOffset);
									
									offset = CharArrayRangesFilter.scanBeyondUnquotedValue(chars, offset);
								} else {
									offset = CharArrayRangesFilter.scanBeyondUnquotedValue(chars, nextOffset);
								}
							}
							
							filter.addPrune(nextOffset, offset);
							
							// increment limit since we removed something
							maxSizeLimit += filter.getRemovedLength() - removedLength;
							
							mark = offset;
						} else {
							if(chars[nextOffset] == '[' || chars[nextOffset] == '{') {
								// filter as tree
								filter.setLevel(bracketLevel);
								filter.setMark(mark);
								
								offset = filter.anonymizeSubtree(chars, nextOffset, maxSizeLimit);

								squareBrackets = filter.getSquareBrackets();
								mark = filter.getMark();
								bracketLevel = filter.getLevel();

								// increment limit since we removed something
								maxSizeLimit = filter.getMaxSizeLimit();
							} else {
								if(nextOffset + filter.getAnonymizeMessageLength() > maxSizeLimit) {
									break loop;
								}

								if(chars[nextOffset] == '"') {
									// quoted value
									offset = CharArrayRangesFilter.scanQuotedValue(chars, nextOffset);
									
									offset = CharArrayRangesFilter.scanBeyondUnquotedValue(chars, offset);
								} else {
									offset = CharArrayRangesFilter.scanBeyondUnquotedValue(chars, nextOffset);
								}
								
								filter.addAnon(nextOffset, offset);
								
								// increment limit since we removed something
								maxSizeLimit += filter.getRemovedLength() - removedLength;
								
								mark = offset;									
							}
						}

						// The size limit can interrupt anonymization inside the last match.
						if(offset >= maxSizeLimit) {
							break loop;
						}

						if(pathMatches != -1) {
							pathMatches--;
							if(pathMatches == 0) {
								filter.setMark(mark);
								filter.setLevel(bracketLevel);
								return rangesMaxSize(chars, offset, maxReadLimit, maxSizeLimit, filter);
							}							
						}

						if(maxSizeLimit >= maxReadLimit) {
							// filtering only for path, i.e. keep the rest of the document
							filter.setLevel(0);
							
							rangesAnyPath(chars, offset, maxReadLimit, pathMatches, anyPathFilters, filter);
							return filter;
						}

					} else {
						offset = nextOffset;
					}
					
					continue;
					
				default :
			}
			offset++;
		}

		// the level is also needed when the whole document was processed
		filter.setLevel(bracketLevel);
		if(offset < maxReadLimit && (bracketLevel > 0 || maxSizeLimit < maxReadLimit)) {
			// max size reached before end of document
			filter.setMark(mark);
			filter.setMaxSizeLimit(maxSizeLimit);
			
			if(mark < maxSizeLimit) {
				int markLimit = MaxSizeJsonFilter.markToLimit(chars, offset, maxReadLimit, maxSizeLimit, mark);
				if(markLimit != -1) {
					// filter rest of document
					filter.addDelete(markLimit, maxReadLimit);
					
					return filter;
				}
			}
			filter.addDelete(mark, maxReadLimit);

		}
		
		return filter;
	}

	protected static CharArrayRangesSizeFilter rangesMaxSize(final char[] chars, int offset, int maxReadLimit, int maxSizeLimit, CharArrayRangesSizeFilter filter) {
		int bracketLevel = filter.getLevel();
		// Closing brackets are already in the input. Compare the distances
		// to the cut from the last match and from the end of the document.
		int limit = maxSizeLimit + bracketLevel;
		if(maxReadLimit - limit <= limit - offset) {
			filter.trimFromEnd(chars, maxReadLimit, limit);
			return filter;
		}

		boolean[] squareBrackets = filter.getSquareBrackets();
		int mark = filter.getMark();
		
		loop:
		while(offset < maxSizeLimit) {
			switch(chars[offset]) {
				case '{' :
				case '[' :
					maxSizeLimit--;
					if(offset >= maxSizeLimit) {
						break loop;
					}
					
					squareBrackets[bracketLevel] = chars[offset] == '[';
					
					bracketLevel++;
					if(bracketLevel >= squareBrackets.length) {
						squareBrackets = filter.grow(squareBrackets);
					}
					
					offset++;
					mark = offset;
					
					continue;
				case '}' :
				case ']' :
					maxSizeLimit++;
					bracketLevel--;
					
					offset++;
					mark = offset;
					
					if(bracketLevel == 0) {
						// root structure closed: the document fit, only whitespace can follow
						break loop;
					}
					continue;
				case ',' :
					mark = offset;
					break;
				case '"' :					
					offset = CharArrayRangesFilter.scanQuotedValue(chars, offset);
				default : // do nothing
			}
			offset++;			
		}
		
		// the level is also needed when the whole document was processed
		filter.setLevel(bracketLevel);
		if(offset < maxReadLimit && (bracketLevel > 0 || maxSizeLimit < maxReadLimit)) {
			// max size reached before end of document
			filter.setMark(mark);
			filter.setMaxSizeLimit(maxSizeLimit);
			
			if(mark < maxSizeLimit) {
				int markLimit = MaxSizeJsonFilter.markToLimit(chars, offset, maxReadLimit, maxSizeLimit, mark);
				if(markLimit != -1) {
					// filter rest of document
					filter.addDelete(markLimit, maxReadLimit);
					
					return filter;
				}
			}
			filter.addDelete(mark, maxReadLimit);
		}
		
		return filter;
	}
	
	protected static ByteArrayRangesSizeFilter rangesAnyPathMaxSize(final byte[] chars, int offset, int maxReadLimit, int maxSizeLimit, AnyPathFilters anyPathFilters, int pathMatches,
			ByteArrayRangesSizeFilter filter) {

		boolean[] squareBrackets = filter.getSquareBrackets();
		int bracketLevel = filter.getLevel();
		int mark = filter.getMark();
		
		loop:
		while(offset < maxSizeLimit) {
			switch(chars[offset]) {
				case '[' :
				case '{' :
					maxSizeLimit--;
					if(offset >= maxSizeLimit) {
						break loop;
					}
					
					squareBrackets[bracketLevel] = chars[offset] == '[';
					bracketLevel++;
					
					if(bracketLevel >= squareBrackets.length) {
						squareBrackets = filter.grow(squareBrackets);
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
					if(bracketLevel == 0) {
						// root structure closed: the document fit, only whitespace can follow
						break loop;
					}
					continue;
				case ',' :
					mark = offset;
					break;
				case '"' :
					int nextOffset = ByteArrayRangesFilter.scanQuotedValue(chars, offset);
					
					int quoteEndIndex = nextOffset;
					
					// is this a field name or a value? A field name must be followed by a colon
					// optimization: scan for highest value
					// space: 0x20
					// tab: 0x09
					// carriage return: 0x0D
					// newline: 0x0A

					while(chars[++nextOffset] <= 0x20);
					
					if(chars[nextOffset] != ':') {
						// was a text value
						offset = nextOffset;
						
						continue;
					}
					// was a field name

					// skip colon
					while(chars[++nextOffset] <= 0x20);

					FilterType filterType = anyPathFilters.matchPath(chars, offset + 1, quoteEndIndex);
					if(filterType != null) {
						int removedLength = filter.getRemovedLength();
						
						if(filterType == FilterType.PRUNE) {
							// is there space within max size?
							if(nextOffset + filter.getPruneMessageLength() > maxSizeLimit) {
								break loop;
							}
							if(chars[nextOffset] == '[' || chars[nextOffset] == '{') {
								offset = ByteArrayRangesFilter.skipObjectOrArray(chars, nextOffset);
							} else {
								if(chars[nextOffset] == '"') {
									// quoted value
									offset = ByteArrayRangesFilter.scanQuotedValue(chars, nextOffset);
									
									offset = ByteArrayRangesFilter.scanBeyondUnquotedValue(chars, offset);
								} else {
									offset = ByteArrayRangesFilter.scanBeyondUnquotedValue(chars, nextOffset);
								}
							}
							
							filter.addPrune(nextOffset, offset);

							// increment limit since we removed something
							maxSizeLimit += filter.getRemovedLength() - removedLength;
							
							mark = offset;
						} else {
							if(chars[nextOffset] == '[' || chars[nextOffset] == '{') {
								// filter as tree
								filter.setLevel(bracketLevel);
								filter.setMark(mark);
								
								offset = filter.anonymizeSubtree(chars, nextOffset, maxSizeLimit);

								squareBrackets = filter.getSquareBrackets();
								mark = filter.getMark();
								bracketLevel = filter.getLevel();

								// increment limit since we removed something
								maxSizeLimit = filter.getMaxSizeLimit();
							} else {
								if(nextOffset + filter.getAnonymizeMessageLength() > maxSizeLimit) {
									break loop;
								}

								if(chars[nextOffset] == '"') {
									// quoted value
									offset = ByteArrayRangesFilter.scanQuotedValue(chars, nextOffset);
									
									offset = ByteArrayRangesFilter.scanBeyondUnquotedValue(chars, offset);
								} else {
									offset = ByteArrayRangesFilter.scanBeyondUnquotedValue(chars, nextOffset);
								}
								
								filter.addAnon(nextOffset, offset);
								
								// increment limit since we removed something
								maxSizeLimit += filter.getRemovedLength() - removedLength;
								
								mark = offset;									
							}
						}
						
						// The size limit can interrupt anonymization inside the last match.
						if(offset >= maxSizeLimit) {
							break loop;
						}

						if(pathMatches != -1) {
							pathMatches--;
							if(pathMatches == 0) {
								filter.setMark(mark);
								filter.setLevel(bracketLevel);
								return rangesMaxSize(chars, offset, maxReadLimit, maxSizeLimit, filter);
							}							
						}

						if(maxSizeLimit >= maxReadLimit) {
							// filtering only for path, i.e. keep the rest of the document
							filter.setLevel(0);
							
							rangesAnyPath(chars, offset, maxReadLimit, pathMatches, anyPathFilters, filter);
							return filter;
						}
						
					} else {
						offset = nextOffset;
					}
					continue;
					
				default :
			}
			offset++;
		}

		// the level is also needed when the whole document was processed
		filter.setLevel(bracketLevel);
		if(offset < maxReadLimit && (bracketLevel > 0 || maxSizeLimit < maxReadLimit)) {
			// max size reached before end of document
			filter.setMark(mark);
			filter.setMaxSizeLimit(maxSizeLimit);
			
			if(mark < maxSizeLimit) {
				int markLimit = MaxSizeJsonFilter.markToLimit(chars, offset, maxReadLimit, maxSizeLimit, mark);
				if(markLimit != -1) {
					// filter rest of document
					filter.addDelete(markLimit, maxReadLimit);
					
					return filter;
				}
			}
			filter.addDelete(mark, maxReadLimit);
		}
		
		return filter;
	}
	
	protected static ByteArrayRangesSizeFilter rangesMaxSize(final byte[] chars, int offset, int maxReadLimit, int maxSizeLimit, ByteArrayRangesSizeFilter filter) {
		int bracketLevel = filter.getLevel();
		// Closing brackets are already in the input. Compare the distances
		// to the cut from the last match and from the end of the document.
		int limit = maxSizeLimit + bracketLevel;
		if(maxReadLimit - limit <= limit - offset) {
			filter.trimFromEnd(chars, maxReadLimit, limit);
			return filter;
		}

		boolean[] squareBrackets = filter.getSquareBrackets();
		int mark = filter.getMark();
		
		loop:
		while(offset < maxSizeLimit) {
			switch(chars[offset]) {
				case '{' :
				case '[' :
					maxSizeLimit--;
					if(offset >= maxSizeLimit) {
						break loop;
					}
					
					squareBrackets[bracketLevel] = chars[offset] == '[';
					
					bracketLevel++;
					if(bracketLevel >= squareBrackets.length) {
						squareBrackets = filter.grow(squareBrackets);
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
					
					if(bracketLevel == 0) {
						// root structure closed: the document fit, only whitespace can follow
						break loop;
					}
					continue;
				case ',' :
					mark = offset;
					break;
				case '"' :
					offset = ByteArrayRangesFilter.scanQuotedValue(chars, offset);
				default : // do nothing
			}
			offset++;			
		}
		
		// the level is also needed when the whole document was processed
		filter.setLevel(bracketLevel);
		if(offset < maxReadLimit && (bracketLevel > 0 || maxSizeLimit < maxReadLimit)) {
			// max size reached before end of document
			filter.setMark(mark);
			filter.setMaxSizeLimit(maxSizeLimit);
			
			if(mark < maxSizeLimit) {
				int markLimit = MaxSizeJsonFilter.markToLimit(chars, offset, maxReadLimit, maxSizeLimit, mark);
				if(markLimit != -1) {
					// filter rest of document
					filter.addDelete(markLimit, maxReadLimit);
					
					return filter;
				}
			}
			filter.addDelete(mark, maxReadLimit);
		}
		
		return filter;
	}	
}
