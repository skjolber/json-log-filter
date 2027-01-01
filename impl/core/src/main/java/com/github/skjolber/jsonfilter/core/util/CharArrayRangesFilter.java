package com.github.skjolber.jsonfilter.core.util;

import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;
import com.github.skjolber.jsonfilter.base.AbstractRangesFilter;

public class CharArrayRangesFilter extends AbstractRangesFilter {

	private static final boolean[] HEX = new boolean[123];
	
	static {
		for (int i = 0; i < 103; i++) {
			HEX[i] = (i >= 'a' && i <= 'f') || 
								 (i >= 'A' && i <= 'F') || 
								 (i >= '0' && i <= '9');
		}
	}

	public static boolean isHex(char c) {
		return c < 103 && HEX[c];
	}

	private static final boolean[] HIGH_SURROGATE_SECOND_HEX = new boolean['b' + 1];

	static {
		for (int i = 0; i < HIGH_SURROGATE_SECOND_HEX.length; i++) {
			HIGH_SURROGATE_SECOND_HEX[i] = (i >= '8' && i <= '9') ||
								 (i >= 'A' && i <= 'B') ||
								 (i >= 'a' && i <= 'b');
		}
	}

	/**
	 * Check whether a char can be the second hex digit of an escaped high surrogate.
	 * High surrogates are U+D800 to U+DBFF, escaped in JSON as \ uD800 to \ uDBFF (without the space):
	 * the first hex digit is D, and the second is 8, 9, A or B, in upper or lower case.
	 *
	 * @param c char to check
	 * @return true if 8, 9, A, B, a or b
	 */

	public static boolean isHighSurrogateSecondHex(char c) {
		return c <= 'b' && HIGH_SURROGATE_SECOND_HEX[c];
	}

	protected static final char[] DEFAULT_FILTER_PRUNE_MESSAGE_CHARS = FILTER_PRUNE_MESSAGE_JSON.toCharArray();
	protected static final char[] DEFAULT_FILTER_ANONYMIZE_MESSAGE_CHARS = FILTER_ANONYMIZE_MESSAGE.toCharArray();
	protected static final char[] DEFAULT_FILTER_TRUNCATE_MESSAGE_CHARS = FILTER_TRUNCATE_MESSAGE.toCharArray();

	protected final char[] pruneMessage;
	protected final char[] anonymizeMessage;
	protected final char[] truncateMessage;
	
	public CharArrayRangesFilter(int initialCapacity, int length) {
		this(initialCapacity, length, DEFAULT_FILTER_PRUNE_MESSAGE_CHARS, DEFAULT_FILTER_ANONYMIZE_MESSAGE_CHARS, DEFAULT_FILTER_TRUNCATE_MESSAGE_CHARS);
	}

	public CharArrayRangesFilter(int initialCapacity, int length, char[] pruneMessage, char[] anonymizeMessage, char[] truncateMessage) {
		super(initialCapacity, length);
		this.pruneMessage = pruneMessage;
		this.anonymizeMessage = anonymizeMessage;
		this.truncateMessage = truncateMessage;
	}

	/**
	 * Check whether there is nothing to filter: no ranges and no structure to close, so
	 * {@link #filter(char[], int, int, StringBuilder)} would write the input as it is.
	 *
	 * @return true if there is nothing to filter
	 */

	public boolean isEmpty() {
		return filterIndex == 0 && getCloseStructureLength() == 0;
	}

	/**
	 * Number of characters {@link #closeStructure(StringBuilder)} writes. None by default.
	 *
	 * @return number of characters
	 */

	protected int getCloseStructureLength() {
		return 0;
	}

	/**
	 * Close open objects and arrays after the filtered content. Does nothing by default.
	 *
	 * @param buffer output
	 */

	public void closeStructure(final StringBuilder buffer) {
	}

	public void filter(final char[] chars, int offset, int length, final StringBuilder buffer, JsonFilterMetrics metrics) {
		
		if(metrics != null) {
			metrics.onInput(length);
		}
		
		length += offset;
		
		int bufferSize = buffer.length();
		
		for(int i = 0; i < filterIndex; i += 3) {
			if(filter[i+2] == FILTER_ANON) {
				buffer.append(chars, offset, filter[i] - offset);
				buffer.append(anonymizeMessage);
				
				if(metrics != null) {
					metrics.onAnonymize(1);
				}
			} else if(filter[i+2] == FILTER_PRUNE) {
				buffer.append(chars, offset, filter[i] - offset);
				buffer.append(pruneMessage);
				if(metrics != null) {
					metrics.onPrune(1);
				}
			} else if(filter[i+2] == FILTER_DELETE) {
				buffer.append(chars, offset, filter[i] - offset);
				
				if(metrics != null) {
					metrics.onMaxSize(filter[i + 1] - filter[i]);
				}
			} else {
				buffer.append(chars, offset, filter[i] - offset);
				buffer.append(truncateMessage);
				buffer.append(-filter[i+2]);
				
				if(metrics != null) {
					metrics.onMaxStringLength(1);
				}
			}
			offset = filter[i + 1];
		}
		
		if(offset < length) {
			buffer.append(chars, offset, length - offset);
		}
		
		closeStructure(buffer);
		
		if(metrics != null) {
			metrics.onOutput(buffer.length() - bufferSize);
		}
	}

