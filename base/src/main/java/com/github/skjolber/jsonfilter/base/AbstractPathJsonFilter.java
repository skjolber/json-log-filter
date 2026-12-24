package com.github.skjolber.jsonfilter.base;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

public abstract class AbstractPathJsonFilter extends AbstractJsonFilter {

	public enum FilterType {
		/** public for testing */
		ANON(AbstractRangesFilter.FILTER_ANON), PRUNE(AbstractRangesFilter.FILTER_PRUNE), DELETE(AbstractRangesFilter.FILTER_DELETE);
		
		private final int type;
		
		private FilterType(int type) {
			this.type = type;
		}
		
		public int getType() {
			return type;
		}

		/**
		 * Resolve two filter types which apply to the same value. The type which reveals the least wins,
		 * i.e. prune takes precedence over anonymize.
		 *
		 * @param a filter type, or null
		 * @param b filter type, or null
		 * @return the strongest filter type, or null if both are null
		 */

		public static FilterType strongest(FilterType a, FilterType b) {
			if(a == null) {
				return b;
			}
			if(b == null) {
				return a;
			}
			return a.strength() >= b.strength() ? a : b;
		}

		private int strength() {
			switch(this) {
				case DELETE: return 2;
				case PRUNE: return 1;
				default: return 0;
			}
		}
	}
	
	/** 
	 * group 1 starting with slash and containing no special chars except star (*). 
	 * optional group 2 starting with slash and containing no special chars except star (*) and at (@), must be last. 
	 */ 
	
	protected static final String SYNTAX_ABSOLUTE_PATH_SLASHES = "^\\/(.*)[^\\/]+$"; // slash + non-special chars '/' '*'
	protected static final String SYNTAX_ANY_PATH_SLASHES = "^(\\/\\/[^\\/|\\*]+)$"; // 2x slash + non-special chars '/' '*'

	protected static final String SYNTAX_ABSOLUTE_PATH_DOTS = "^\\$\\.(.*)[^\\.]+$"; // slash + non-special chars '/' '*'
	protected static final String SYNTAX_ANY_PAT_DOTS = "^\\$(\\.\\.[^\\.|\\*]+)$"; // 2x slash + non-special chars '/' '*'
	
	protected static final String[] EMPTY = new String[]{};
	protected static final String ANY_PREFIX_SLASHES = "//";
	protected static final String ANY_PREFIX_DOTS = "$..";
	
	public static final String STAR = "*";
	protected static final char[] STAR_CHARS = STAR.toCharArray();
	protected static final byte[] STAR_BYTES = new byte[] {'*'};
	
	public static boolean hasAnyPrefix(String[] filters) {
		if(filters != null) {
			for(String string : filters) {
				if(hasAnyPrefix(string)) {
					return true;
				}
			}
		}
		return false;
	}

	public static boolean hasAllAnyPrefix(String[] filters) {
		if(filters != null) {
			for(String string : filters) {
				if(!hasAnyPrefix(string)) {
					return false;
				}
			}
			return true;
		}
		throw new IllegalArgumentException();
	}

	public static boolean hasAnyPrefix(String string) {
		return string.startsWith(AbstractPathJsonFilter.ANY_PREFIX_SLASHES) || string.startsWith(AbstractPathJsonFilter.ANY_PREFIX_DOTS);
	}
	
	public static String removeAnyPrefix(String string) {
		if(string.startsWith(AbstractPathJsonFilter.ANY_PREFIX_SLASHES)) {
			return string.substring(2);
		}
		if(string.startsWith(AbstractPathJsonFilter.ANY_PREFIX_DOTS)) {
			return string.substring(ANY_PREFIX_DOTS.length());
		}
		throw new IllegalArgumentException();
	}
	
	/** strictly not needed, but necessary for testing */
	protected final String[] anonymizes;
	protected final String[] prunes;
	
	protected final int maxPathMatches;
	
