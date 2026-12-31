package com.github.skjolber.jsonfilter.base.path.any;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;
import com.github.skjolber.jsonfilter.base.path.any.AnyPathFilter;

public class AnyPathFiltersTest {

	@Test
	public void testMatchAny() {
		AnyPathFilters anyPathFilters = AnyPathFilters.create(AnyPathFilter.create("def", FilterType.ANON));
		
		String def = "def";
		assertEquals(anyPathFilters.matchPath(def), FilterType.ANON);
		assertEquals(anyPathFilters.matchPath(def.toCharArray(), 0, 3), FilterType.ANON);
		assertEquals(anyPathFilters.matchPath(def.getBytes(StandardCharsets.UTF_8), 0, 3), FilterType.ANON);

		String de = "de";
		assertNull(anyPathFilters.matchPath(de));
		assertNull(anyPathFilters.matchPath(de.toCharArray(), 0, 2));
		assertNull(anyPathFilters.matchPath(de.getBytes(StandardCharsets.UTF_8), 0, 2));

		String defgh = "defgh";
		assertNull(anyPathFilters.matchPath(defgh));
		assertNull(anyPathFilters.matchPath(defgh.toCharArray(), 0, 5));
		assertNull(anyPathFilters.matchPath(defgh.getBytes(StandardCharsets.UTF_8), 0, 5));
		
		String fgh = "fgh";
		assertNull(anyPathFilters.matchPath(fgh));
		assertNull(anyPathFilters.matchPath(fgh.toCharArray(), 0, 3));
		assertNull(anyPathFilters.matchPath(fgh.getBytes(StandardCharsets.UTF_8), 0, 3));
	}

	@Test
	public void testMatchAnySameFirstCharNoMatch() {
		// "dog" has same first char 'd' and same length 3 as "def" → candidates not null but no match
		// This covers: unencodedMatch continue main, matchPath type==null fallthrough
		AnyPathFilters anyPathFilters = AnyPathFilters.create(AnyPathFilter.create("def", FilterType.ANON));

		String dog = "dog";
		assertNull(anyPathFilters.matchPath(dog.toCharArray(), 0, 3));
		assertNull(anyPathFilters.matchPath(dog.getBytes(StandardCharsets.UTF_8), 0, 3));
	}

	@Test
	public void testMultipleFiltersWithSameFirstChar() {
		// Two filters "def" and "dog" with same first char 'd' and same length 3
		// This covers fillExact Arrays.copyOf path AND unencodedMatch continue main then find match
		AnyPathFilters anyPathFilters = AnyPathFilters.create(
			AnyPathFilter.create("def", FilterType.ANON),
			AnyPathFilter.create("dog", FilterType.PRUNE)
		);

		// Match second filter
		String dog = "dog";
		assertEquals(FilterType.PRUNE, anyPathFilters.matchPath(dog.toCharArray(), 0, 3));
		assertEquals(FilterType.PRUNE, anyPathFilters.matchPath(dog.getBytes(StandardCharsets.UTF_8), 0, 3));

		// Match first filter
		String def = "def";
		assertEquals(FilterType.ANON, anyPathFilters.matchPath(def.toCharArray(), 0, 3));
		assertEquals(FilterType.ANON, anyPathFilters.matchPath(def.getBytes(StandardCharsets.UTF_8), 0, 3));

		// No match among multiple same-first-char candidates
		String dxy = "dxy";
		assertNull(anyPathFilters.matchPath(dxy.toCharArray(), 0, 3));
		assertNull(anyPathFilters.matchPath(dxy.getBytes(StandardCharsets.UTF_8), 0, 3));
	}

	@Test
	public void testMultipleEscapes() {
		AnyPathFilters anyPathFilters = AnyPathFilters.create(
			AnyPathFilter.create("a", FilterType.PRUNE),
			AnyPathFilter.create("abcd", FilterType.ANON),
			AnyPathFilter.create("abcdef", FilterType.PRUNE)
		);

		assertEncoded(FilterType.ANON, anyPathFilters, "\\u0061\\u0062\\u0063\\u0064");
		assertEncoded(FilterType.ANON, anyPathFilters, "a\\u0062c\\u0064");
		assertEncoded(FilterType.PRUNE, anyPathFilters, "abc\\u0064e\\u0066");
		assertEncoded(FilterType.PRUNE, anyPathFilters, "\\u0061");

		// last character differs
		assertEncoded(null, anyPathFilters, "\\u0061\\u0062\\u0063e");
		assertEncoded(null, anyPathFilters, "\\u0061\\u0062\\u0063\\u0065");
		assertEncoded(null, anyPathFilters, "ab\\u0063d\\u0065g");
		// too short and too long
		assertEncoded(null, anyPathFilters, "\\u0061\\u0062");
		assertEncoded(null, anyPathFilters, "\\u0061bcde\\u0066g");
	}

