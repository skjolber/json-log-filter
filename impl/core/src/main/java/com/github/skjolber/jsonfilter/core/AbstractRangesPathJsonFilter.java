package com.github.skjolber.jsonfilter.core;

import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.AbstractMultiPathJsonFilter;
import com.github.skjolber.jsonfilter.core.util.ByteArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.ByteArrayRangesSizeFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayRangesFilter;
import com.github.skjolber.jsonfilter.core.util.CharArrayRangesSizeFilter;

public abstract class AbstractRangesPathJsonFilter extends AbstractMultiPathJsonFilter {

	public AbstractRangesPathJsonFilter(int maxStringLength, int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes, String pruneMessage, String anonymizeMessage,
			String truncateMessage) {
		super(maxStringLength, maxSize, maxPathMatches, anonymizes, prunes, pruneMessage, anonymizeMessage, truncateMessage);
	}

	public boolean process(final char[] chars, int offset, int length, final StringBuilder buffer) {
		// a document which is not an object or array is rare, and handled separately
		CharArrayRangesFilter copy = isNonStructural(chars, offset, length) ? nonStructuralRanges(chars, offset, length) : ranges(chars, offset, length);
		if(copy == null || copy.isBeyond(offset + length)) {
			return false;
		}
		
		buffer.ensureCapacity(buffer.length() + copy.getMaxOutputLength()); 

		copy.filter(chars, offset, length, buffer);
		
		return true;
	}
	
	protected abstract CharArrayRangesFilter ranges(final char[] chars, int offset, int length);

	@Override
	public String process(String jsonString) {
		char[] chars = jsonString.toCharArray();

		// a document which is not an object or array is rare, and handled separately
		CharArrayRangesFilter copy = isNonStructural(chars, 0, chars.length) ? nonStructuralRanges(chars, 0, chars.length) : ranges(chars, 0, chars.length);
		if(copy == null) {
			return null;
		}

		if(copy.isEmpty()) {
			// nothing to filter, as for most documents: the output is the input
			return jsonString;
		}

		StringBuilder output = new StringBuilder(getInitialCapacity(chars, 0, chars.length));
		output.ensureCapacity(copy.getMaxOutputLength());

		copy.filter(chars, 0, chars.length, output);

		return output.toString();
	}

	@Override
	public byte[] process(byte[] chars, int offset, int length) {
		// a document which is not an object or array is rare, and handled separately
		ByteArrayRangesFilter copy = isNonStructural(chars, offset, length) ? nonStructuralRanges(chars, offset, length) : ranges(chars, offset, length);
		if(copy == null || copy.isBeyond(offset + length)) {
			return null;
		}

		// write into an array of the exact output length, so that it can be returned without a copy
		ResizableByteArrayOutputStream output = new ResizableByteArrayOutputStream(copy.getOutputLength(length));

		copy.filter(chars, offset, length, output);

		byte[] buffer = output.getBuffer();
		if(output.size() == buffer.length) {
			return buffer;
		}
		return output.toByteArray();
	}

	@Override
	public String process(String jsonString, JsonFilterMetrics metrics) {
		char[] chars = jsonString.toCharArray();

		// a document which is not an object or array is rare, and handled separately
		CharArrayRangesFilter copy = isNonStructural(chars, 0, chars.length) ? nonStructuralRanges(chars, 0, chars.length) : ranges(chars, 0, chars.length);
		if(copy == null) {
			return null;
		}

		if(copy.isEmpty()) {
			// nothing to filter, as for most documents: the output is the input
			if(metrics != null) {
				metrics.onInput(chars.length);
				metrics.onOutput(chars.length);
			}
			return jsonString;
		}

		StringBuilder output = new StringBuilder(getInitialCapacity(chars, 0, chars.length));
		output.ensureCapacity(copy.getMaxOutputLength());

		copy.filter(chars, 0, chars.length, output, metrics);

		return output.toString();
	}