	public AbstractPathJsonFilter(int maxStringLength, int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes, String pruneMessage, String anonymizeMessage, String truncateMessage) {
		super(maxStringLength, maxSize, pruneMessage, anonymizeMessage, truncateMessage);
		
		validateMaxPathMatches(maxPathMatches);
		
		this.maxPathMatches = maxPathMatches;
		
		if(anonymizes == null) {
			anonymizes = EMPTY;
		} else {
			validateAnonymizeExpressions(anonymizes);
		}
		if(prunes == null) {
			prunes = EMPTY;
		} else {
			validatePruneExpressions(prunes);
		}

		this.anonymizes = anonymizes;
		this.prunes = prunes;
	}

	/**
	 * Decide once whether to track the output size. A replacement consumes at least
	 * one input unit, so multiplying by the longest replacement bounds the result.
	 * UTF-8 lengths also bound character lengths. String truncation only shrinks values.
	 *
	 * @param length input length
	 * @param strict whether to allow for growth from path replacements
	 * @return true if size tracking is needed
	 */
	protected boolean mustConstrainMaxSize(int length, boolean strict) {
		if(mustConstrainMaxSize(length)) {
			return true;
		}
		if(!strict || maxSize == Integer.MAX_VALUE) {
			return false;
		}

		int longest = 1;
		if(prunes.length > 0) {
			longest = Math.max(longest, pruneJsonValueAsBytes.length);
		}
		if(anonymizes.length > 0) {
			longest = Math.max(longest, anonymizeJsonValueAsBytes.length);
		}
		return (long) length * longest > maxSize;
	}

	/**
	 * Validate the max path matches setting.
	 *
	 * @param maxPathMatches a positive number, or -1 for no limit
	 * @throws IllegalArgumentException if zero or less than -1
	 */

	public static void validateMaxPathMatches(int maxPathMatches) {
		if(maxPathMatches < -1 || maxPathMatches == 0) {
			throw new IllegalArgumentException("Expected a positive max path matches, or -1 for no limit, got " + maxPathMatches);
		}
	}

	public static void validateAnonymizeExpressions(String[] expressions) {
		for(String expression : expressions) {
			validateAnonymizeExpression(expression);
		}
	}
	
	public static void validateAnonymizeExpressions(List<String> expressions) {
		for(String expression : expressions) {
			validateAnonymizeExpression(expression);
		}
	}

	public static void validateAnonymizeExpression(String expression) {
		if(!validateExpression(expression)) {
			throw new IllegalArgumentException("Illegal anonymize expression '" + expression + "'. Expected expression on the form /a/b/c or $.a.b.c with wildcards or //a or $..a without wildcards. "
					+ "Bracket notation, backslashes, partial wildcards and whitespace around path segments are not supported");
		}
	}

	private static boolean validateExpression(String expression) {
		if(!hasSupportedSegments(expression)) {
			return false;
		}
		if(!expression.contains("//") && !expression.contains("..")) {
			return expression.matches(SYNTAX_ABSOLUTE_PATH_DOTS) || expression.matches(SYNTAX_ABSOLUTE_PATH_SLASHES);
		}
		return expression.matches(SYNTAX_ANY_PAT_DOTS) || expression.matches(SYNTAX_ANY_PATH_SLASHES);
	}

	/**
	 * Reject syntax which is not supported, and so would silently never match: JSONPath bracket notation
	 * (arrays are transparent, so use $.items.card rather than $.items[*].card), partial wildcards
	 * like 'a*', and whitespace around a path segment.
	 * <br>
	 * Also reject backslashes: keys are compared with the JSON text as is, without unescaping it,
	 * so a configured key with a backslash would match escape sequences instead of the keys it names.
	 *
	 * @param expression expression to check
	 * @return true if each segment is supported
	 */

	private static boolean hasSupportedSegments(String expression) {
		if(expression.indexOf('[') != -1 || expression.indexOf(']') != -1 || expression.indexOf('\\') != -1) {
			return false;
		}
		for(String segment : expression.split("/|\\.")) {
			if(!segment.equals(segment.strip())) {
				return false;
			}
			if(segment.indexOf('*') != -1 && !segment.equals(STAR)) {
				return false;
			}
		}
		return true;
	}
	
