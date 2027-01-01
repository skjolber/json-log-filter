package com.github.skjolber.jsonfilter.core.util;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.AbstractRangesFilter;

public class ByteArrayRangesFilter extends AbstractRangesFilter {

	private static final boolean[] HEX = new boolean[256];
	
	static {
		for (int i = 0; i < 256; i++) {
			HEX[i] = (i >= '0' && i <= '9') || 
								 (i >= 'A' && i <= 'F') || 
								 (i >= 'a' && i <= 'f');
		}
	}

	public static boolean isHex(byte b) {
		return HEX[b & 0xFF];
	}

	private static final boolean[] HIGH_SURROGATE_SECOND_HEX = new boolean[256];

	static {
		for (int i = 0; i < 256; i++) {
			HIGH_SURROGATE_SECOND_HEX[i] = (i >= '8' && i <= '9') ||
								 (i >= 'A' && i <= 'B') ||
								 (i >= 'a' && i <= 'b');
		}
	}

	/**
	 * Check whether a byte can be the second hex digit of an escaped high surrogate.
	 * High surrogates are U+D800 to U+DBFF, escaped in JSON as \ uD800 to \ uDBFF (without the space):
	 * the first hex digit is D, and the second is 8, 9, A or B, in upper or lower case.
	 *
	 * @param b byte to check
	 * @return true if 8, 9, A, B, a or b
	 */

	public static boolean isHighSurrogateSecondHex(byte b) {
		return HIGH_SURROGATE_SECOND_HEX[b & 0xFF];
	}

	// Word-at-a-time quote scanning: reads 8 bytes as a long (little-endian) and
	// uses the Hacker's Delight has-zero-byte trick to detect '"' (0x22) in bulk.
	private static final VarHandle LONG_LE = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
	private static final long QUOTE_MASK     = 0x2222222222222222L; // '"' (0x22) repeated 8×
	private static final long MAGIC1         = 0x0101010101010101L;
	// ~(x | MAGIC3) is ~x & MAGIC2 with one constant and one operation less (andn)
	private static final long MAGIC3         = 0x7F7F7F7F7F7F7F7FL;

	protected static final byte[] DEFAULT_FILTER_PRUNE_MESSAGE_CHARS = FILTER_PRUNE_MESSAGE_JSON.getBytes(StandardCharsets.UTF_8);
	protected static final byte[] DEFAULT_FILTER_ANONYMIZE_MESSAGE_CHARS = FILTER_ANONYMIZE_MESSAGE.getBytes(StandardCharsets.UTF_8);
	protected static final byte[] DEFAULT_FILTER_TRUNCATE_MESSAGE_CHARS = FILTER_TRUNCATE_MESSAGE.getBytes(StandardCharsets.UTF_8);

	protected static final byte[] DigitTens = {
		'0', '0', '0', '0', '0', '0', '0', '0', '0', '0',
		'1', '1', '1', '1', '1', '1', '1', '1', '1', '1',
		'2', '2', '2', '2', '2', '2', '2', '2', '2', '2',
		'3', '3', '3', '3', '3', '3', '3', '3', '3', '3',
		'4', '4', '4', '4', '4', '4', '4', '4', '4', '4',
		'5', '5', '5', '5', '5', '5', '5', '5', '5', '5',
		'6', '6', '6', '6', '6', '6', '6', '6', '6', '6',
		'7', '7', '7', '7', '7', '7', '7', '7', '7', '7',
		'8', '8', '8', '8', '8', '8', '8', '8', '8', '8',
		'9', '9', '9', '9', '9', '9', '9', '9', '9', '9',
		} ;

	protected static final byte[] DigitOnes = {
		'0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
		'0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
		'0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
		'0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
		'0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
		'0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
		'0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
		'0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
		'0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
		'0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
		};

