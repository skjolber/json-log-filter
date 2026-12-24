package com.github.skjolber.jsonfilter.core;

import java.util.Objects;

import com.github.skjolber.jsonfilter.base.path.PathItem;
import com.github.skjolber.jsonfilter.base.path.any.AnyPathFilters;
import com.github.skjolber.jsonfilter.core.util.ByteArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.ByteArrayRangesSizeFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayRangesSizeFilter;

public class PathMaxSizeMaxStringLengthJsonFilter extends PathMaxStringLengthJsonFilter {

	private final boolean strictMaxSize;

	public PathMaxSizeMaxStringLengthJsonFilter(int maxStringLength, int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes, String pruneMessage, String anonymizeMessage,
			String truncateMessage) {
		this(maxStringLength, maxSize, maxPathMatches, anonymizes, prunes, pruneMessage, anonymizeMessage, truncateMessage, MaxSizeMode.LENIENT);
	}

	public PathMaxSizeMaxStringLengthJsonFilter(int maxStringLength, int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes, String pruneMessage, String anonymizeMessage,
			String truncateMessage, MaxSizeMode maxSizeMode) {
		super(maxStringLength, maxSize, maxPathMatches, anonymizes, prunes, pruneMessage, anonymizeMessage, truncateMessage);
		this.strictMaxSize = Objects.requireNonNull(maxSizeMode, "maxSizeMode") == MaxSizeMode.STRICT;
	}

	public PathMaxSizeMaxStringLengthJsonFilter(int maxStringLength, int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes) {
		this(maxStringLength, maxSize, maxPathMatches, anonymizes, prunes, FILTER_PRUNE_MESSAGE_JSON, FILTER_ANONYMIZE_JSON, FILTER_TRUNCATE_MESSAGE);
	}

	public PathMaxSizeMaxStringLengthJsonFilter(int maxStringLength, int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes, MaxSizeMode maxSizeMode) {
		this(maxStringLength, maxSize, maxPathMatches, anonymizes, prunes, FILTER_PRUNE_MESSAGE_JSON, FILTER_ANONYMIZE_JSON, FILTER_TRUNCATE_MESSAGE, maxSizeMode);
	}
	
	@Override
	public CharArrayRangesFilter ranges(final char[] chars, int offset, int length) {
		if(!mustConstrainMaxSize(length, strictMaxSize)) {
			return super.ranges(chars, offset, length);
		}

		final CharArrayRangesSizeFilter filter = getCharArrayRangesBracketFilter(maxPathMatches, length);
		filter.setReplacementGrowth(strictMaxSize);
		try {
			int end = offset + length;
			if(strictMaxSize && length <= maxSize) {
				if(rangesMultiPathMaxStringLength(chars, offset, end, maxStringLength + 2, maxPathMatches, 0, pathItem, filter) == null) {
					return null;
				}
			} else {
				int start = MaxSizeJsonFilter.startOfDocument(chars, offset, length, maxSize, filter);
				if(scanWithSize(chars, start, end, start + maxSize, filter) == null) {
					return null;
				}
			}
			if(filter.isReplacementGrowth() && filter.getMaxOutputLength() > maxSize) {
				filter.trimFromEnd(chars, end, offset + maxSize + filter.getRemovedLength());
			}
			return filter;
		} catch(Exception e) {
			return null;
		}
	}