	public static void validatePruneExpressions(String[] expressions) {
		for(String expression : expressions) {
			validatePruneExpression(expression);
		}
	}
	
	public static void validatePruneExpressions(List<String> expressions) {
		for(String expression : expressions) {
			validatePruneExpression(expression);
		}
	}

	public static void validatePruneExpression(String expression) {
		if(!validateExpression(expression)) {
			throw new IllegalArgumentException("Illegal prune expression '" + expression + "'. Expected expression on the form /a/b/c or $.a.b.c with wildcards or //a or $..a without wildcards. "
					+ "Bracket notation, backslashes, partial wildcards and whitespace around path segments are not supported");
		}
	}
	
	protected static String[] parse(String expression) {
		if(expression.startsWith("$")) {
			expression = expression.substring(1);
		}
		String[] split = expression.split("/|\\.");
		String[] elementPath = new String[split.length];
		for(int k = 1; k < elementPath.length; k++) {
			elementPath[k] = intern(split[k]);
		}
		return elementPath;
	}
	
	public String[] getAnonymizeFilters() {
		return anonymizes;
	}

	public String[] getPruneFilters() {
		return prunes;
	}

	public static boolean matchPath(final char[] chars, int start, int end, final char[] attribute) {
		int l = end - start;
		if(l < attribute.length) {
			return false;
		}
		if(attribute.length == l) {
			for(int i = 0; i < attribute.length; i++) {
				if(attribute[i] != chars[start + i]) {
					return false;
				}
			}
			return true;
		}
		return matchesEncoded(chars, start, end, attribute);
	}

	public static boolean matchesEncoded(final char[] chars, int start, int end, final char[] attribute) {
		// check for escape
		// must be at least one escape within the attribute length
		int attributeOffset = 0;
		int sourceOffset = start;
		while(attributeOffset < attribute.length && sourceOffset < end) {
			if(chars[sourceOffset] == '\\') {
				sourceOffset++;
				if(chars[sourceOffset] == 'u') {
					// uXXXX
					sourceOffset++;
					
					if(HC[ (attribute[attributeOffset] >> 12) & 0xF] != hexUpper(chars[sourceOffset]) ) {
						return false;
					}
					sourceOffset++;
					if(HC[ (attribute[attributeOffset] >> 8) & 0xF] != hexUpper(chars[sourceOffset]) ) {
						return false;
					}
					sourceOffset++;
					if(HC[ (attribute[attributeOffset] >> 4) & 0xF] != hexUpper(chars[sourceOffset]) ) {
						return false;
					}
					sourceOffset++;
					if(HC[ attribute[attributeOffset] & 0xF] != hexUpper(chars[sourceOffset]) ) {
						return false;
					}
				} else {
					// n r t etc
					if(!isEscape(chars[sourceOffset], attribute[attributeOffset])) {
						return false;
					}
				}
			} else if(attribute[attributeOffset] != chars[sourceOffset]) {
				return false;
			}

			sourceOffset++;
			attributeOffset++;
		}
		return sourceOffset == end && attributeOffset == attribute.length;
	}
	
	public static boolean matchPath(final byte[] source, int start, int end, final byte[] attribute) {
		int l = end - start;
		if(l < attribute.length) {
			return false;
		}
		if(attribute.length == l) {
			for(int i = 0; i < attribute.length; i++) {
				if(attribute[i] != source[start + i]) {
					return false;
				}
			}
			return true;
		}
		
		return matchesEncoded(source, start, end, attribute);
	}