	public void filter(final char[] chars, int offset, int length, final StringBuilder buffer) {
		length += offset;
		
		for(int i = 0; i < filterIndex; i += 3) {
			if(filter[i+2] == FILTER_ANON) {
				buffer.append(chars, offset, filter[i] - offset);
				buffer.append(anonymizeMessage);
			} else if(filter[i+2] == FILTER_PRUNE) {
				buffer.append(chars, offset, filter[i] - offset);
				buffer.append(pruneMessage);
			} else if(filter[i+2] == FILTER_DELETE) {
				buffer.append(chars, offset, filter[i] - offset);
			} else {
				buffer.append(chars, offset, filter[i] - offset);
				buffer.append(truncateMessage);
				buffer.append(-filter[i+2]);
			}
			offset = filter[i + 1];
		}
		
		if(offset < length) {
			buffer.append(chars, offset, length - offset);
		}
		
		closeStructure(buffer);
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
	public static int skipObject(char[] chars, int offset) {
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
				case '"' : {
					offset = scanQuotedValue(chars, offset);
					continue;
				}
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
						offset = CharArrayWhitespaceFilter.skipWhitespace(chars, offset) - 1;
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
				case '"' : {
					offset = scanQuotedValue(chars, offset);
					continue;
				}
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
						offset = CharArrayWhitespaceFilter.skipWhitespace(chars, offset) - 1;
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
				case '"' : {
					offset = scanQuotedValue(chars, offset);
					continue;
				}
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
						offset = CharArrayWhitespaceFilter.skipWhitespace(chars, offset) - 1;
					}
			}
		}
	}
	
	public static int skipArray(char[] chars, int offset) {
		int level = 1;

		while(true) {
			switch(chars[++offset]) {
				case '[' : {
					level++;
					break;
				}
				case ']' : {
					level--;
					
					if(level == 0) {
						return offset + 1;
					}
					break;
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
						offset = CharArrayWhitespaceFilter.skipWhitespace(chars, offset) - 1;
					}
			}
		}
	}	
	
	public static int skipObjectMaxStringLength(char[] chars, int offset, int maxStringLength, CharArrayRangesFilter filter) {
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
								// the whitespace skips stop at the end of the array, so that C2 compiles them as counted loops,
								// without a bounds check and a safepoint poll per character
								do {
									nextOffset++;
								} while(nextOffset < chars.length && chars[nextOffset] <= 0x20);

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
				default :
					if(chars[offset] == '\n') {
						offset = CharArrayWhitespaceFilter.skipWhitespace(chars, offset) - 1;
					}
			}
			offset++;
		}
	}
	
	public static int skipObjectOrArray(char[] chars, int offset) {
		int level = 1;

		while(true) {
			switch(chars[++offset]) {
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
						offset = CharArrayWhitespaceFilter.skipWhitespace(chars, offset) - 1;
					}
			}
		}
	}
	
	public static final int scanBeyondQuotedValue(final char[] chars, int offset) {
		return scanQuotedValue(chars, offset) + 1;
	}

	public static final int scanQuotedValue(final char[] chars, int offset) {
		// unrolled: one loop test and safepoint poll per four characters, which also
		// makes the speed much less dependent on where the JIT places the loop
		while(true) {
			if(chars[offset + 1] == '"') {
				offset += 1;
				break;
			}
			if(chars[offset + 2] == '"') {
				offset += 2;
				break;
			}
			if(chars[offset + 3] == '"') {
				offset += 3;
				break;
			}
			if(chars[offset + 4] == '"') {
				offset += 4;
				break;
			}
			offset += 4;
		}
		if(chars[offset - 1] != '\\') {
			return offset;
		}
		return scanEscapedValue(chars, offset);
	}

	public static int scanEscapedValue(final char[] chars, int offset) {
		while(true) {
			// is there an even number of slashes behind the last '"'?
			int slashOffset = offset - 2;
			while(chars[slashOffset] == '\\') {
				slashOffset--;
			}
			if((offset - slashOffset) % 2 == 1) {
				return offset;
			}

			// unrolled: one loop test and safepoint poll per four characters, which also
			// makes the speed much less dependent on where the JIT places the loop
			while(true) {
				if(chars[offset + 1] == '"') {
					offset += 1;
					break;
				}
				if(chars[offset + 2] == '"') {
					offset += 2;
					break;
				}
				if(chars[offset + 3] == '"') {
					offset += 3;
					break;
				}
				if(chars[offset + 4] == '"') {
					offset += 4;
					break;
				}
				offset += 4;
			}

			if(chars[offset - 1] != '\\') {
				return offset;
			}
		}
	}	
	
	public static final int scanBeyondUnquotedValue(final char[] chars, int offset) {
		while(true) {
			switch(chars[++offset]) {
			case ',':
			case '}':
			case ']': 
			case ' ': 
			case '\t': 
			case '\r': 
			case '\n': 
				return offset;
				default:
			}
		}
	}

	public static int anonymizeObjectOrArray(char[] chars, int offset, CharArrayRangesFilter filter) {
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
	
							// the whitespace skips stop at the end of the array, so that C2 compiles them as counted loops,
							// without a bounds check and a safepoint poll per character
							do {
								nextOffset++;
							} while(nextOffset < chars.length && chars[nextOffset] <= 0x20);
							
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
	
	
	public boolean addMaxLength(char[] chars, int start, int end, int length) {
		// account for code points and escaping
		
		int alignedStart = getStringAlignment(chars, start);
		
		length += start - alignedStart;
		
		// if truncate message + digits is smaller than the actual payload, trim it.
		int remove = end - alignedStart - truncateMessage.length - lengthToDigits(length);
		if(remove > 0) {
			super.addMaxLength(alignedStart, end, length);
			
			this.removedLength += remove;
			
			return true;
		}
		return false;
	}
	
	public void addAnon(int start, int end) {
		super.addAnon(start, end);
		
		this.removedLength += end - start - anonymizeMessage.length;
	}
	
	public void add(FilterType filterType, int start, int end) {
		if(filterType == FilterType.ANON) {
			addAnon(start, end);
		} else if(filterType == FilterType.PRUNE) {
			addPrune(start, end);
		}
	}
	
	public void addPrune(int start, int end) {
		super.addPrune(start, end);
		
		this.removedLength += end - start - pruneMessage.length;
	}

	public void addDelete(int start, int end) {
		super.addDelete(start, end);
		
		this.removedLength += end - start;
	}
	
	public int getPruneMessageLength() {
		return pruneMessage.length;
	}

	public int getAnonymizeMessageLength() {
		return anonymizeMessage.length;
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

	private static int alignEscapedSurrogatePair(char[] chars, int start) {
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

	public static int getStringAlignment(char[] chars, int start) {
		// account for code points and escaping
		
		// A high surrogate precedes a low surrogate. Together they make up a codepoint.
		if(Character.isLowSurrogate(chars[start])) {
			// without a high surrogate, the string is not valid: keep the cut, so that it stays within the string
			if(Character.isHighSurrogate(chars[start - 1])) {
				start--;
			}
		} else {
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
		}
		
		// do not split an escaped surrogate pair, i.e. \ uD83D\ uDE00 (without the spaces):
		// if the cut is right after an escaped high surrogate (\ uD800 to \ uDBFF), remove it too.
		// The check is in a separate method, as it rarely applies, so that this method stays small.
		if(start > 6 && chars[start - 6] == '\\') {
			start = alignEscapedSurrogatePair(chars, start);
		}
		return start;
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

	public static CharArrayRangesFilter addNonStructural(final char[] chars, int offset, int length, int maxStringLength, boolean removeWhitespace, CharArrayRangesFilter filter) {
		int limit = offset + length;
		int start = offset;
		while(chars[start] <= 0x20) {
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
				if(chars[i] > 0x20) {
					throw new IllegalArgumentException("Unexpected character after string");
				}
			}
		} else {
			// number, true, false or null
			end = limit;
			while(end > start && chars[end - 1] <= 0x20) {
				end--;
			}
			// no brackets, quotes or whitespace within the value
			for(int i = start; i < end; i++) {
				char c = chars[i];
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
	 * {@link #addNonStructural(char[], int, int, int, boolean, CharArrayRangesFilter)}.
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

	public static void filterNonStructural(final char[] chars, int offset, int length, final StringBuilder buffer, JsonFilterMetrics metrics, int maxStringLength, boolean removeWhitespace,
			char[] pruneMessage, char[] anonymizeMessage, char[] truncateMessage) {
		CharArrayRangesFilter filter = addNonStructural(chars, offset, length, maxStringLength, removeWhitespace, new CharArrayRangesFilter(-1, length, pruneMessage, anonymizeMessage,
				truncateMessage));
		if(filter.isBeyond(offset + length)) {
			throw new IllegalArgumentException("Unexpected end of document");
		}
		buffer.ensureCapacity(buffer.length() + filter.getMaxOutputLength());
		filter.filter(chars, offset, length, buffer, metrics);
	}

}