	private CharArrayRangesFilter scanWithSize(final char[] chars, int offset, int maxReadLimit, int maxSizeLimit, final CharArrayRangesSizeFilter filter) {
		AnyPathFilters anyPathFilters = this.anyPathFilters;
		int pathMatches = this.maxPathMatches;
		final int maxStringLength = this.maxStringLength + 2; // account for quotes
		int level = 0;
		PathItem pathItem = this.pathItem;
		int mark = offset;
		boolean[] squareBrackets = filter.getSquareBrackets();
		int bracketLevel = 0;

		try {
			loop:
			while(offset < maxSizeLimit) {
				switch(chars[offset]) {
					case '{' : 
						// check corner case
						maxSizeLimit--;
						if(offset >= maxSizeLimit) {
							break loop;
						}
						
						offset++;
						
						squareBrackets[bracketLevel] = false;
						bracketLevel++;
						
						if(bracketLevel >= squareBrackets.length) {
							squareBrackets = filter.grow(squareBrackets);
						}
						
						if(anyPathFilters == null && level > pathItem.getLevel()) {
							
							filter.setLevel(bracketLevel);
							filter.setMark(offset);
							
							offset = filter.skipObjectOrArrayMaxSizeMaxStringLength(chars, offset, maxSizeLimit, maxReadLimit, maxStringLength);

							squareBrackets = filter.getSquareBrackets();
							mark = filter.getMark();
							bracketLevel = filter.getLevel();
							maxSizeLimit = filter.getMaxSizeLimit();
							
							continue;
						}
						
						mark = offset;
						level++;

						continue;
					case '}' :
						
						pathItem = pathItem.constrain(level);
						
						level--;
						bracketLevel--;
						maxSizeLimit++;
						
						offset++;
						mark = offset;
						
						if(bracketLevel == 0) {
							// root structure closed: the document fit, only whitespace can follow
							break loop;
						}
						continue;
					case '[' : {
						// check corner case
						maxSizeLimit--;
						if(offset >= maxSizeLimit) {
							break loop;
						}
						
						squareBrackets[bracketLevel] = true;
						bracketLevel++;

						if(bracketLevel >= squareBrackets.length) {
							squareBrackets = filter.grow(squareBrackets);
						}
						
						offset++;
						mark = offset;

						continue;
					}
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
							if(quoteEndIndex - offset >= maxStringLength) {
								// text length too long
								
								if(offset + maxStringLength > maxSizeLimit) {
									// done filtering
									break loop;
								}
								int removedLength = filter.getRemovedLength();

								boolean truncated = filter.addMaxLength(chars, offset + maxStringLength - 1, quoteEndIndex, -(offset - 1 + maxStringLength - quoteEndIndex));

								// increment limit since we removed something
								maxSizeLimit += filter.getRemovedLength() - removedLength;
						
								if(nextOffset <= maxSizeLimit) {
									mark = nextOffset;
								} else {
									if(truncated) {
										filter.removeLastFilter();
									}
									filter.setLevel(bracketLevel);
									filter.addDelete(mark, maxReadLimit);
									return filter;
								}

								if(maxSizeLimit >= maxReadLimit) {
									// no need to filter for max size
									filter.setLevel(0);
									
									return rangesMultiPathMaxStringLength(chars, nextOffset, maxReadLimit, maxStringLength, pathMatches, level, pathItem, filter);
								}
							}
							offset = nextOffset;
							
							continue;
						}
						
						// was field name
						FilterType type = null;

						pathItem = pathItem.constrain(level).matchPath(level, chars, offset + 1, quoteEndIndex);

						if(pathItem.hasType()) {
							// matched
							type = pathItem.getType();
							
							pathItem = pathItem.constrain(level);
						}
						
						if(anyPathFilters != null && type != FilterType.PRUNE) {
							// prune takes precedence over anonymize
							type = FilterType.strongest(type, anyPathFilters.matchPath(chars, offset + 1, quoteEndIndex));
						}					
								
						// skip whitespace
						while(chars[++nextOffset] <= 0x20);

						if(type != null) {
							int removedLength = filter.getRemovedLength();

							if(type == FilterType.PRUNE) {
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
								if(pathMatches <= 0) {
									if(maxStringLength >= maxReadLimit - offset) {
										filter.setMark(mark);
										filter.setLevel(bracketLevel);
										return AnyPathMaxSizeJsonFilter.rangesMaxSize(chars, offset, maxReadLimit, maxSizeLimit, filter);
									}
									if(maxSizeLimit >= maxReadLimit) {
										// filter only for max string length
										bracketLevel = 0;
										offset = MaxStringLengthJsonFilter.ranges(chars, offset, maxReadLimit, maxStringLength, filter);
										break loop;
									}
									// filter only for max size and max string length
									filter.setMark(mark);
									filter.setLevel(bracketLevel);

									offset = MaxStringLengthMaxSizeJsonFilter.rangesMaxSizeMaxStringLength(chars, offset, maxReadLimit, maxSizeLimit, maxStringLength, filter);
									
									bracketLevel = filter.getLevel();
									mark = filter.getMark();
									maxSizeLimit = filter.getMaxSizeLimit();

									break loop;
								}
							}

							if(maxSizeLimit >= maxReadLimit) {
								// no need to filter for max size
								filter.setLevel(0);
								return rangesMultiPathMaxStringLength(chars, offset, maxReadLimit, maxStringLength, pathMatches, level, pathItem, filter);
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
		} catch(Exception e) {
			return null;
		}
	}

	@Override
	public ByteArrayRangesFilter ranges(final byte[] chars, int offset, int length) {
		if(!mustConstrainMaxSize(length, strictMaxSize)) {
			return super.ranges(chars, offset, length);
		}

		final ByteArrayRangesSizeFilter filter = getByteArrayRangesBracketFilter(maxPathMatches, length);
		filter.setReplacementGrowth(strictMaxSize);
		try {
			int end = offset + length;
			if(strictMaxSize && length <= maxSize) {
				if(rangesMultiPathMaxStringLength(chars, offset, end, maxStringLength + 2, maxPathMatches, 0, pathItem, filter) == null) {
					return null;
				}
			} else {
				int start = MaxSizeJsonFilter.startOfDocument(chars, offset, length, maxSize, filter);
				if(scanWithSize(chars, start, end, start + maxSize, filter) == null) {
					return null;
				}
			}
			if(filter.isReplacementGrowth() && filter.getMaxOutputLength() > maxSize) {
				filter.trimFromEnd(chars, end, offset + maxSize + filter.getRemovedLength());
			}
			return filter;
		} catch(Exception e) {
			return null;
		}
	}

	private ByteArrayRangesFilter scanWithSize(final byte[] chars, int offset, int maxReadLimit, int maxSizeLimit, final ByteArrayRangesSizeFilter filter) {
		AnyPathFilters anyPathFilters = this.anyPathFilters;
		int pathMatches = this.maxPathMatches;
		final int maxStringLength = this.maxStringLength + 2; // account for quotes
		int level = 0;
		PathItem pathItem = this.pathItem;
		int mark = offset;
		boolean[] squareBrackets = filter.getSquareBrackets();
		int bracketLevel = 0;

		try {
			loop:
			while(offset < maxSizeLimit) {
				switch(chars[offset]) {
					case '{' : 
						// check corner case
						maxSizeLimit--;
						if(offset >= maxSizeLimit) {
							break loop;
						}
						
						offset++;
						
						squareBrackets[bracketLevel] = false;
						bracketLevel++;
						
						if(bracketLevel >= squareBrackets.length) {
							squareBrackets = filter.grow(squareBrackets);
						}
						
						if(anyPathFilters == null && level > pathItem.getLevel()) {
							
							filter.setLevel(bracketLevel);
							filter.setMark(offset);
							
							offset = filter.skipObjectOrArrayMaxSizeMaxStringLength(chars, offset, maxSizeLimit, maxReadLimit, maxStringLength);
	
							squareBrackets = filter.getSquareBrackets();
							mark = filter.getMark();
							bracketLevel = filter.getLevel();
							maxSizeLimit = filter.getMaxSizeLimit();
							
							continue;
						}
						
						mark = offset;
						level++;
	
						continue;
					case '}' :
						
						pathItem = pathItem.constrain(level);
						
						level--;
						bracketLevel--;
						maxSizeLimit++;
						
						offset++;
						mark = offset;
						
						if(bracketLevel == 0) {
							// root structure closed: the document fit, only whitespace can follow
							break loop;
						}
						continue;
					case '[' : {
						// check corner case
						maxSizeLimit--;
						if(offset >= maxSizeLimit) {
							break loop;
						}
						
						squareBrackets[bracketLevel] = true;
						bracketLevel++;
	
						if(bracketLevel >= squareBrackets.length) {
							squareBrackets = filter.grow(squareBrackets);
						}
						
						offset++;
						mark = offset;
	
						continue;
					}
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
						
						// skip over whitespace

						// optimization: scan for highest value
						// space: 0x20
						// tab: 0x09
						// carriage return: 0x0D
						// newline: 0x0A
						while(chars[++nextOffset] <= 0x20);
						
						if(chars[nextOffset] != ':') {
							// was a text value
							if(quoteEndIndex - offset >= maxStringLength) {
								// text length too long
								
								if(offset + maxStringLength > maxSizeLimit) {
									// done filtering
									break loop;
								}
								int removedLength = filter.getRemovedLength();

								boolean truncated = filter.addMaxLength(chars, offset + maxStringLength - 1, quoteEndIndex, -(offset - 1 + maxStringLength - quoteEndIndex));

								// increment limit since we removed something
								maxSizeLimit += filter.getRemovedLength() - removedLength;
						
								if(nextOffset <= maxSizeLimit) {
									mark = nextOffset;
								} else {
									if(truncated) {
										filter.removeLastFilter();
									}
									filter.setLevel(bracketLevel);
									filter.addDelete(mark, maxReadLimit);
									return filter;
								}

								if(maxSizeLimit >= maxReadLimit) {
									// no need to filter for max size
									filter.setLevel(0);
									return rangesMultiPathMaxStringLength(chars, nextOffset, maxReadLimit, maxStringLength, pathMatches, level, pathItem, filter);
								}
							}
							offset = nextOffset;
							
							continue;
						}
						
						// was field name
						FilterType type = null;
						
						// match again any higher filter
						pathItem = pathItem.constrain(level).matchPath(level, chars, offset + 1, quoteEndIndex);
						if(pathItem.hasType()) {
							// matched
							type = pathItem.getType();
							
							pathItem = pathItem.constrain(level);
						}
						
						if(anyPathFilters != null && type != FilterType.PRUNE) {
							// prune takes precedence over anonymize
							type = FilterType.strongest(type, anyPathFilters.matchPath(chars, offset + 1, quoteEndIndex));
						}					
								
						// skip whitespace
						while(chars[++nextOffset] <= 0x20);

						if(type != null) {
							int removedLength = filter.getRemovedLength();

							if(type == FilterType.PRUNE) {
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
								if(pathMatches <= 0) {
									if(maxStringLength >= maxReadLimit - offset) {
										filter.setMark(mark);
										filter.setLevel(bracketLevel);
										return AnyPathMaxSizeJsonFilter.rangesMaxSize(chars, offset, maxReadLimit, maxSizeLimit, filter);
									}
									if(maxSizeLimit >= maxReadLimit) {
										// filter only for max string length
										bracketLevel = 0;
										offset = MaxStringLengthJsonFilter.ranges(chars, offset, maxReadLimit, maxStringLength, filter);
										break loop;
									}
									// filter only for max size and max string length
									filter.setMark(mark);
									filter.setLevel(bracketLevel);
									
									offset = MaxStringLengthMaxSizeJsonFilter.rangesMaxSizeMaxStringLength(chars, offset, maxReadLimit, maxSizeLimit, maxStringLength, filter);

									bracketLevel = filter.getLevel();
									mark = filter.getMark();
									maxSizeLimit = filter.getMaxSizeLimit();

									break loop;
								}
							}
							
							if(maxSizeLimit >= maxReadLimit) {
								// no need to filter for max size
								filter.setLevel(0);
								return rangesMultiPathMaxStringLength(chars, offset, maxReadLimit, maxStringLength, pathMatches, level, pathItem, filter);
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
		} catch(Exception e) {
			return null;
		}
	}
	
}
