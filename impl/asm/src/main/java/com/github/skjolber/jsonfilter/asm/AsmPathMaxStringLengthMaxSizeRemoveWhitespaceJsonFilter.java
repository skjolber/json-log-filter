package com.github.skjolber.jsonfilter.asm;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.util.concurrent.atomic.AtomicLong;

import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.core.util.ByteArrayWhitespaceSizeFilter;
import com.github.skjolber.jsonfilter.core.ws.PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;

/**
 * {@link PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter} with the byte[] max size pass,
 * {@link #processMaxSize(byte[], int, int, int, ResizableByteArrayOutputStream, int, ByteArrayWhitespaceSizeFilter, JsonFilterMetrics)},
 * in x86-64 assembly (src/main/asm/jsonlogfilter.S).
 * <br>
 * Everything else is inherited: char[] input, documents which fit within the max size, and documents which
 * are not an object or array. The assembly leaves rare cases to the Java code (see {@link #getFallbacks()}).
 * Without the native library, for example on another platform, this filter is the Java filter.
 */

public class AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter extends PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter {

	// state, see ST_ in jsonlogfilter.S
	private static final int ST_OFFSET = 0;
	private static final int ST_R = 1;
	private static final int ST_L = 2;
	private static final int ST_F = 3;
	private static final int ST_M = 4;
	private static final int ST_SM = 5;
	private static final int ST_BL = 6;
	private static final int ST_LV = 7;
	private static final int ST_PM = 8;
	private static final int ST_OS = 9;
	private static final int ST_PRUNES = 10;
	private static final int ST_ANONS = 11;
	private static final int ST_MSLC = 12;
	private static final int ST_RESULT = 13;
	private static final int ST_SIZE = 16;

	private static final int STATUS_OK = 0;
	private static final int STATUS_NEED_CAPACITY = -2;

	private static final int MAX_ATTEMPTS = 8;

	private static final AtomicLong FALLBACKS = new AtomicLong();

	/** Native settings, or null if the native library or the settings are not supported. */
	private final MemorySegment config;

	public AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(int maxStringLength, int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes, String pruneMessage,
			String anonymizeMessage, String truncateMessage) {
		super(maxStringLength, maxSize, maxPathMatches, anonymizes, prunes, pruneMessage, anonymizeMessage, truncateMessage);
		this.config = createConfig();
	}

	public AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(int maxStringLength, int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes) {
		this(maxStringLength, maxSize, maxPathMatches, anonymizes, prunes, FILTER_PRUNE_MESSAGE_JSON, FILTER_ANONYMIZE_JSON, FILTER_TRUNCATE_MESSAGE);
	}

	private MemorySegment createConfig() {
		if(!NativeLibrary.isAvailable()) {
			return null;
		}
		try {
			return NativeConfig.create(maxStringLength, pruneJsonValueAsBytes, anonymizeJsonValueAsBytes, truncateStringValueAsBytes, pathItem, anyPathFilters);
		} catch(Exception e) {
			// for example a path item this code does not know
			return null;
		}
	}

	public boolean isNative() {
		return config != null;
	}

	/**
	 * @return number of documents for which the assembly code left the max size pass to the Java code, in this JVM
	 */

	public static long getFallbacks() {
		return FALLBACKS.get();
	}

	@Override
	protected int processMaxSize(byte[] chars, int offset, int maxReadLimit, int level, ResizableByteArrayOutputStream stream, int pathMatches,
			ByteArrayWhitespaceSizeFilter filter, JsonFilterMetrics metrics) throws IOException {
		MemorySegment config = this.config;
		if(config != null) {
			int start = stream.size();

			int[] state = new int[ST_SIZE];
			state[ST_OFFSET] = offset;
			state[ST_R] = maxReadLimit;
			state[ST_L] = filter.getMaxSizeLimit();
			state[ST_F] = filter.getFlushOffset();
			state[ST_M] = filter.getMark();
			state[ST_SM] = filter.getWrittenMark();
			state[ST_BL] = filter.getLevel();
			state[ST_LV] = level;
			state[ST_PM] = pathMatches;
			state[ST_OS] = start;

			// the output is at most about the max size, unless the messages are long
			stream.ensureCapacity(start + Math.min(Math.max(maxReadLimit - offset, 0), maxSize) + 64);

			int status;
			int attempts = 0;
			do {
				byte[] buffer = stream.getBuffer();
				try {
					status = (int)NativeLibrary.PROCESS_MAX_SIZE.invokeExact(config, MemorySegment.ofArray(chars), (long)chars.length, MemorySegment.ofArray(buffer),
							(long)buffer.length, MemorySegment.ofArray(state));
				} catch(Throwable e) {
					break;
				}
				if(status == STATUS_OK) {
					stream.setSize(state[ST_OS]);
					if(metrics != null) {
						if(state[ST_PRUNES] > 0) {
							metrics.onPrune(state[ST_PRUNES]);
						}
						if(state[ST_ANONS] > 0) {
							metrics.onAnonymize(state[ST_ANONS]);
						}
						if(state[ST_MSLC] > 0) {
							metrics.onMaxStringLength(state[ST_MSLC]);
						}
					}
					return state[ST_RESULT];
				}
				if(status != STATUS_NEED_CAPACITY) {
					break;
				}
				stream.ensureCapacity(buffer.length * 2 + 64);
			} while(++attempts < MAX_ATTEMPTS);

			FALLBACKS.incrementAndGet();
			// the native code does not modify the filter, so the Java code starts from the same state
			stream.setSize(start);
		}
		return super.processMaxSize(chars, offset, maxReadLimit, level, stream, pathMatches, filter, metrics);
	}

}
