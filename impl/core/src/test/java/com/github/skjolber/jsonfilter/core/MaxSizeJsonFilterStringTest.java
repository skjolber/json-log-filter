package com.github.skjolber.jsonfilter.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Named.named;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.github.skjolber.jsonfilter.base.AbstractJsonFilter;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterMetrics;
import com.github.skjolber.jsonfilter.test.Generator;

/**
 * String input for {@link MaxSizeJsonFilter}, {@link MaxSizeFromEndJsonFilter} and {@link CompositeMaxSizeJsonFilter}.
 * These filters scan a String directly, without copying it to an array first, so the String methods have a scan
 * of their own. It must give the same output as the scan of characters.
 * <br><br>
 * The documents and the expected outputs are written in full, so that they can be read as they are:
 * <ul>
 *   <li>In a text block, a quote is written as it is, and each backslash of the document as two.</li>
 *   <li>In a table, the columns are separated by {@code |}, a line which starts with {@code #} is a comment,
 *       and a value within single quotes keeps the whitespace before and after it.</li>
 *   <li>Only a large document is put together, from the document with {@code %s} in it and the filler to put there.</li>
 * </ul>
 */
public class MaxSizeJsonFilterStringTest {

	/** In the output before the filter is called, to see that the filter adds to the output, and leaves it as it was if it fails. */
	private static final String OUTPUT_SO_FAR = "output so far|";

	// filler for the large documents
	private static final String NUMBERS = "1234567890,".repeat(2000);
	private static final String LETTERS = "a".repeat(20000);
	private static final String SPACES = " ".repeat(20000);

	// -----------------------------------------------------------------------
	// helpers
	// -----------------------------------------------------------------------

	/** The scan from the start, the scan from the end, and the filter which selects one of them. */
	private static AbstractJsonFilter[] maxSizeFilters(int maxSize) {
		return new AbstractJsonFilter[] {new MaxSizeJsonFilter(maxSize), new MaxSizeFromEndJsonFilter(maxSize), new CompositeMaxSizeJsonFilter(maxSize)};
	}

	/**
	 * Processes the document with all the String methods of the filter, and asserts that the output and the metrics
	 * are the same as for the character methods.
	 *
	 * @return the output, or null if the filter refuses the document
	 */
	private static String assertStringSameAsCharacters(AbstractJsonFilter filter, String json) {
		String message = filter.getClass().getSimpleName() + " with max size " + filter.getMaxSize();

		DefaultJsonFilterMetrics expectedMetrics = new DefaultJsonFilterMetrics();
		StringBuilder expectedOutput = new StringBuilder(OUTPUT_SO_FAR);
		boolean success = filter.process(json.toCharArray(), 0, json.length(), expectedOutput, expectedMetrics);
		String expected = success ? expectedOutput.substring(OUTPUT_SO_FAR.length()) : null;

		assertEquals(expected, filter.process(json), message);

		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
		assertEquals(expected, filter.process(json, metrics), message);
		assertSameMetrics(expectedMetrics, metrics, message);

		StringBuilder output = new StringBuilder(OUTPUT_SO_FAR);
		assertEquals(success, filter.process(json, output), message);
		assertEquals(expectedOutput.toString(), output.toString(), message);

		output = new StringBuilder(OUTPUT_SO_FAR);
		metrics = new DefaultJsonFilterMetrics();
		assertEquals(success, filter.process(json, output, metrics), message);
		assertEquals(expectedOutput.toString(), output.toString(), message);
		assertSameMetrics(expectedMetrics, metrics, message);

		return expected;
	}

	private static void assertSameMetrics(DefaultJsonFilterMetrics expected, DefaultJsonFilterMetrics metrics, String message) {
		assertEquals(expected.getInputSize(), metrics.getInputSize(), message);
		assertEquals(expected.getOutputSize(), metrics.getOutputSize(), message);
		assertEquals(expected.getMaxSize(), metrics.getMaxSize(), message);
	}

	/**
	 * For a valid document: asserts that the three filters give the same output, that it is within max size, and that
	 * each filter gives the same for a String as for characters.
	 *
	 * @return the output
	 */
	private static String assertSameForAllFilters(String json, int maxSize) {
		String expected = null;
		for(AbstractJsonFilter filter : maxSizeFilters(maxSize)) {
			String message = filter.getClass().getSimpleName() + " with max size " + maxSize;

			String output = assertStringSameAsCharacters(filter, json);
			assertNotNull(output, message);
			assertTrue(output.length() <= maxSize, message);
			if(expected == null) {
				expected = output;
			}
			assertEquals(expected, output, message);
		}
		return expected;
	}