	@Override
	public byte[] process(byte[] chars, int offset, int length, JsonFilterMetrics metrics) {
		// a document which is not an object or array is rare, and handled separately
		ByteArrayRangesFilter copy = isNonStructural(chars, offset, length) ? nonStructuralRanges(chars, offset, length) : ranges(chars, offset, length);
		if(copy == null || copy.isBeyond(offset + length)) {
			return null;
		}

		// write into an array of the exact output length, so that it can be returned without a copy
		ResizableByteArrayOutputStream output = new ResizableByteArrayOutputStream(copy.getOutputLength(length));

		copy.filter(chars, offset, length, output, metrics);

		byte[] buffer = output.getBuffer();
		if(output.size() == buffer.length) {
			return buffer;
		}
		return output.toByteArray();
	}

	public boolean process(final byte[] chars, int offset, int length, final ResizableByteArrayOutputStream buffer) {
		// a document which is not an object or array is rare, and handled separately
		ByteArrayRangesFilter copy = isNonStructural(chars, offset, length) ? nonStructuralRanges(chars, offset, length) : ranges(chars, offset, length);
		if(copy == null || copy.isBeyond(offset + length)) {
			return false;
		}
		
		buffer.ensureCapacity(buffer.size() + copy.getOutputLength(length));
		copy.filter(chars, offset, length, buffer);
		
		return true;
	}
	
	
	public boolean process(final byte[] chars, int offset, int length, final ResizableByteArrayOutputStream buffer, JsonFilterMetrics metrics) {
		// a document which is not an object or array is rare, and handled separately
		ByteArrayRangesFilter copy = isNonStructural(chars, offset, length) ? nonStructuralRanges(chars, offset, length) : ranges(chars, offset, length);
		if(copy == null || copy.isBeyond(offset + length)) {
			return false;
		}
		
		buffer.ensureCapacity(buffer.size() + copy.getOutputLength(length));
		copy.filter(chars, offset, length, buffer, metrics);
		
		return true;
	}
	
	public boolean process(final char[] chars, int offset, int length, final StringBuilder buffer, JsonFilterMetrics metrics) {
		// a document which is not an object or array is rare, and handled separately
		CharArrayRangesFilter copy = isNonStructural(chars, offset, length) ? nonStructuralRanges(chars, offset, length) : ranges(chars, offset, length);
		if(copy == null || copy.isBeyond(offset + length)) {
			return false;
		}
		
		buffer.ensureCapacity(buffer.length() + copy.getMaxOutputLength()); 

		copy.filter(chars, offset, length, buffer, metrics);
		
		return true;
	}
	
	protected abstract ByteArrayRangesFilter ranges(final byte[] chars, int offset, int length);

	/**
	 * Cut a document which is larger than the max size once it is filtered, as prune and anonymize messages can be
	 * longer than the values they replace. The document is not filtered again: it is written, and what is written
	 * is cut from the end with {@link MaxSizeFromEndJsonFilter}.
	 *
	 * @param chars input
	 * @param offset input offset
	 * @param length input length
	 * @param filter ranges for the whole document
	 * @param maxSizeFromEndJsonFilter filter which cuts what is written
	 * @return ranges which replace the whole document with the cut document, or null if the document could not be cut
	 */

	CharArrayRangesFilter rangesMaxSizeFromEnd(final char[] chars, int offset, int length, CharArrayRangesFilter filter, MaxSizeFromEndJsonFilter maxSizeFromEndJsonFilter) {
		if(filter.isBeyond(offset + length)) {
			return null;
		}
		StringBuilder buffer = new StringBuilder(filter.getMaxOutputLength());
		filter.filter(chars, offset, length, buffer);
		char[] filtered = new char[buffer.length()];
		buffer.getChars(0, filtered.length, filtered, 0);

		buffer.setLength(0);
		if(!maxSizeFromEndJsonFilter.process(filtered, 0, filtered.length, buffer)) {
			return null;
		}
		char[] output = new char[buffer.length()];
		buffer.getChars(0, output.length, output, 0);

		// the output is written as a single replacement of the whole document
		CharArrayRangesFilter result = new CharArrayRangesFilter(1, length, output, anonymizeJsonValue, truncateStringValue);
		result.addPrune(offset, offset + length);
		return result;
	}

