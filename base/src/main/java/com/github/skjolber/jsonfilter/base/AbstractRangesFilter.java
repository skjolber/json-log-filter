package com.github.skjolber.jsonfilter.base;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;

public abstract class AbstractRangesFilter {

	public static final int MAX_INITIAL_ARRAY_SIZE = 256;
	public static final int DEFAULT_INITIAL_ARRAY_SIZE = 16;

	protected static final int FILTER_PRUNE = 0;
	protected static final int FILTER_ANON = 1;
	protected static final int FILTER_DELETE = 2;
	protected static final int FILTER_MAX_LENGTH = 3;
	
	public static final String FILTER_PRUNE_MESSAGE = "[removed]";
	public static final String FILTER_PRUNE_MESSAGE_JSON = '"' + FILTER_PRUNE_MESSAGE + '"';
	
	public static final String FILTER_ANONYMIZE = "*";
	public static final String FILTER_ANONYMIZE_MESSAGE = '"' + FILTER_ANONYMIZE + '"';
	public static final String FILTER_TRUNCATE_MESSAGE = "... + ";

	protected int[] filter; // start, end, type (if positive) or length (if negative)
	protected int filterIndex = 0;
	
	// calculate the approximate length
	protected final int maxLength;
	protected int removedLength;

	public AbstractRangesFilter(int initialCapacity, int length) {
		if(initialCapacity == -1) {
			initialCapacity = DEFAULT_INITIAL_ARRAY_SIZE;
		} else if(initialCapacity == 0) {
			throw new IllegalArgumentException();
		}
		this.maxLength = length;
		
		this.filter = new int[Math.min(initialCapacity, MAX_INITIAL_ARRAY_SIZE) * 3];
	}
	
	/** Take over a completed set of ranges without allocating or copying its backing array. */
	protected AbstractRangesFilter(AbstractRangesFilter source) {
		this.maxLength = source.maxLength;
		this.removedLength = source.removedLength;
		this.filter = source.filter;
		this.filterIndex = source.filterIndex;
	}

	protected void addMaxLength(int start, int end, int length) {
		add(start, end, -length);
	}
	
	public void addAnon(int start, int end) {
		add(start, end, FILTER_ANON);
	}
	
	public void addPrune(int start, int end) {
		add(start, end, FILTER_PRUNE);
	}
	
	public void add(FilterType type, int start, int end) {
		if(type == FilterType.PRUNE) {
			addPrune(start, end);
		} else if(type == FilterType.ANON){
			addAnon(start, end);
		}
	}
	
	
	public void addDelete(int start, int end) {
		add(start, end, FILTER_DELETE);
	}
	
	private void add(int start, int end, int type) {
		if(filter.length <= filterIndex) {
			
			int[] next = new int[filter.length * 2];
			System.arraycopy(filter, 0, next, 0, filter.length);
			
			filter = next;
		}

		filter[filterIndex++] = start;
		filter[filterIndex++] = end;
		filter[filterIndex++] = type;
	}

	public int getFilterIndex() {
		return filterIndex;
	}

	public void removeLastFilter() {
		filterIndex -= 3;
	}
	
	public int lastReplacementEnd() {
		if(filterIndex == 0) {
			return -1;
		}
		return filter[filterIndex - 2];
	}

	/**
	 * Discard a replacement while walking the ranges backwards. Return the
	 * original start and restore the size accounting for the remaining prefix.
	 */
	protected int discardLastReplacement(int pruneLength, int anonymizeLength, int truncateLength) {
		filterIndex -= 3;
		int start = filter[filterIndex];
		int end = filter[filterIndex + 1];
		int type = filter[filterIndex + 2];
		int replacementLength;
		if(type == FILTER_PRUNE) {
			replacementLength = pruneLength;
		} else if(type == FILTER_ANON) {
			replacementLength = anonymizeLength;
		} else {
			replacementLength = truncateLength + lengthToDigits(-type);
		}
		removedLength -= end - start - replacementLength;
		return start;
	}

	/** A truncated input slice may end inside a recorded replacement. Reject overlapping ranges before writing. */
	protected void deleteTail(int start, int end) {
		if(filterIndex > 0 && filter[filterIndex - 2] > start) {
			throw new IllegalArgumentException("Cut overlaps a replacement");
		}
		addDelete(start, end);
	}

	// for testing
	protected int[] getFilter() {
		return filter;
	}
	
	public int getMaxOutputLength() {
		return maxLength - removedLength;
	}
	
	public static int lengthToDigits(int number) {
		if (number < 100000) {
			if (number < 100) {
				if (number < 10) {
					return 1;
				} else {
					return 2;
				}
			} else {
				if (number < 1000) {
					return 3;
				} else {
					if (number < 10000) {
						return 4;
					} else {
						return 5;
					}
				}
			}
		} else {
			if (number < 10000000) {
				if (number < 1000000) {
					return 6;
				} else {
					return 7;
				}
			} else {
				if (number < 100000000) {
					return 8;
				} else {
					if (number < 1000000000) {
						return 9;
					} else {
						return 10;
					}
				}
			}
		}
	}
	
	public int getRemovedLength() {
		return removedLength;
	}
}