	/** Asserts the output for a valid document, see {@link #assertSameForAllFilters(String, int)}. */
	private static void assertMaxSize(String json, int maxSize, String expected) {
		assertEquals(expected, assertSameForAllFilters(json, maxSize));
	}

	/** Cuts a valid document at each of its characters, see {@link #assertSameForAllFilters(String, int)}. */
	private static void assertSameForEveryMaxSize(String json) {
		for(int maxSize = 2; maxSize <= json.length(); maxSize++) {
			assertSameForAllFilters(json, maxSize);
		}
	}

	/**
	 * Max sizes for a large document: small, around half the length, where the composite filter changes the direction
	 * of the scan, and just below the length, where the scan from the end reads the least.
	 */
	private static int[] maxSizesForLargeDocument(int length) {
		return IntStream.concat(
				IntStream.of(2, 3, 4, 5, 10, 100, 1000, 4096, length / 2 - 1, length / 2, length / 2 + 1, length * 3 / 4),
				IntStream.range(length - 100, length)
			).toArray();
	}

	// -----------------------------------------------------------------------
	// valid documents, for which all the filters give the same output
	// -----------------------------------------------------------------------

	@Test
	public void closingBracketsFollowTheLastValueWhichFits() {
		String json = """
			{
			  "name" : "Alice",
			  "tags" : [ "admin", "user" ],
			  "address" : {
			    "city" : "Oslo"
			  }
			}""";

		assertMaxSize(json, 20, "{}");
		assertMaxSize(json, 50, """
			{
			  "name" : "Alice",
			  "tags" : [ "admin"]}""");
		assertMaxSize(json, 80, """
			{
			  "name" : "Alice",
			  "tags" : [ "admin", "user" ],
			  "address" : {}}""");
		assertMaxSize(json, json.length(), json);
	}

	/**
	 * The last value is kept if the closing brackets fit after it. With max size 10, a value in the root array must
	 * end with the ninth character, and with max size 5 with the fourth.
	 */
	@ParameterizedTest(name = "max size {0}: {1}")
	@CsvSource(delimiter = '|', textBlock = """
		# a string which ends before, at and after the last character which fits
		10 | [1,"aaa",2]                | [1,"aaa"]
		10 | [1,"aaaa",2]               | [1,"aaaa"]
		10 | [1,"aaaaa",2]              | [1]
		10 | [1,"aaaaa"]                | [1]
		10 | [1,"aaaaaaaaaaaaaaaa",2]   | [1]
		10 | [1,"",2,3,4]               | [1,"",2,3]
		# whitespace after the string is not kept
		10 | [1,"aaa" ,2]               | [1,"aaa"]
		10 | [1,"aaaa" ,2]              | [1,"aaaa"]
		10 | [1,"aaa"  ]                | [1,"aaa"]
		10 | [1,"aaaa" ]                | [1,"aaaa"]
		# a number ends where a comma or bracket follows
		10 | [1,234567,8]               | [1,234567]
		10 | [1,2345678,9]              | [1]
		10 | [1,23456789]               | [1]
		 5 | [1,2,3]                    | [1,2]
		 5 | [1,22,3]                   | [1]
		# whitespace after the number is kept only before a comma which fits
		10 | [1,2 ,3,4,5]               | [1,2 ,3,4]
		10 | [1,2     ,3]               | [1,2]
		10 | [1,2      ,3]              | [1,2]
		10 | [1,2      ]                | [1,2]
		10 | [1,2        ]              | [1,2]
		 5 | [1,2 ,3]                   | [1,2]
		 5 | [1,2  ]                    | [1,2]
		# an object or array within the array
		10 | [1,{"a":1},2]              | [1,{}]
		10 | [1,[2,3,4],5]              | [1,[2,3]]
		10 | [[[[[[1]]]]]]              | [[[[[]]]]]
		# field names and values
		10 | {"a":"b","c":3}            | {"a":"b"}
		10 | {"a":1,"bbbbbbb":2}        | {"a":1}
		10 | {"aaaaaaaaaaaa":1}         | {}
		# whitespace after the document is cut at max size
		10 | '[1,"aaaa"]  '             | [1,"aaaa"]
		10 | '[1,"aaa"]   '             | '[1,"aaa"] '
		10 | '[1,"a"]        '          | '[1,"a"]   '
		 5 | '[1,2]  '                  | [1,2]
		 5 | '[1]     '                 | '[1]  '
		""")
	public void lastValueAtMaxSize(int maxSize, String json, String expected) {
		assertMaxSize(json, maxSize, expected);
	}