	/**
	 * Places characters representing the integer i into the
	 * character array buf. The characters are placed into
	 * the buffer backwards starting with the least significant
	 * digit at the specified index (exclusive), and working
	 * backwards from there.
	 *
	 * @implNote This method converts positive inputs into negative
	 * values, to cover the Integer.MIN_VALUE case. Converting otherwise
	 * (negative to positive) will expose -Integer.MIN_VALUE that overflows
	 * integer.
	 *
	 * @param i	 value to convert
	 * @param index next index, after the least significant digit
	 * @param buf   target buffer, Latin1-encoded
	 * @return index of the most significant digit or minus sign, if present
	 */
	static int getChars(int i, int index, byte[] buf) {
		int q, r;
		int charPos = index;

		boolean negative = i < 0;
		if (!negative) {
			i = -i;
		}

		// Generate two digits per iteration
		while (i <= -100) {
			q = i / 100;
			r = (q * 100) - i;
			i = q;
			buf[--charPos] = DigitOnes[r];
			buf[--charPos] = DigitTens[r];
		}

		// We know there are at most two digits left at this point.
		q = i / 10;
		r = (q * 10) - i;
		buf[--charPos] = (byte)('0' + r);

		// Whatever left is the remaining digit.
		if (q < 0) {
			buf[--charPos] = (byte)('0' - q);
		}

		if (negative) {
			buf[--charPos] = (byte)'-';
		}
		return charPos;
	}
	
	protected final byte[] pruneMessage;
	protected final byte[] anonymizeMessage;
	protected final byte[] truncateMessage;
	
	protected final byte[] digit = new byte[11];

	public ByteArrayRangesFilter(int initialCapacity, int length) {
		this(initialCapacity, length, DEFAULT_FILTER_PRUNE_MESSAGE_CHARS, DEFAULT_FILTER_ANONYMIZE_MESSAGE_CHARS, DEFAULT_FILTER_TRUNCATE_MESSAGE_CHARS);
	}

	public ByteArrayRangesFilter(int initialCapacity, int length, byte[] pruneMessage, byte[] anonymizeMessage, byte[] truncateMessage) {
		super(initialCapacity, length);
		this.pruneMessage = pruneMessage;
		this.anonymizeMessage = anonymizeMessage;
		this.truncateMessage = truncateMessage;
	}

	/**
	 * Length of the output of {@link #filter(byte[], int, int, ResizableByteArrayOutputStream)}, so that the output
	 * can be written into an array of the exact size.
	 *
	 * @param length input length
	 * @return output length
	 */

	public int getOutputLength(int length) {
		int outputLength = length + getCloseStructureLength();

		int filterIndex = this.filterIndex;
		int[] filter = this.filter;

		for(int i = 0; i < filterIndex; i += 3) {
			outputLength -= filter[i + 1] - filter[i];

			int type = filter[i + 2];
			if(type == FILTER_ANON) {
				outputLength += anonymizeMessage.length;
			} else if(type == FILTER_PRUNE) {
				outputLength += pruneMessage.length;
			} else if(type != FILTER_DELETE) {
				outputLength += truncateMessage.length + lengthToDigits(-type);
			}
		}
		return outputLength;
	}

	/**
	 * Number of bytes {@link #closeStructure(ResizableByteArrayOutputStream)} writes. None by default.
	 *
	 * @return number of bytes
	 */

	protected int getCloseStructureLength() {
		return 0;
	}

	/**
	 * Close open objects and arrays after the filtered content. Does nothing by default.
	 *
	 * @param buffer output
	 */

	public void closeStructure(final ResizableByteArrayOutputStream buffer) {
	}

