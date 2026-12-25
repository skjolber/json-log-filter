package com.github.skjolber.jsonfilter.core.util;

import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;

/**
 * Writes a document which is filtered already, and was cut after that: the output takes the place of the whole
 * document. The metrics are those of the ranges which the document was filtered with, up to where it was cut.
 */

public class ByteArrayRangesCutFilter extends ByteArrayRangesFilter {

	protected final ByteArrayRangesFilter filtered;
	protected final int limit;

	/**
	 * @param offset input offset
	 * @param length input length
	 * @param filtered the ranges which the document was filtered with
	 * @param output the filtered document, after it was cut
	 * @param limit the number of bytes which the output and the filtered document start with in common
	 */

	public ByteArrayRangesCutFilter(int offset, int length, ByteArrayRangesFilter filtered, byte[] output, int limit) {
		// the output is written as a single replacement of the whole document
		super(1, length, output, filtered.anonymizeMessage, filtered.truncateMessage);
		addPrune(offset, offset + length);

		this.filtered = filtered;
		this.limit = limit;
	}

	@Override
	public void filter(final byte[] chars, int offset, int length, final ResizableByteArrayOutputStream buffer, JsonFilterMetrics metrics) {
		filter(chars, offset, length, buffer);

		if(metrics != null) {
			metrics.onInput(length);
			filtered.recordMetrics(offset, length, limit, metrics);
			metrics.onOutput(pruneMessage.length);
		}
	}
}