	/**
	 * A quote ends a string unless there is an odd number of backslashes before it. Max size is 16, so the string
	 * is kept if it ends with the 15th character, as in the first document.
	 */
	@ParameterizedTest(name = "{0}")
	@CsvSource(delimiter = '|', textBlock = """
		# no backslash
		[1,"aaaaaaaaaa",2]             | [1,"aaaaaaaaaa"]
		[1,"aaaaaaaaaaa",2]            | [1]
		# one backslash: an escaped quote, so the string ends at the next quote
		[1,"aaaaaaa\\"a",2]            | [1,"aaaaaaa\\"a"]
		[1,"aaaaaaaaa\\",2"]           | [1]
		[1,"aaaaaaaaa\\"",2]           | [1]
		# two backslashes: an escaped backslash, so the string ends at the quote
		[1,"aaaaaaaa\\\\",2]           | [1,"aaaaaaaa\\\\"]
		[1,"aaaaaaaaa\\\\",2]          | [1]
		# three backslashes: an escaped backslash and an escaped quote
		[1,"aaaaa\\\\\\"a",2]          | [1,"aaaaa\\\\\\"a"]
		[1,"aaaaaaa\\\\\\",2"]         | [1]
		[1,"aaaaaaaa\\\\\\"",2]        | [1]
		# four backslashes: two escaped backslashes
		[1,"aaaaaa\\\\\\\\",2]         | [1,"aaaaaa\\\\\\\\"]
		[1,"aaaaaaa\\\\\\\\",2]        | [1]
		# five backslashes: two escaped backslashes and an escaped quote
		[1,"aaa\\\\\\\\\\"a",2]        | [1,"aaa\\\\\\\\\\"a"]
		[1,"aaaaa\\\\\\\\\\",2"]       | [1]
		[1,"aaaaaa\\\\\\\\\\"",2]      | [1]
		# the backslashes, or the quote after them, are beyond max size
		[1,"aaaaaaaaaa\\"a",2]         | [1]
		[1,"aaaaaaaaaaa\\"a",2]        | [1]
		[1,"aaaaaaaaaa\\\\",2]         | [1]
		[1,"aaaaaaaaaa\\\\\\"a",2]     | [1]
		[1,"aaaaaaaaa\\\\\\\\",2]      | [1]
		[1,"aaaaaaaa\\\\\\\\\\"a",2]   | [1]
		# in field names and values
		{"a\\"":1,"b\\\\":2,"c":3}     | {"a\\"":1}
		{"a\\"":1,"b\\\\\\"":2,"c":3}  | {"a\\"":1}
		{"a":"\\"","b":"\\\\","c":3}   | {"a":"\\""}
		""")
	public void quotesAfterBackslashesAtMaxSize16(String json, String expected) {
		assertMaxSize(json, 16, expected);
	}

	/** Every max size, so that each document is cut at each of its characters. */
	@ParameterizedTest(name = "{0}")
	@CsvSource(delimiter = '|', textBlock = """
		# objects and arrays, with whitespace, and with escaped quotes and backslashes
		[{"a\\\\" : "b\\"c" , "d" : 123 , "e":[ true,"f" ] } , {"a\\\\" : "b\\"c" , "d" : 123 , "e":[ true,"f" ] } ,1]
		[12 , "a\\\\" ,{"b\\"c" : "d\\\\\\"e" } , [ ] , "f,]" , true ]
		[1,"a\\"b","c\\\\","d\\\\\\"e","f\\\\\\\\","g\\\\\\\\\\"h",2]
		# strings which start and end like the content between strings
		["," , ": ",{",a" : "]," , " : ":""},"","," , ": ",{",a" : "]," , " : ":""},"",1]
		# several levels
		{"a":{"b":{"c":1},"d":[2,3]},"e":[{"f":null},[true,false]],"g":"h"}
		[[[[1,2],3],[4,[5,6]]],{"a":{"b":{"c":{}}}},[],{}]
		# whitespace after the document
		'{"a" : [ 1 , 2 ] , "b" : "c" }    '
		# characters outside Latin-1, for which a String has two bytes per character
		["blåbærsyltetøy",{"price":"€ 100","smile":"😀"},"日本語","abc",1]
		["abc",1,2,3,{"a":"b"},"€"]
		""")
	public void everyMaxSize(String json) {
		assertSameForEveryMaxSize(json);
	}