	public void filter(final byte[] chars, int offset, int length, final ResizableByteArrayOutputStream buffer, JsonFilterMetrics metrics) {
		
		if(metrics != null) {
			metrics.onInput(length);
		}

		length += offset;
		
		int bufferSize = buffer.size();

		for(int i = 0; i < filterIndex; i += 3) {
			
			if(filter[i+2] == FILTER_ANON) {
				buffer.write(chars, offset, filter[i] - offset);
				buffer.write(anonymizeMessage, 0, anonymizeMessage.length);
				
				if(metrics != null) {
					metrics.onAnonymize(1);
				}
			} else if(filter[i+2] == FILTER_PRUNE) {
				buffer.write(chars, offset, filter[i] - offset);
				buffer.write(pruneMessage, 0, pruneMessage.length);
				
				if(metrics != null) {
					metrics.onPrune(1);
				}
			} else if(filter[i+2] == FILTER_DELETE) {
				buffer.write(chars, offset, filter[i] - offset);
				if(metrics != null) {
					metrics.onMaxSize(filter[i + 1] - filter[i]);
				}
			} else {
				buffer.write(chars, offset, filter[i] - offset);
				buffer.write(truncateMessage, 0, truncateMessage.length);
				writeInt(buffer, -filter[i+2]);
				
				if(metrics != null) {
					metrics.onMaxStringLength(1);
				}
			}
			offset = filter[i + 1];
		}
		
		if(offset < length) {
			buffer.write(chars, offset, length - offset);
		}
		
		closeStructure(buffer);
		
		if(metrics != null) {
			metrics.onOutput(buffer.size() - bufferSize);
		}
	}

	public void filter(final byte[] chars, int offset, int length, final ResizableByteArrayOutputStream buffer) {
		length += offset;
		
		int filterIndex = this.filterIndex;
		int[] filter = this.filter;
		
		for(int i = 0; i < filterIndex; i += 3) {
			
			if(filter[i+2] == FILTER_ANON) {
				buffer.write(chars, offset, filter[i] - offset);
				buffer.write(anonymizeMessage, 0, anonymizeMessage.length);
			} else if(filter[i+2] == FILTER_PRUNE) {
				buffer.write(chars, offset, filter[i] - offset);
				buffer.write(pruneMessage, 0, pruneMessage.length);
			} else if(filter[i+2] == FILTER_DELETE) {
				buffer.write(chars, offset, filter[i] - offset);
			} else {
				buffer.write(chars, offset, filter[i] - offset);
				buffer.write(truncateMessage, 0, truncateMessage.length);
				writeInt(buffer, -filter[i+2]);
			}
			offset = filter[i + 1];
		}
		
		if(offset < length) {
			buffer.write(chars, offset, length - offset);
		}
		
		closeStructure(buffer);
	}
	
	public boolean addMaxLength(byte[] chars, int start, int end, int length) {
		// account for code points and escaping
		if(length < 0) {
			throw new IllegalArgumentException("Negative length " + length);
		}
		
		int alignedStart = getStringAlignment(chars, start);
		
		length += start - alignedStart;
		
		// if truncate message + digits is smaller than the actual payload, trim it.
		int remove = end - alignedStart - truncateMessage.length - lengthToDigits(length); // max integer
		if(remove > 0) {
			super.addMaxLength(alignedStart, end, length);
			
			this.removedLength += remove;
			
			return true;
		}
		return false;
	}

	
	
	/**
	 * Do not split an escaped surrogate pair, i.e. \ uD83D\ uDE00 (without the spaces). If the cut comes
	 * right after an escaped high surrogate (\ uD800 to \ uDBFF), the low surrogate which follows is
	 * removed, leaving the high surrogate on its own, which is not a valid character. So move the cut to
	 * before the high surrogate, unless its backslash is itself escaped, i.e. part of an even number of backslashes.
	 * <br>
	 * The caller has already checked for a backslash six chars before the cut.
	 *
	 * @param chars input
	 * @param start index of the first char to remove
	 * @return index of the first char to remove, before the high surrogate if necessary
	 */

	private static int alignEscapedSurrogatePair(byte[] chars, int start) {
		if(chars[start - 5] == 'u' && (chars[start - 4] == 'D' || chars[start - 4] == 'd')) {
			if(isHighSurrogateSecondHex(chars[start - 3]) && isHex(chars[start - 2]) && isHex(chars[start - 1])) {
				int slashCount = 7;
				// is the unicode encoded with an odd number of slashes?
				while(chars[start - slashCount] == '\\') {
					slashCount++;
				}
				if(slashCount % 2 == 1) {
					return start - 6;
				}
			}
		}
		return start;
	}