	public static boolean matchesEncoded(final byte[] source, int start, int end, final byte[] attribute) {
		// check for escape
		// must be at least one escape within the attribute length
		int attributeOffset = 0;
		int sourceOffset = start;
		while(attributeOffset < attribute.length && sourceOffset < end) {
			if(source[sourceOffset] == '\\') {
				// this code will probably not run very often
				sourceOffset++;
				if(source[sourceOffset] == 'u') {
					// uXXXX
					sourceOffset++;

					// Direct comparison of UTF-8 and hexadecimal
					// 
					// https://tools.ietf.org/html/rfc8259:
					// Any character may be escaped.  If the character is in the Basic
					// Multilingual Plane (U+0000 through U+FFFF), then it may be
					// represented as a six-character sequence: a reverse solidus, followed
					// by the lowercase letter u, followed by four hexadecimal digits that
					// encode the character's code point.  The hexadecimal letters A though
					// F can be upper or lower case.  So, for example, a string containing
					// only a single reverse solidus character may be represented as
					// "\u005C".
					// 
					// https://no.wikipedia.org/wiki/UTF-8:
					// Three bytes are needed for characters in the rest of the Basic Multilingual Plane.
					//
					// 
					byte b = attribute[attributeOffset];
					if(b >= 0) { // single digit (ASCII)
						// 0xxxxxxx
						// 0xxx
						// 0   xxxx
						//
						// 007F
						if(source[sourceOffset++] != '0' || source[sourceOffset] != '0') {
							return false;
						}
						sourceOffset++;
						if(HC[(b >> 4) & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
						sourceOffset++;
						if(HC[b & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
					} else if ((b & 0xe0) == 0xc0) {
						// 110xxxxx 10xxxxxx
						//	xxx   10
						// 110   xx 10xx	
						// 110	  10  xxxx
						//
						// 07FF
						
						if(source[sourceOffset] != '0') {
							return false;
						}
						sourceOffset++;
						if(HC[ (b >> 2) & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
						attributeOffset++;
						byte b2 = attribute[attributeOffset];
						sourceOffset++;
						if(HC[ ((b2 >> 4) & 0x3) | (b << 2) & 0xC] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
						sourceOffset++;
						if(HC[ b2 & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
					} else if ((b & 0xf0) == 0xe0) {
						// 1110xxxx 10xxxxxx 10xxxxxx
						// 1110xxxx 10	   10
						// 1110	 10xxxx   10
						// 1110	 10	xx 10xx
						// 1110	 10	   10  xxxx
						//
						// FFFF
						if(HC[b & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
						
						attributeOffset++;
						byte b2 = attribute[attributeOffset];
						
						sourceOffset++;
						if(HC[ (b2 >> 2) & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}

						attributeOffset++;
						byte b3 = attribute[attributeOffset];

						sourceOffset++;
						if(HC[ ((b3 >> 4) & 0x3) | (b2 << 2) & 0xC] != hexUpper(source[sourceOffset]) ) {
							return false;
						}

						sourceOffset++;
						if(HC[ b3 & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
					} else if ((b & 0xf8) == 0xf0) {
						// So outside the Basic Multilingual Plane
						// 11110xxx 10xxxxxx 10xxxxxx 10xxxxxx

						// To escape an extended character that is not in the Basic Multilingual
						// Plane, the character is represented as a 12-character sequence,
						// encoding the UTF-16 surrogate pair.  So, for example, a string
						// containing only the G clef character (U+1D11E) may be represented as
						// "\uD834\uDD1E".
						int value = b & 0x07; // 3
						
						attributeOffset++;
						value = (value << 6) | (attribute[attributeOffset] & 0x3f); // 6
						attributeOffset++;
						value = (value << 6) | (attribute[attributeOffset] & 0x3f); // 6
						attributeOffset++;
						value = (value << 6) | (attribute[attributeOffset] & 0x3f); // 6
						
						 // 21 bits, 11 in the first, 10 in the second 
						 
						 /*
						cbuf[i++] = (char) (((code - 0x10000) >> 10) + 0xd800);
						cbuf[i++] = (char) (((code - 0x10000) & 0x3ff) + 0xdc00);						 
						 */
						 
						char a = (char) (((value - 0x10000) >> 10) + 0xd800);
						 
						if(HC[ (a >> 12) & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
						sourceOffset++;
						if(HC[ (a >> 8) & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
						sourceOffset++;
						if(HC[ (a >> 4) & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
						sourceOffset++;
						if(HC[ a & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
						
						sourceOffset++;
						
						if(sourceOffset >= end) {
							return false;
						}
						
						if(source[sourceOffset] != '\\') {
							return false;
						}
						
						sourceOffset++;
						if(source[sourceOffset] != 'u') {
							return false;
						}

						a = (char) (((value - 0x10000) & 0x3ff) + 0xdc00);			 

						sourceOffset++;
						if(HC[ (a >> 12) & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
						sourceOffset++;
						if(HC[ (a >> 8) & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
						sourceOffset++;
						if(HC[ (a >> 4) & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}
						sourceOffset++;
						if(HC[ a & 0xF] != hexUpper(source[sourceOffset]) ) {
							return false;
						}						 
					} else {
						return false;
					}
				} else {
					// n r t etc
					if(!isEscape(source[sourceOffset], attribute[attributeOffset])) {
						return false;
					}
				}
			} else if(attribute[attributeOffset] != source[sourceOffset]) {
				return false;
			}

			sourceOffset++;
			attributeOffset++;
		}
		return sourceOffset == end && attributeOffset == attribute.length;
	}	
	
	/** Normalises a hex digit character to uppercase for case-insensitive comparison per RFC 8259. */
	private static int hexUpper(int c) {
		return (c >= 'a') ? (c ^ 32) : c;
	}

	protected static boolean isEscape(int c, int expected) {
		switch(c) {
			case '"' : return '"' == expected;
			case '\\' : return '\\' == expected;
			case '/' : return '/' == expected;
			case 'b' : return 0x08 == expected;
			case 't' : return 0x09 == expected;
			case 'f' : return 0x0C == expected;
			case 'n' : return 0x0A == expected;
			case 'r' : return 0x0D == expected;
			default : return false;
		}
	}
	
	/**
	 * 
	 * Note: Expects input to be unencoded
	 * 
	 * @param chars text to test
	 * @param attribute text to match
	 * @return true if matches
	 */
	
	public static boolean matchPath(final String chars, final String attribute) {
		// check if wildcard, assume interned locally
		if(attribute == STAR) {
			return true;
		}
		return chars.equals(attribute);
	}
	
	protected static char[][] toCharArray(String[] pathStrings) {
		char[][] paths = new char[pathStrings.length][];
		for(int i = 0; i < pathStrings.length; i++) {
			if(pathStrings[i] == null) {
				continue;
			}
			paths[i] = intern(pathStrings[i].toCharArray());
		}
		return paths;
	}
	
	protected static byte[][] toByteArray(String[] pathStrings) {
		byte[][] paths = new byte[pathStrings.length][];
		for(int i = 0; i < pathStrings.length; i++) {
			if(pathStrings[i] == null) {
				continue;
			}
			paths[i] = intern(pathStrings[i].getBytes(StandardCharsets.UTF_8));
		}
		return paths;
	}	
	
	public static String intern(String string) {
		if(string.equals(STAR)) {
			return STAR;
		} else {
			return string;
		}
	}
	
	public static char[] intern(char[] chars) {
		if(chars.length == 1 && chars[0] == '*') {
			return STAR_CHARS;
		} else {
			return chars;
		}
	}	

	public static byte[] intern(byte[] bytes) {
		if(bytes.length == 1 && bytes[0] == '*') {
			return STAR_BYTES;
		} else {
			return bytes;
		}
	}	

	public int getMaxPathMatches() {
		return maxPathMatches;
	}
	
	protected String[] getAnonymizes() {
		return anonymizes;
	}
	
	protected String[] getPrunes() {
		return prunes;
	}

	@Override
	public String toString() {
		return getClass().getSimpleName() + "[anonymizes=" + Arrays.toString(anonymizes) + ", prunes="
				+ Arrays.toString(prunes) + ", maxPathMatches=" + maxPathMatches + ", maxStringLength="
				+ maxStringLength + ", maxSize=" + maxSize + "]";
	}
	
	
}