	/** More levels than the filters have room for to begin with, so that they must make room for more. */
	@Test
	public void everyMaxSizeForManyLevels() throws IOException {
		assertSameForEveryMaxSize(new String(Generator.generateDeepMixedStructure(100, false), StandardCharsets.UTF_8));
		assertSameForEveryMaxSize(new String(Generator.generateDeepArrayStructure(100, false), StandardCharsets.UTF_8));
	}

	private static Stream<Object> largeDocuments() {
		return Stream.of(
			named("numbers", "[%s1]".formatted(NUMBERS)),
			named("numbers in a nested array", """
				{"a":[%s{"b":[1],"c":[2,3]}]}""".formatted(NUMBERS)),
			named("string value", """
				[1,"%s",2]""".formatted(LETTERS)),
			named("field name", """
				{"%s":1}""".formatted(LETTERS)),
			named("number", "[%s]".formatted("1".repeat(20000))),
			named("whitespace before a value", "[1,%s2,3]".formatted(SPACES)),
			named("whitespace before a comma", "[1%s,2]".formatted(SPACES)),
			named("whitespace before the end of the array", "[1%s]".formatted(SPACES)),
			named("whitespace after the document", """
				{"a":1}%s""".formatted(SPACES)),
			named("string value of escaped quotes", """
				[1,"%s"]""".formatted("\\\"".repeat(10000))),
			named("string value with escaped quotes, between objects", """
				[{"a":1},"%s",{"b":2},3]""".formatted("x\\\"y".repeat(1500))),
			named("string value with escaped quotes, in the last object", """
				[{"a":1},{"key" : "%s"}]""".formatted("x\\\"y".repeat(1500))),
			named("objects with whitespace and escapes", "[%s1]".formatted("""
				{"a\\\\" : "b\\"c" , "d" : 123 , "e":[ true,"f" ] } ,""".repeat(200))),
			named("strings which start and end like the content between strings", "[%s1]".formatted("""
				"," , ": ",{",a" : "]," , " : ":""},"",""".repeat(200))),
			named("511 levels", "[".repeat(511) + "]".repeat(511)),
			// a String has one byte per character if all its characters are within Latin-1, otherwise two
			named("not Latin-1 at the start", """
				["€",%s1]""".formatted(NUMBERS)),
			named("not Latin-1 at the end", """
				[%s"€"]""".formatted(NUMBERS)),
			named("Latin-1, but not ASCII", """
				["ø",%s"ø"]""".formatted(NUMBERS)),
			named("two characters for each code point", "[%s1]".formatted("""
				"😀",""".repeat(2000)))
		);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("largeDocuments")
	public void largeDocument(String json) {
		for(int maxSize : maxSizesForLargeDocument(json.length())) {
			assertSameForAllFilters(json, maxSize);
		}
	}

	/** A document with too many levels is refused, the same for a String as for characters. */
	@ParameterizedTest
	@ValueSource(ints = {1000, 10000})
	public void tooManyLevelsAreRefused(int levels) {
		String json = "[".repeat(levels) + "]".repeat(levels);
		for(AbstractJsonFilter filter : maxSizeFilters(json.length() - 1)) {
			assertNull(assertStringSameAsCharacters(filter, json), filter.getClass().getSimpleName());
		}
	}

	// -----------------------------------------------------------------------
	// documents which are not cut as above
	// -----------------------------------------------------------------------

	private static Stream<Object> documentsAfterWhitespace() {
		return Stream.of(
			"""
			\s[1,2,3]""",
			"""
			\n\t\s[{"a" : "b,c" , "d":[1,2, 3]},"a string value",4 ]""",
			// more whitespace than document
			"""
			\s\s\s\s\s\s\s\s[1,2]""",
			named("40 line feeds before an array", """
				%s[{"a" : [1,"b"]}, 12,12,12,12,3 ]""".formatted("\n".repeat(40))),
			named("20000 spaces before an array", "%s[1,2]".formatted(SPACES)),
			// only whitespace, which is not a document
			"   ",
			named("20000 spaces", SPACES)
		);
	}

	/**
	 * Whitespace before the document counts towards max size. The composite filter then scans from the end only
	 * if there is room for brackets after the whitespace, so that it gives the same as the scan from the start
	 * for all max sizes.
	 */
	@ParameterizedTest(name = "{0}")
	@MethodSource("documentsAfterWhitespace")
	public void whitespaceBeforeTheDocument(String json) {
		int length = json.length();
		int[] maxSizes = length < 1000 ? IntStream.rangeClosed(2, length).toArray() : maxSizesForLargeDocument(length);
		for(int maxSize : maxSizes) {
			String output = assertStringSameAsCharacters(new CompositeMaxSizeJsonFilter(maxSize), json);
			assertEquals(output, assertStringSameAsCharacters(new MaxSizeJsonFilter(maxSize), json), "max size " + maxSize);
		}
	}

	private static Stream<Object> singleValues() {
		return Stream.of(
			"\"a string value\"",
			" \n\"a string value after whitespace\"",
			"12345678901234567890",
			"\t-12345678901234567890",
			"true",
			"false",
			"null",
			named("string of 20000 characters", "\"%s\"".formatted(LETTERS)),
			named("number before 20000 spaces", "1%s".formatted(SPACES)),
			named("number after 20000 spaces", "%s1".formatted(SPACES))
		);
	}

	/**
	 * A document which is not an object or array cannot be cut to a smaller valid document, so the filters
	 * return the String they got, not a copy of it.
	 */
	@ParameterizedTest(name = "{0}")
	@MethodSource("singleValues")
	public void singleValueIsReturnedAsItIs(String json) {
		for(int maxSize : new int[] {2, 3, 10, json.length() - 1}) {
			for(AbstractJsonFilter filter : maxSizeFilters(maxSize)) {
				assertSame(json, filter.process(json));

				DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
				assertSame(json, filter.process(json, metrics));
				assertEquals(json.length(), metrics.getInputSize());
				assertEquals(json.length(), metrics.getOutputSize());
				assertEquals(0, metrics.getMaxSize());

				assertEquals(json, assertStringSameAsCharacters(filter, json));
			}
		}
	}

	// -----------------------------------------------------------------------
	// subclasses, which decide whether to constrain a document
	// -----------------------------------------------------------------------

	private static MaxSizeJsonFilter fromStart(int maxSize, boolean mustConstrain) {
		return new MaxSizeJsonFilter(maxSize) {
			@Override
			protected boolean mustConstrainMaxSize(int length) {
				return mustConstrain;
			}
		};
	}

	private static MaxSizeFromEndJsonFilter fromEnd(int maxSize, boolean mustConstrain) {
		return new MaxSizeFromEndJsonFilter(maxSize) {
			@Override
			protected boolean mustConstrainMaxSize(int length) {
				return mustConstrain;
			}
		};
	}

	private static CompositeMaxSizeJsonFilter composite(int maxSize, boolean mustConstrain) {
		return new CompositeMaxSizeJsonFilter(maxSize) {
			@Override
			protected boolean mustConstrainMaxSize(int length) {
				return mustConstrain;
			}
		};
	}

	/** The document is longer than max size, but the subclass does not constrain it. */
	@Test
	public void subclassWhichDoesNotConstrain() {
		String json = "[1,2]";
		for(AbstractJsonFilter filter : new AbstractJsonFilter[] {fromStart(3, false), fromEnd(3, false)}) {
			assertSame(json, filter.process(json));

			DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
			assertSame(json, filter.process(json, metrics));
			assertEquals(5, metrics.getInputSize());
			assertEquals(5, metrics.getOutputSize());
			assertEquals(0, metrics.getMaxSize());

			assertEquals(json, assertStringSameAsCharacters(filter, json));
		}
	}

	/** The document fits, but the subclass constrains it. The String methods leave such a document to the character methods. */
	@Test
	public void subclassWhichConstrainsDocumentWhichFits() {
		String json = "[1,2]";
		for(int maxSize : new int[] {5, 6, 100}) {
			assertEquals(json, assertStringSameAsCharacters(fromEnd(maxSize, true), json));
			assertStringSameAsCharacters(fromStart(maxSize, true), json);
		}
	}

	/**
	 * Without a max size, max size is the largest integer, so there cannot be an output buffer of that size.
	 * Every document fits, also for a subclass which constrains documents which fit.
	 */
	@Test
	public void unlimitedSize() {
		for(CompositeMaxSizeJsonFilter filter : new CompositeMaxSizeJsonFilter[] {composite(-1, true), composite(Integer.MAX_VALUE - 1, true), new CompositeMaxSizeJsonFilter(-1)}) {
			for(String json : new String[] {"{}", "[1,\"a\"]", "1", " [1]", ""}) {
				assertEquals(json, filter.process(json));
				assertEquals(json, filter.process(json, new DefaultJsonFilterMetrics()));

				StringBuilder output = new StringBuilder();
				assertTrue(filter.process(json, output));
				assertEquals(json, output.toString());
			}
		}
	}

	// -----------------------------------------------------------------------
	// documents which are not valid
	// -----------------------------------------------------------------------

	private static void assertCompositeMaxSize(String json, int maxSize, String expected) {
		CompositeMaxSizeJsonFilter filter = new CompositeMaxSizeJsonFilter(maxSize);
		assertEquals(expected, filter.process(json));
		assertEquals(expected, filter.process(json.toCharArray()));

		byte[] bytes = filter.process(json.getBytes(StandardCharsets.UTF_8));
		assertEquals(expected, bytes != null ? new String(bytes, StandardCharsets.UTF_8) : null);
	}

	/**
	 * The composite filter scans from the start if the document is at least twice max size, otherwise from the end.
	 * The direction shows if there is content after the end of the root object: the scan from the start refuses
	 * the document, the scan from the end cuts it.
	 */
	@Test
	public void contentAfterEndOfDocumentInBothDirections() {
		String thirteenCharacters = "{}\"long text\"";
		assertCompositeMaxSize(thirteenCharacters, 6, null);
		assertCompositeMaxSize(thirteenCharacters, 7, "{}\"long");

		String fourteenCharacters = "{}\"longer one\"";
		assertCompositeMaxSize(fourteenCharacters, 7, null);
		assertCompositeMaxSize(fourteenCharacters, 8, "{}\"longe");
	}

	/**
	 * Content after the end of the root object or array. The output, if any, is never longer than max size, and is
	 * the same for a String as for characters and bytes.
	 */
	@ParameterizedTest(name = "{0}")
	@CsvSource(delimiter = '|', textBlock = """
		{]]\\"{
		[1]"a string after the end of the array"
		{}"\\"a string which starts with an escaped quote, after the end of the object"
		[]]]]]]]]]]]]]]]text after the end of the array
		[1]]]"a string after the end of the array",1
		""")
	public void contentAfterEndOfDocument(String json) {
		for(int maxSize = 2; maxSize < json.length(); maxSize++) {
			for(AbstractJsonFilter filter : maxSizeFilters(maxSize)) {
				String message = filter.getClass().getSimpleName() + " with max size " + maxSize;

				String output = assertStringSameAsCharacters(filter, json);
				assertTrue(output == null || output.length() <= maxSize, message);

				byte[] bytes = filter.process(json.getBytes(StandardCharsets.UTF_8));
				assertEquals(output, bytes != null ? new String(bytes, StandardCharsets.UTF_8) : null, message);
			}
		}
	}

	/**
	 * Documents which end too early: within a number, string, field name or escape, or before the closing brackets.
	 * The output is not necessarily the same as for characters, but if there is any, it is never longer than max size.
	 */
	@ParameterizedTest(name = "{0}")
	@CsvSource(delimiter = '|', textBlock = """
		[12
		[12 ,
		[12 , "a
		[12 , "a\\
		[12 , "a\\\\
		[12 , "a\\\\"
		[12 , "a\\\\" ,
		[12 , "a\\\\" ,{
		[12 , "a\\\\" ,{"b\\
		[12 , "a\\\\" ,{"b\\"
		[12 , "a\\\\" ,{"b\\"c"
		[12 , "a\\\\" ,{"b\\"c" :
		[12 , "a\\\\" ,{"b\\"c" : "d\\\\
		[12 , "a\\\\" ,{"b\\"c" : "d\\\\\\
		[12 , "a\\\\" ,{"b\\"c" : "d\\\\\\"e
		[12 , "a\\\\" ,{"b\\"c" : "d\\\\\\"e" }
		[12 , "a\\\\" ,{"b\\"c" : "d\\\\\\"e" } , [
		[12 , "a\\\\" ,{"b\\"c" : "d\\\\\\"e" } , [ ] , "f,
		[12 , "a\\\\" ,{"b\\"c" : "d\\\\\\"e" } , [ ] , "f,]" , tr
		[12 , "a\\\\" ,{"b\\"c" : "d\\\\\\"e" } , [ ] , "f,]" , true
		# with whitespace after the last character
		'[12 , "a\\\\" ,{"b\\"c" : "d\\\\\\"e     '
		'[12 , "a\\\\" ,{"b\\"c" : "d\\\\\\"e" } , [ ] , "f,]" , true     '
		""")
	public void truncatedDocument(String json) {
		for(int maxSize = 2; maxSize < json.length(); maxSize++) {
			for(AbstractJsonFilter filter : maxSizeFilters(maxSize)) {
				String message = filter.getClass().getSimpleName() + " with max size " + maxSize;

				String output = filter.process(json);
				assertTrue(output == null || output.length() <= maxSize, message);

				StringBuilder builder = new StringBuilder(OUTPUT_SO_FAR);
				boolean success = filter.process(json, builder);
				assertEquals(output != null, success, message);
				assertEquals(success ? OUTPUT_SO_FAR + output : OUTPUT_SO_FAR, builder.toString(), message);
			}
		}
	}

	/**
	 * A string which does not end. The scan from the start does not read beyond max size, so it does not see that,
	 * and drops the string as too long. The scan from the end does not find the start of the string, and refuses
	 * the document.
	 */
	@Test
	public void unterminatedString() {
		String json = "\n[\"aaaaaaaaaaaaaaaaaaaa,1,2,3]";
		assertEquals("\n[]", new MaxSizeJsonFilter(20).process(json));
		assertNull(new MaxSizeFromEndJsonFilter(20).process(json));
		assertNull(new CompositeMaxSizeJsonFilter(20).process(json));

		// the only quote which could end the string is escaped
		String escaped = """
			[1,"aaaaaaaa\\",2,3,4,5,6,7,8,9,10]""";
		assertEquals("[1]", new MaxSizeJsonFilter(16).process(escaped));
		assertEquals("[1]", new CompositeMaxSizeJsonFilter(16).process(escaped));
	}

	// -----------------------------------------------------------------------
	// metrics which fail
	// -----------------------------------------------------------------------

	/** The callbacks which the max size filters call for a document which is cut, in this order. */
	private enum MetricsCallback {
		ON_INPUT, ON_MAX_SIZE, ON_OUTPUT
	}

	/** Metrics which add up the sizes as usual, and then throw an exception in one of the callbacks. */
	private static class FailingMetrics extends DefaultJsonFilterMetrics {

		private final MetricsCallback failing;

		private FailingMetrics(MetricsCallback failing) {
			this.failing = failing;
		}

		@Override
		public void onInput(int size) {
			super.onInput(size);
			failIf(MetricsCallback.ON_INPUT);
		}

		@Override
		public void onMaxSize(int size) {
			super.onMaxSize(size);
			failIf(MetricsCallback.ON_MAX_SIZE);
		}

		@Override
		public void onOutput(int size) {
			super.onOutput(size);
			failIf(MetricsCallback.ON_OUTPUT);
		}

		private void failIf(MetricsCallback callback) {
			if(callback == failing) {
				throw new IllegalStateException("Metrics fail in " + callback);
			}
		}
	}

	/**
	 * The String methods call the metrics when the output is ready. If the metrics throw an exception there is no
	 * output, as for any other failure.
	 * <br><br>
	 * This guards against a filter which handles the exception by starting over, for example by passing the document
	 * on to the character methods as if the String scan could not handle it. The metrics would then get the same
	 * document twice, so the test checks that the input size is that of one document.
	 */
	@ParameterizedTest
	@EnumSource(MetricsCallback.class)
	public void failingMetricsGetTheDocumentOnce(MetricsCallback failing) {
		String json = "[1,2,3,4,5,6,7,8,9]";
		for(AbstractJsonFilter filter : maxSizeFilters(10)) {
			FailingMetrics metrics = new FailingMetrics(failing);
			assertNull(filter.process(json, metrics));
			assertEquals(json.length(), metrics.getInputSize());

			metrics = new FailingMetrics(failing);
			StringBuilder output = new StringBuilder(OUTPUT_SO_FAR);
			assertFalse(filter.process(json, output, metrics));
			assertEquals(OUTPUT_SO_FAR, output.toString());
			assertEquals(json.length(), metrics.getInputSize());
		}
	}
}