	public static int getStringAlignment(byte[] chars, int start) {

		// account for 1-4 bytes UTF-8 encoding
		// i.e. backwards sync
		
		// check the last byte to be excluded
		// if it is not an ascii byte, then we're in the middle of a multi-byte
		// utf-8 character
		
		// byte 1 begins with bits 0xxx xxxx if single char per byte (ascii)
		if( (chars[start - 1] & 0x80) != 0) {
			// multi-byte character
			
			// check whether the whole character was included, and if not, 
			// exclude it
			
			// rewind to the first byte
			// bytes 2, 3 and 4 all start with bits 10xx xxxx
			// so and'ing with filter 1100 0000 should always result in 
			// bits 1000 0000
			// a character has at most three continuation bytes
			int index = start - 1;
			int minIndex = start > 4 ? start - 4 : 0;
			while(index > minIndex && (chars[index] & 0xC0) == 0x80) {
				index--;
			}

			// the first byte of a character starts with bits 11xx xxxx:
			//	  8421
			// 2: 110x xxxx
			// 3: 1110 xxxx
			// 4: 1111 0xxx
			// if there is none, the string is not valid UTF-8: keep the cut, so that it stays within the string
			if((chars[index] & 0xC0) == 0xC0) {
				int utfLength;
				if((chars[index] & 0xF0) == 0xF0) { // 4
					utfLength = 4;
				} else if((chars[index] & 0xE0) == 0xE0) { // 3
					utfLength = 3;
				} else { // 2
					utfLength = 2;
				}

				if(index + utfLength != start) {
					// not the whole character: remove it
					start = index;
				}
			}
		}
		
		// \ u
		// \ uX
		// \ uXX
		// \ uXXX
		//
		// where X is hex in upper or lower case
		
		// check for unicode encoding. That means the peek char must be a hex
		// not directly after a slash; b and f are hex, but \b and \f are single char escapes
		if(isHex(chars[start]) && chars[start - 1] != '\\') {
			// look back for the \ u over at most three hex digits. The look-back stops at anything else, such as
			// the opening quote of the string: also for a cut at its first character, and for a \ u without its
			// hex digits, which is not valid JSON
			int index = start - 1;
			int minIndex = start > 4 ? start - 4 : 0;
			while(index > minIndex && isHex(chars[index])) {
				index--;
			}
			if(chars[index] == 'u' && index > 0 && chars[index - 1] == '\\') {
				int slashCount = 1;
				// is the unicode encoded with an odd number of slashes?
				while(index - 1 - slashCount >= 0 && chars[index - 1 - slashCount] == '\\') {
					slashCount++;
				}
				if(slashCount % 2 == 1) {
					start = index - 1;
				}
			}
		} else {
			// not unicode encoded
			
			//  \r \n \\ or start of \\uXXXX
			// while loop because we could be looking at an arbitrary number of slashes, i.e.
			// for the usual escaped values, or if one wanted to write an unicode code as text
			if(chars[start - 1] == '\\') {
				int slashCount = 2;
				// is the unicode encoded with an odd number of slashes?
				while(chars[start - slashCount] == '\\') {
					slashCount++;
				}
				if(slashCount % 2 == 0) {
					start--;
				}
			}
		}
		
		// do not split an escaped surrogate pair, i.e. \ uD83D\ uDE00 (without the spaces):
		// if the cut is right after an escaped high surrogate (\ uD800 to \ uDBFF), remove it too.
		// The check is in a separate method, as it rarely applies, so that this method stays small.
		if(start > 6 && chars[start - 6] == '\\') {
			start = alignEscapedSurrogatePair(chars, start);
		}
		
		return start;
	}

	public void addAnon(int start, int end) {
		super.addAnon(start, end);
		
		this.removedLength += end - start - anonymizeMessage.length;
	}
	
	public void addPrune(int start, int end) {
		super.addPrune(start, end);
		
		this.removedLength += end - start - pruneMessage.length;
	}
	
	public void addDelete(int start, int end) {
		super.addDelete(start, end);
		
		this.removedLength += end - start;
	}
	
	public final void writeInt(ResizableByteArrayOutputStream out, int v) {
		writeInt(out, v, digit);
	}
	
	public static final void writeInt(ResizableByteArrayOutputStream out, int v, byte[] digit) {
		int chars = getChars(v, 11, digit);
		
		out.write(digit, chars, 11 - chars);
	}
	
