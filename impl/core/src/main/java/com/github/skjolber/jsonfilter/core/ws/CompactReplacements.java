package com.github.skjolber.jsonfilter.core.ws;

import java.util.Arrays;
import java.util.function.IntSupplier;

import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.core.MaxSizeFromEndJsonFilter;

/**
 * The compacting path filter reports each replacement just after writing it.
 * Keep the end positions for metrics and for skipping whole JSON object or
 * array replacements. Scalar replacements without metrics need no tracking.
 */
final class CompactReplacements implements JsonFilterMetrics, MaxSizeFromEndJsonFilter.Replacements {

	private static final int PRUNE = 0;
	private static final int ANONYMIZE = 1;
	private static final int TRUNCATE = 2;

	private final IntSupplier position;
	private final int pruneLength;
	private final int anonymizeLength;
	private int[] events;
	private int size;

	CompactReplacements(IntSupplier position, int pruneLength, int anonymizeLength) {
		this.position = position;
		this.pruneLength = pruneLength;
		this.anonymizeLength = anonymizeLength;
	}

	@Override
	public int lastReplacementEnd() {
		if(size == 0) {
			return -1;
		}
		return events[size - 3];
	}

	@Override
	public int discardLastReplacement() {
		size -= 3;
		int end = events[size];
		switch(events[size + 1]) {
			case PRUNE:
				return end - pruneLength;
			case ANONYMIZE:
				return end - anonymizeLength;
			default:
				// A truncated string still has its original prefix. Skip it as a quoted value.
				return end;
		}
	}

	private void record(int type, int count) {
		if(events == null) {
			events = new int[12];
		} else if(size == events.length) {
			events = Arrays.copyOf(events, size * 2);
		}
		events[size++] = position.getAsInt();
		events[size++] = type;
		events[size++] = count;
	}

	@Override
	public void onPrune(int count) {
		record(PRUNE, count);
	}

	@Override
	public void onAnonymize(int count) {
		record(ANONYMIZE, count);
	}

	@Override
	public void onMaxStringLength(int count) {
		record(TRUNCATE, count);
	}

	// Document sizes are reported once, after trimming.
	@Override
	public void onInput(int inputSize) {
	}

	@Override
	public void onOutput(int outputSize) {
	}

	@Override
	public void onMaxSize(int count) {
	}

	void report(JsonFilterMetrics metrics, int inputSize, int untrimmedSize, int outputSize) {
		for(int i = 0; i < size; i += 3) {
			int count = events[i + 2];
			switch(events[i + 1]) {
				case PRUNE:
					metrics.onPrune(count);
					break;
				case ANONYMIZE:
					metrics.onAnonymize(count);
					break;
				case TRUNCATE:
					metrics.onMaxStringLength(count);
					break;
			}
		}
		metrics.onInput(inputSize);
		if(untrimmedSize > outputSize) {
			metrics.onMaxSize(untrimmedSize - outputSize);
		}
		metrics.onOutput(outputSize);
	}
}