	private static void assertEncoded(FilterType expected, AnyPathFilters anyPathFilters, String key) {
		char[] chars = key.toCharArray();
		assertEquals(expected, anyPathFilters.matchPath(chars, 0, chars.length), key);
		byte[] bytes = key.getBytes(StandardCharsets.UTF_8);
		assertEquals(expected, anyPathFilters.matchPath(bytes, 0, bytes.length), key);
	}

	// note: does not have to be a smiley, all chars can be encoded using \\u
	@Test
	public void testMatchEscaped() {
		AnyPathFilters anyPathFilters = AnyPathFilters.create(AnyPathFilter.create("xx😀yy", FilterType.ANON));
		
		String def = "xx\\uD83D\\uDE00yy";
		char[] charArray = def.toCharArray();
		assertEquals(anyPathFilters.matchPath(charArray, 0, charArray.length), FilterType.ANON);
		
		byte[] bytes = def.getBytes(StandardCharsets.UTF_8);
		assertEquals(anyPathFilters.matchPath(bytes, 0, bytes.length), FilterType.ANON);
	}

	/**
	 * Verifies that lowercase hex digits in a JSON Unicode escape sequence are accepted.
	 * RFC 8259 §7 states "The hexadecimal letters A through F can be upper or lower case."
	 * Tests escapes at mid-key and end-of-key positions, plus a non-matching case.
	 */
	@Test
	public void testMatchEscapedMidKey() {
		AnyPathFilters f = AnyPathFilters.create(AnyPathFilter.create("name", FilterType.ANON));

		// middle char encoded with lowercase hex: "na\\u006de" decodes to "name" ('m' = 0x006d)
		String midEsc = "na\\u006de";
		assertEquals(FilterType.ANON, f.matchPath(midEsc.toCharArray(), 0, midEsc.length()));
		assertEquals(FilterType.ANON, f.matchPath(midEsc.getBytes(StandardCharsets.UTF_8), 0, midEsc.length()));

		// last char encoded with lowercase hex: "nam\\u0065" decodes to "name" ('e' = 0x0065)
		String lastEsc = "nam\\u0065";
		assertEquals(FilterType.ANON, f.matchPath(lastEsc.toCharArray(), 0, lastEsc.length()));
		assertEquals(FilterType.ANON, f.matchPath(lastEsc.getBytes(StandardCharsets.UTF_8), 0, lastEsc.length()));

		// encoded key that decodes to "naoe" (not "name") — must not match
		String noMatch = "na\\u006fe";
		assertNull(f.matchPath(noMatch.toCharArray(), 0, noMatch.length()));
		assertNull(f.matchPath(noMatch.getBytes(StandardCharsets.UTF_8), 0, noMatch.length()));
	}

	@Test
	public void testFirstCharacter() {
		// keys are rejected early unless their first character is a backslash or the first of a filter's name
		AnyPathFilters f = AnyPathFilters.create(AnyPathFilter.create("version", FilterType.PRUNE), AnyPathFilter.create("\u00e6ble", FilterType.ANON));

		String[] matching = new String[] {
			"version", "\\u0076ersion", "ver\\u0073ion", "\\u0076\\u0065rsion",
			"\u00e6ble", "\\u00e6ble", "\\u00E6ble", "\u00e6\\u0062le"
		};
		String[] notMatching = new String[] {
			"name", "vendor", "versio", "versions", "\\u0076ersions", "\\u0077ersion", "\u0176ersion", "\u00e6bl", "\u00e7ble",
			"version_\\u0061", "x\\u0076ersion"
		};

		for(String key : matching) {
			// as in a document, so that the key does not start at offset 0
			String json = "{\"" + key + "\":1}";
			char[] chars = json.toCharArray();
			assertNotNull(f.matchPath(chars, 2, 2 + key.length()), key);

			byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
			assertNotNull(f.matchPath(bytes, 2, bytes.length - 4), key);
		}
		for(String key : notMatching) {
			String json = "{\"" + key + "\":1}";
			char[] chars = json.toCharArray();
			assertNull(f.matchPath(chars, 2, 2 + key.length()), key);

			byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
			assertNull(f.matchPath(bytes, 2, bytes.length - 4), key);
		}
		assertEquals(FilterType.PRUNE, f.matchPath("\\u0076ersion".toCharArray(), 0, 12));
		assertEquals(FilterType.ANON, f.matchPath("\\u00e6ble".getBytes(StandardCharsets.UTF_8), 0, 9));
	}

	@Test
	public void testAnyPathFilterToString() {
		AnyPathFilter filter = AnyPathFilter.create("mykey", FilterType.ANON);
		String str = filter.toString();
		assertNotNull(str);
		assertTrue(str.contains("mykey"));
	}

	@Test
	public void testEmptyKey() {
		AnyPathFilters anyPathFilters = AnyPathFilters.create(AnyPathFilter.create("def", FilterType.ANON));
		assertNull(anyPathFilters.matchPath("".toCharArray(), 0, 0));
		assertNull(anyPathFilters.matchPath("".getBytes(StandardCharsets.UTF_8), 0, 0));
	}