	/**
	 * Skip an object.
	 *
	 * <p>The loop body holds the same {@code switch} three times. This is deliberate, and it is about the JIT
	 * compiler, not about the JSON:
	 * <ul>
	 * <li>HotSpot copies (inlines) a frequently called method into its caller only if the method is at most
	 * {@code FreqInlineSize} = 325 bytes of bytecode. With one {@code switch} this method is smaller than that, so
	 * it is inlined into the main loop of the path filters.</li>
	 * <li>Inlined, this loop is compiled as a part of that much larger loop, and the result is slower: 20 to 30 %
	 * for {@code byte[]} input in {@code FullPathJsonFilter}.</li>
	 * <li>With three copies the method is 362 bytes, so it is compiled on its own as a small, tight loop.</li>
	 * </ul>
	 * The copies do the same thing, so the result is the same as with a single {@code switch}.
	 *
	 * <p>Before changing this method, check its size with {@code javap -c -p} and measure with
	 * {@code CveSkippedSubtreeBenchmark}. Running with
	 * {@code -XX:CompileCommand=dontinline,*ArrayRangesFilter::skipObject} shows the speed without inlining.
	 *
	 * @param chars  input
	 * @param offset index of the start of the object
	 * @return index after the end of the object
	 */
	public static int skipObject(byte[] chars, int offset) {
		int level = 1;

		while(true) {
			// First of three identical copies of the switch; see the javadoc for why.
			// Every case but the default ends in continue, which starts the loop over at this copy.
			// Only a character which needs no handling (comma, colon, digit, square bracket, whitespace)
			// falls out of the default case and continues to the next copy.
			switch(chars[++offset]) {
				case '{' : {
					level++;
					continue;
				}
				case '}' : {
					level--;
					
					if(level == 0) {
						return offset + 1;
					}
					continue;
				}
				case '"' :
					offset = scanQuotedValue(chars, offset);
					continue;
				case 't': 
				case 'n': {
					offset += 3;
					continue;
				}
				case 'f': {
					offset += 4;
					continue;
				}					
				default :
					// a line feed is followed by indentation when pretty-printed: skip all of it in one step
					if(chars[offset] == '\n') {
						offset = ByteArrayWhitespaceFilter.skipWhitespace(chars, offset) - 1;
					}
			}
			// Second copy: the previous character needed no handling.
			switch(chars[++offset]) {
				case '{' : {
					level++;
					continue;
				}
				case '}' : {
					level--;
					
					if(level == 0) {
						return offset + 1;
					}
					continue;
				}
				case '"' :
					offset = scanQuotedValue(chars, offset);
					continue;
				case 't': 
				case 'n': {
					offset += 3;
					continue;
				}
				case 'f': {
					offset += 4;
					continue;
				}					
				default :
					if(chars[offset] == '\n') {
						offset = ByteArrayWhitespaceFilter.skipWhitespace(chars, offset) - 1;
					}
			}
			// Third copy. After this one the loop starts over at the first copy, whichever case was taken.
			switch(chars[++offset]) {
				case '{' : {
					level++;
					continue;
				}
				case '}' : {
					level--;
					
					if(level == 0) {
						return offset + 1;
					}
					continue;
				}
				case '"' :
					offset = scanQuotedValue(chars, offset);
					continue;
				case 't': 
				case 'n': {
					offset += 3;
					continue;
				}
				case 'f': {
					offset += 4;
					continue;
				}					
				default :
					if(chars[offset] == '\n') {
						offset = ByteArrayWhitespaceFilter.skipWhitespace(chars, offset) - 1;
					}
			}
		}
	}
	
	public static int skipArray(byte[] chars, int offset) {
		int level = 1;

		while(true) {
			switch(chars[++offset]) {
				case '[' : {
					level++;
					continue;
				}
				case ']' : {
					level--;
					
					if(level == 0) {
						return offset + 1;
					}
					continue;
				}
				case '"' :
					offset = scanQuotedValue(chars, offset);
					continue;
				case 't': 
				case 'n': {
					offset += 3;
					continue;
				}
				case 'f': {
					offset += 4;
					continue;
				}					
				default :
					if(chars[offset] == '\n') {
						offset = ByteArrayWhitespaceFilter.skipWhitespace(chars, offset) - 1;
					}
			}
		}
	}
	
