package com.github.skjolber.jsonfilter.base.path.any;

import com.github.skjolber.jsonfilter.base.AbstractMultiPathJsonFilter;
import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;

/**
 * The key match of {@linkplain AnyPathFilters} as it was up to version 7.0.1, kept as a reference for
 * {@linkplain AnyPathFiltersTest}: the exact match and the scan for an escaped key in one method, and the exact
 * match by a lookup on length and first character.
 * <br><br>
 * It gives the same results as {@linkplain AnyPathFilters#matchPath(byte[], int, int)}, and it does the same work.
 * It was replaced because of what HotSpot inlines: the filters call the match for every key, and HotSpot inlines it
 * into their loops. With the scan for an escaped key in the same method, that scan was inlined too, although few keys
 * get that far. In {@linkplain AnyPathFilters} the scan is a method of its own, which HotSpot leaves as a call, so
 * that less than half of the code ends up in the loop of the filter.
 */
public class SingleMethodAnyPathFilters {

	private final AnyPathFilters filters;

	public SingleMethodAnyPathFilters(AnyPathFilters filters) {
		this.filters = filters;
	}

	public FilterType matchPath(final byte[] chars, int start, int end) {
		int length = end - start;
		if(length <= 0) {
			return null;
		}
		// most keys match no filter: an unescaped first byte must be the first of the filter's name,
		// both for an exact and for an encoded match
		if(chars[start] != '\\' && !filters.firstBytes[chars[start] & 0xFF]) {
			return null;
		}
		if(length < filters.exactFiltersBytes.length) {
			AnyPathFilter[][] lengthBucket = filters.exactFiltersBytes[length];
			if(lengthBucket != null) {
				AnyPathFilter[] candidates = lengthBucket[chars[start] & 0xFF];
				if(candidates != null) {
					FilterType type = unencodedMatchBytes(candidates, chars, start);
					if(type != null) {
						return type;
					}
				}
			}
		}

		// check for encoded key (rare: JSON field names with Unicode escapes);
		// a backslash further in than the longest filter's name can not be part of a match
		int encodedEnd = Math.min(end, start + filters.encodingFiltersBytes.length);
		for(int i = start; i < encodedEnd; i++) {
			if(chars[i] == '\\') {
				int readLength = i - start;
				for(AnyPathFilter filter : filters.encodingFiltersBytes[readLength]) {
					if(AbstractMultiPathJsonFilter.matchesEncoded(chars, start, end, filter.pathBytes)) {
						return filter.getFilterType();
					}
				}
			}
		}

		return null;
	}

	public FilterType matchPath(final char[] chars, int start, int end) {
		int length = end - start;
		if(length <= 0) {
			return null;
		}
		// most keys match no filter: an unescaped first character must be the first of the filter's name,
		// both for an exact and for an encoded match
		if(chars[start] != '\\' && !filters.firstChars[chars[start] & 0xFF]) {
			return null;
		}
		if(length < filters.exactFiltersChars.length) {
			AnyPathFilter[][] lengthBucket = filters.exactFiltersChars[length];
			if(lengthBucket != null) {
				AnyPathFilter[] candidates = lengthBucket[chars[start] & 0xFF];
				if(candidates != null) {
					FilterType type = unencodedMatchChars(candidates, chars, start);
					if(type != null) {
						return type;
					}
				}
			}
		}

		// check for encoded key (rare: JSON field names with Unicode escapes);
		// a backslash further in than the longest filter's name can not be part of a match
		int encodedEnd = Math.min(end, start + filters.encodingFiltersChars.length);
		for(int i = start; i < encodedEnd; i++) {
			if(chars[i] == '\\') {
				int readLength = i - start;
				for(AnyPathFilter filter : filters.encodingFiltersChars[readLength]) {
					if(AbstractMultiPathJsonFilter.matchesEncoded(chars, start, end, filter.pathChars)) {
						return filter.getFilterType();
					}
				}
			}
		}

		return null;
	}

	private static FilterType unencodedMatchBytes(AnyPathFilter[] candidates, final byte[] chars, int start) {
		main:
		for(int i = 0; i < candidates.length; i++) {
			byte[] pathBytes = candidates[i].pathBytes;
			for(int k = 0; k < pathBytes.length; k++) {
				if(pathBytes[k] != chars[start + k]) {
					continue main;
				}
			}
			return candidates[i].filterType;
		}
		return null;
	}

	private static FilterType unencodedMatchChars(AnyPathFilter[] candidates, final char[] chars, int start) {
		main:
		for(int i = 0; i < candidates.length; i++) {
			char[] pathChars = candidates[i].pathChars;
			for(int k = 0; k < pathChars.length; k++) {
				if(pathChars[k] != chars[start + k]) {
					continue main;
				}
			}
			return candidates[i].filterType;
		}
		return null;
	}

}