	@Test
	public void testEncodedKeyPrefixTooLong() {
		AnyPathFilters anyPathFilters = AnyPathFilters.create(AnyPathFilter.create("ab", FilterType.ANON));

		String longPrefixEsc = "abcd\\u006e"; // 4 plain chars before \\, then unicode escape; readLength=4 >= encodingFilters.length=4
		assertNull(anyPathFilters.matchPath(longPrefixEsc.toCharArray(), 0, longPrefixEsc.length()));
		assertNull(anyPathFilters.matchPath(longPrefixEsc.getBytes(StandardCharsets.UTF_8), 0, longPrefixEsc.length()));
	}

	@Test
	public void testEmptyPathName() {
		AnyPathFilters anyPathFilters = AnyPathFilters.create(AnyPathFilter.create("", FilterType.ANON));
		assertNotNull(anyPathFilters);
		// An empty-name filter won't match any key via matchPath (exact or encoded check)
		assertNull(anyPathFilters.matchPath("".toCharArray(), 0, 0));
		assertNull(anyPathFilters.matchPath("".getBytes(java.nio.charset.StandardCharsets.UTF_8), 0, 0));
	}

	@Test
	public void testPruneTakesPrecedence() {
		AnyPathFilters[] filters = new AnyPathFilters[] {
			AnyPathFilters.create(AnyPathFilter.create("abc", FilterType.PRUNE), AnyPathFilter.create("abc", FilterType.ANON)),
			AnyPathFilters.create(AnyPathFilter.create("abc", FilterType.ANON), AnyPathFilter.create("abc", FilterType.PRUNE))
		};
		for(AnyPathFilters anyPathFilters : filters) {
			assertEquals(FilterType.PRUNE, anyPathFilters.matchPath("abc"));
			assertEquals(FilterType.PRUNE, anyPathFilters.matchPath("abc".toCharArray(), 0, 3));
			assertEquals(FilterType.PRUNE, anyPathFilters.matchPath("abc".getBytes(StandardCharsets.UTF_8), 0, 3));
			// encoded key
			assertEquals(FilterType.PRUNE, anyPathFilters.matchPath("\\u0061bc".toCharArray(), 0, 8));
			assertEquals(FilterType.PRUNE, anyPathFilters.matchPath("\\u0061bc".getBytes(StandardCharsets.UTF_8), 0, 8));
		}
	}

	@Test
	public void testNameLengths() {
		// names of different lengths, two of the same length and one with non-ASCII characters (more bytes than characters)
		String[] names = {"a", "abcdefg", "abcdefgh", "abcdefghi", "abcdefghijklmnop", "abcdefghijklmnopq", "caf\u00e9", "abcdefgx"};
		FilterType[] types = new FilterType[names.length];
		AnyPathFilter[] filters = new AnyPathFilter[names.length];
		for(int i = 0; i < names.length; i++) {
			types[i] = i % 2 == 0 ? FilterType.ANON : FilterType.PRUNE;
			filters[i] = AnyPathFilter.create(names[i], types[i]);
		}
		AnyPathFilters anyPathFilters = AnyPathFilters.create(filters);

		for(int i = 0; i < names.length; i++) {
			String name = names[i];
			assertMatch(types[i], anyPathFilters, name);
			// a prefix, an extension and a changed last character are not the name
			assertMatch(null, anyPathFilters, name.substring(0, name.length() - 1) + "z");
			assertMatch(null, anyPathFilters, name + "z");
			assertMatch(null, anyPathFilters, "z" + name);
			String prefix = name.substring(0, name.length() - 1);
			if(name.length() > 1 && !Arrays.asList(names).contains(prefix)) {
				assertMatch(null, anyPathFilters, prefix);
			}
		}
		assertMatch(null, anyPathFilters, "");
		assertMatch(null, anyPathFilters, "b");
		// the second of two names of the same length
		assertMatch(FilterType.ANON, anyPathFilters, "abcdefgh");
		assertMatch(FilterType.PRUNE, anyPathFilters, "abcdefgx");
		// escaped, and longer than the longest name
		assertMatch(FilterType.PRUNE, anyPathFilters, "abcdefgh\\u0069");
		assertMatch(FilterType.ANON, anyPathFilters, "\\u0061bcdefghijklmnop");
		assertMatch(FilterType.ANON, anyPathFilters, "abcdefghijklmnopq".substring(0, 16).replace("p", "\\u0070"));
		assertMatch(null, anyPathFilters, "abcdefghijklmnopqrstuvwxyz");
	}

	/** The key in the middle of an array, so that reads before and after the key are visible. */
	private static void assertMatch(FilterType expected, AnyPathFilters anyPathFilters, String key) {
		char[] chars = ("\"" + key + "\":").toCharArray();
		assertEquals(expected, anyPathFilters.matchPath(chars, 1, chars.length - 2), key);
		byte[] bytes = ("\"" + key + "\":").getBytes(StandardCharsets.UTF_8);
		assertEquals(expected, anyPathFilters.matchPath(bytes, 1, bytes.length - 2), key);
	}
}