	public static final int scanBeyondQuotedValue(final byte[] chars, int offset) {
		return scanQuotedValue(chars, offset) + 1;
	}

	/**
	 * Scan a quoted JSON string value, returning the index of the closing '"'.
	 *
	 * <p>Uses a word-at-a-time inner loop processing 16 bytes per iteration via
	 * two consecutive little-endian {@link java.lang.invoke.VarHandle} loads,
	 * combined with the Hacker's Delight has-zero-byte trick to detect
	 * {@code '"'} (0x22) in bulk; see <em>Hacker's Delight</em>, 2nd ed.,
	 * §6-1 "Find First 0-Byte". An 8-byte single-load tail and scalar tail
	 * handle the final {@literal <} 16 bytes.
	 *
	 * @param chars  the byte array containing the JSON being scanned
	 * @param offset the index of the opening {@code "} character
	 * @return the index of the matching closing {@code "} character
	 */
	public static final int scanQuotedValue(final byte[] chars, int offset) {
		int i = offset + 1;
		final int safeEnd16 = chars.length - 16;
		while (i <= safeEnd16) {
			long word1 = (long) LONG_LE.get(chars, i);
			long x1 = word1 ^ QUOTE_MASK;
			long y1 = (x1 - MAGIC1) & ~(x1 | MAGIC3);
			if (y1 != 0) {
				i += Long.numberOfTrailingZeros(y1) >>> 3;
				if (chars[i - 1] != '\\') return i;
				return scanEscapedValue(chars, i);
			}
			long word2 = (long) LONG_LE.get(chars, i + 8);
			long x2 = word2 ^ QUOTE_MASK;
			long y2 = (x2 - MAGIC1) & ~(x2 | MAGIC3);
			if (y2 != 0) {
				i += 8 + (Long.numberOfTrailingZeros(y2) >>> 3);
				if (chars[i - 1] != '\\') return i;
				return scanEscapedValue(chars, i);
			}
			i += 16;
		}
		// 8-byte tail
		final int safeEnd8 = chars.length - 8;
		while (i <= safeEnd8) {
			long word = (long) LONG_LE.get(chars, i);
			long x = word ^ QUOTE_MASK;
			long y = (x - MAGIC1) & ~(x | MAGIC3);
			if (y != 0) {
				i += Long.numberOfTrailingZeros(y) >>> 3;
				if (chars[i - 1] != '\\') return i;
				return scanEscapedValue(chars, i);
			}
			i += 8;
		}
		while (chars[i] != '"') i++;
		if (chars[i - 1] != '\\') {
			return i;
		}
		return scanEscapedValue(chars, i);
	}

	public static int scanEscapedValue(final byte[] chars, int offset) {
		while(true) {
			// is there an even number of slashes behind the last '"'?
			int slashOffset = offset - 2;
			while(chars[slashOffset] == '\\') {
				slashOffset--;
			}
			if((offset - slashOffset) % 2 == 1) {
				return offset;
			}
			// Advance past the escaped quote using 16-byte word-at-a-time scan
			int i = offset + 1;
			final int safeEnd16 = chars.length - 16;
			while (i <= safeEnd16) {
				long word1 = (long) LONG_LE.get(chars, i);
				long x1 = word1 ^ QUOTE_MASK;
				long y1 = (x1 - MAGIC1) & ~(x1 | MAGIC3);
				if (y1 != 0) {
					i += Long.numberOfTrailingZeros(y1) >>> 3;
					break;
				}
				long word2 = (long) LONG_LE.get(chars, i + 8);
				long x2 = word2 ^ QUOTE_MASK;
				long y2 = (x2 - MAGIC1) & ~(x2 | MAGIC3);
				if (y2 != 0) {
					i += 8 + (Long.numberOfTrailingZeros(y2) >>> 3);
					break;
				}
				i += 16;
			}
			final int safeEnd8 = chars.length - 8;
			while (i <= safeEnd8) {
				long word = (long) LONG_LE.get(chars, i);
				long x = word ^ QUOTE_MASK;
				long y = (x - MAGIC1) & ~(x | MAGIC3);
				if (y != 0) {
					i += Long.numberOfTrailingZeros(y) >>> 3;
					break;
				}
				i += 8;
			}
			while (chars[i] != '"') i++;
			offset = i;
			if (chars[offset - 1] != '\\') {
				return offset;
			}
		}
	}