	/**
	 * Cut a document which is larger than the max size once it is filtered, as prune and anonymize messages can be
	 * longer than the values they replace. The document is not filtered again: it is written, and what is written
	 * is cut from the end with {@link MaxSizeFromEndJsonFilter}.
	 *
	 * @param chars input
	 * @param offset input offset
	 * @param length input length
	 * @param filter ranges for the whole document
	 * @param maxSizeFromEndJsonFilter filter which cuts what is written
	 * @return ranges which replace the whole document with the cut document, or null if the document could not be cut
	 */

	ByteArrayRangesFilter rangesMaxSizeFromEnd(final byte[] chars, int offset, int length, ByteArrayRangesFilter filter, MaxSizeFromEndJsonFilter maxSizeFromEndJsonFilter) {
		if(filter.isBeyond(offset + length)) {
			return null;
		}
		ResizableByteArrayOutputStream buffer = new ResizableByteArrayOutputStream(filter.getOutputLength(length));
		filter.filter(chars, offset, length, buffer);
		byte[] filtered = buffer.toByteArray();

		buffer.reset();
		if(!maxSizeFromEndJsonFilter.process(filtered, 0, filtered.length, buffer)) {
			return null;
		}
		byte[] output = buffer.toByteArray();

		// the output is written as a single replacement of the whole document
		ByteArrayRangesFilter result = new ByteArrayRangesFilter(1, length, output, anonymizeJsonValueAsBytes, truncateStringValueAsBytes);
		result.addPrune(offset, offset + length);
		return result;
	}

	protected CharArrayRangesFilter nonStructuralRanges(final char[] chars, int offset, int length) {
		try {
			return CharArrayRangesFilter.addNonStructural(chars, offset, length, maxStringLength, false, getCharArrayRangesFilter(-1, length));
		} catch(Exception e) {
			return null;
		}
	}

	protected ByteArrayRangesFilter nonStructuralRanges(final byte[] chars, int offset, int length) {
		try {
			return ByteArrayRangesFilter.addNonStructural(chars, offset, length, maxStringLength, false, getByteArrayRangesFilter(-1, length));
		} catch(Exception e) {
			return null;
		}
	}

	protected CharArrayRangesFilter getCharArrayRangesFilter(int length) {
		return getCharArrayRangesFilter(-1, length);
	}

	protected CharArrayRangesFilter getCharArrayRangesFilter(int capacity, int length) {
		return new CharArrayRangesFilter(capacity, length, pruneJsonValue, anonymizeJsonValue, truncateStringValue);
	}

	protected CharArrayRangesSizeFilter getCharArrayRangesBracketFilter(int capacity, int length) {
		return new CharArrayRangesSizeFilter(capacity, length, pruneJsonValue, anonymizeJsonValue, truncateStringValue);
	}

	protected ByteArrayRangesSizeFilter getByteArrayRangesBracketFilter(int capacity, int length) {
		return new ByteArrayRangesSizeFilter(capacity, length, pruneJsonValueAsBytes, anonymizeJsonValueAsBytes, truncateStringValueAsBytes);
	}

	protected ByteArrayRangesFilter getByteArrayRangesFilter(int length) {
		return getByteArrayRangesFilter(-1, length);
	}
	
	protected ByteArrayRangesFilter getByteArrayRangesFilter(int capacity, int length) {
		return new ByteArrayRangesFilter(capacity, length, pruneJsonValueAsBytes, anonymizeJsonValueAsBytes, truncateStringValueAsBytes);
	}
	
}