	public static final int scanBeyondUnquotedValue(final byte[] chars, int offset) {
		while(true) {
			switch(chars[++offset]) {
			case ',':
			case '}':
			case ']': 
			case ' ': 
			case '\r': 
			case '\t': 
			case '\n': 
				return offset;
				default:
			}
		}
	}

	public static int skipObjectOrArray(byte[] chars, int offset) {
		int level = 1;

		while(true) {
			switch(chars[++offset]) {
				case '[' : 
				case '{' : {
					level++;
					continue;
				}
	
				case ']' : 
				case '}' : {
					level--;
					
					if(level == 0) {
						return offset + 1;
					}
					continue;
				}
				case '"' :
					offset = scanQuotedValue(chars, offset);
					continue;
				case 't': 
				case 'n': {
					offset += 3;
					continue;
				}
				case 'f': {
					offset += 4;
					continue;
				}					
				default :
					if(chars[offset] == '\n') {
						offset = ByteArrayWhitespaceFilter.skipWhitespace(chars, offset) - 1;
					}
			}
		}
	}

	public static int anonymizeObjectOrArray(byte[] chars, int offset, ByteArrayRangesFilter filter) {
		offset++;
		
		int level = 1;

		while(true) {
			switch(chars[offset]) {
				case '[' : 
				case '{' : {
					level++;
					break;
				}
	
				case ']' : 
				case '}' : {
					level--;
					
					if(level == 0) {
						return offset + 1;
					}
					break;
				}
				case ',' : {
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
							filter.addAnon(offset, nextOffset);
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
								filter.addAnon(offset, end);
								
								offset = nextOffset;
							}
						}
					}
					
					continue;
				}
				default : {
					// scalar value
					int nextOffset = offset;
					do {
						nextOffset++;
					} while(chars[nextOffset] != ',' && chars[nextOffset] != '}' && chars[nextOffset] != ']' && chars[nextOffset] > 0x20);
					
					filter.addAnon(offset, nextOffset);
					
					offset = nextOffset;
					
					continue;
							
				}
			}
			offset++;
		}
	}
	
	
	public static int skipObjectMaxStringLength(byte[] chars, int offset, int maxStringLength, ByteArrayRangesFilter filter) {
		int level = 1;

		while(true) {
			switch(chars[offset]) {
				case '{' : {
					level++;
					break;
				}
				case '}' : {
					level--;
					
					if(level == 0) {
						return offset + 1;
					}
					break;
				}
				case '"' : {
					int nextOffset = scanBeyondQuotedValue(chars, offset);
					
					if(nextOffset - offset > maxStringLength) {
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

							if(chars[nextOffset] > 0x20) {
								// was a value
								filter.addMaxLength(chars, offset + maxStringLength - 1, nextOffset - 1, -(offset + maxStringLength - nextOffset));
							} else {
								// fast-forward over whitespace
								// optimization: scan for highest value

								int end = nextOffset;
								nextOffset = ByteArrayWhitespaceFilter.skipWhitespace(chars, nextOffset);

								if(chars[nextOffset] == ':') {
									// was a key
									offset = nextOffset + 1;
									
									continue;
								} else {
									// value
									filter.addMaxLength(chars, offset + maxStringLength - 1, end - 1, -(offset + maxStringLength - end));
								}
							}
						}
					}
					offset = nextOffset;
					
					continue;
				}
				case 't': 
				case 'n': {
					offset += 4;
					continue;
				}
				case 'f': {
					offset += 5;
					continue;
				}					
				default :
					if(chars[offset] == '\n') {
						offset = ByteArrayWhitespaceFilter.skipWhitespace(chars, offset) - 1;
					}
			}
			offset++;
		}
	}

	public int getAnonymizeMessageLength() {
		return anonymizeMessage.length;
	}

	public int getPruneMessageLength() {
		return pruneMessage.length;
	}

	/**
	 * Add the ranges for a document which is not an object or array; see AbstractJsonFilter#isNonStructural.
	 * Paths cannot match, so a string is only truncated (max string length), and surrounding whitespace
	 * is optionally removed.
	 * <br><br>
	 * The document must be a single value: only whitespace after a string, and only the characters of numbers
	 * and literals otherwise. An object or array after the value would not be filtered.
	 *
	 * @param chars document
	 * @param offset document offset
	 * @param length document length
	 * @param maxStringLength max string length, excluding quotes
	 * @param removeWhitespace remove whitespace around the value
	 * @param filter filter to add ranges to
	 * @return the filter
	 * @throws IllegalArgumentException if the document is not a single value
	 */

	public static ByteArrayRangesFilter addNonStructural(final byte[] chars, int offset, int length, int maxStringLength, boolean removeWhitespace, ByteArrayRangesFilter filter) {
		int limit = offset + length;
		int start = offset;
		while(chars[start] <= 0x20 && chars[start] >= 0) {
			start++;
		}
		// ranges are added in order
		if(removeWhitespace && start > offset) {
			filter.addDelete(offset, start);
		}
		int end; // exclusive
		if(chars[start] == '"') {
			int quote = scanQuotedValue(chars, start); // closing quote
			if(quote - start - 1 > maxStringLength) {
				int removeStart = start + 1 + maxStringLength;
				filter.addMaxLength(chars, removeStart, quote, quote - removeStart);
			}
			end = quote + 1;
			// only whitespace after the string
			for(int i = end; i < limit; i++) {
				if(chars[i] > 0x20 || chars[i] < 0) {
					throw new IllegalArgumentException("Unexpected character after string");
				}
			}
		} else {
			// number, true, false or null
			end = limit;
			while(end > start && chars[end - 1] <= 0x20 && chars[end - 1] >= 0) {
				end--;
			}
			// no brackets, quotes or whitespace within the value
			for(int i = start; i < end; i++) {
				byte c = chars[i];
				if((c < '0' || c > '9') && (c < 'a' || c > 'z') && c != '-' && c != '+' && c != '.' && c != 'E') {
					throw new IllegalArgumentException("Unexpected character in number or literal");
				}
			}
		}
		if(removeWhitespace && end < limit) {
			filter.addDelete(end, limit);
		}
		return filter;
	}

	/**
	 * Filter a document which is not an object or array; see
	 * {@link #addNonStructural(byte[], int, int, int, boolean, ByteArrayRangesFilter)}.
	 * <br><br>
	 * Removed whitespace is recorded in the metrics as max size, like any other deleted range: telling the two
	 * apart would cost the filtering of objects and arrays a check.
	 *
	 * @param chars document
	 * @param offset document offset
	 * @param length document length
	 * @param buffer output
	 * @param metrics metrics, or null
	 * @param maxStringLength max string length, excluding quotes
	 * @param removeWhitespace remove whitespace around the value
	 * @param pruneMessage prune message
	 * @param anonymizeMessage anonymize message
	 * @param truncateMessage truncate message
	 */

	public static void filterNonStructural(final byte[] chars, int offset, int length, final ResizableByteArrayOutputStream buffer, JsonFilterMetrics metrics, int maxStringLength,
			boolean removeWhitespace, byte[] pruneMessage, byte[] anonymizeMessage, byte[] truncateMessage) {
		ByteArrayRangesFilter filter = addNonStructural(chars, offset, length, maxStringLength, removeWhitespace, new ByteArrayRangesFilter(-1, length, pruneMessage, anonymizeMessage,
				truncateMessage));
		if(filter.isBeyond(offset + length)) {
			throw new IllegalArgumentException("Unexpected end of document");
		}
		filter.filter(chars, offset, length, buffer, metrics);
	}

}
