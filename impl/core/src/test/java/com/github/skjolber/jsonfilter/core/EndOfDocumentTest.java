package com.github.skjolber.jsonfilter.core;

import static com.github.skjolber.jsonfilter.test.truth.JsonFilterSubject.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.core.pp.Indent;
import com.github.skjolber.jsonfilter.core.pp.PrettyPrintingJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.RemoveWhitespaceNewlineStringJsonFilter;

/**
 * A document which is cut off, in an array with other content after it, as when an array is reused: that content must
 * never be written.
 */

public class EndOfDocumentTest {

	private static final String DOCUMENT = """
		{"a":{"b":"first value","c" : [1, true, "x\\"y"]}, "d":"second longer value",
		"e":[{"b":null},{"f":"g"}], "h":{"i":123}}""";

	/** Not an object or array. */
	private static final String STRING_DOCUMENT = """
		"some long value \\" which is cut off\"""";

	/** All the values are Z, so that they are recognized in the output. Each is longer than the documents. */
	private static final String[] PREVIOUS_CONTENT = {
		// mostly strings
		"""
		{"ZZ":"ZZZZZZZZZZZZZZZZZZZZZZ","ZZZ":"ZZZZZZZZZZ","Z":{"ZZ":["Z",{"ZZZ":"ZZZZZZZZZZZZ"}],"ZZZZ":"ZZZZZZ"},"ZZ":["ZZZZ","ZZZZZZZZ",{"Z":"ZZ"}],"ZZZZZ":"ZZZZZZZZZZZZZZZZ","Z":"ZZZ"}""",
		// mostly brackets
		"""
		[[{"Z":[{"Z":[[{"Z":"Z"}]]}]}],[{"Z":{"Z":{"Z":["Z"]}}}],[[[{"Z":[]}]]],{"Z":[{"Z":{"Z":[[["Z"]]]}}]},[[{"Z":{"Z":[{"Z":[{}]}]}}]],{"Z":{"Z":[[{"Z":["Z",{"Z":[]}]}]]}}]""",
		// with whitespace
		"""
		{ "ZZ" : [ "ZZZZ" , { "Z" : "ZZ ZZ" } ] ,
		  "ZZZ" : { "ZZ" : "ZZZZZZ ZZZZ" , "Z" : [ ] } ,
		  "Z" : "ZZZ" , "ZZZZ" : [ { "ZZ" : "Z" } , "ZZ" ] ,
		  "ZZ" : "ZZZZZZZZ" }""",
		// no structure
		"""
		ZZZ"ZZZZZZZZ"Z]ZZZZZ}ZZZZZZZZZ"ZZ,ZZZZZZ:ZZZZZ]ZZZZZZZZ"ZZZZZZ}ZZZZ,ZZZZZZZ"ZZZZZZZZZZ]ZZZZ}ZZZZZZZ"ZZZZZZ:ZZZZZZZZ"ZZZZ]ZZZZZZ}ZZZZZZZZZ"ZZZZZZ"""
	};

	private static final String[][] PATHS = {{"/a/b"}, {"/d"}, {"/a", "/x/y"}, {"/a/*", "/e/f"}, {"//b"}, {"//d", "//e"}, {"//b", "/h/i"}};

	private static final int NONE = -1;

	/** All combinations of whitespace removal, max string length and max size, without paths and with each of the paths. */
	private static List<JsonFilter> filters() {
		List<JsonFilter> filters = new ArrayList<>();
		for(boolean removeWhitespace : new boolean[] {false, true}) {
			for(int maxStringLength : new int[] {NONE, 3}) {
				for(int maxSize : new int[] {NONE, 20, 50}) {
					filters.add(newBuilder(removeWhitespace, maxStringLength, maxSize).build());

					for(String[] paths : PATHS) {
						for(int maxPathMatches : new int[] {NONE, 1}) {
							filters.add(newBuilder(removeWhitespace, maxStringLength, maxSize).withMaxPathMatches(maxPathMatches).withAnonymizePaths(paths).build());
							filters.add(newBuilder(removeWhitespace, maxStringLength, maxSize).withMaxPathMatches(maxPathMatches).withPrunePaths(paths).build());
						}
					}
				}
			}
		}
		filters.add(new RemoveWhitespaceNewlineStringJsonFilter());
		filters.add(new PrettyPrintingJsonFilter(Indent.newBuilder().build()));
		return filters;
	}

	private static DefaultJsonLogFilterBuilder newBuilder(boolean removeWhitespace, int maxStringLength, int maxSize) {
		return DefaultJsonLogFilterBuilder.newBuilder()
				.withPruneMessage("p")
				.withTruncateMessage("~")
				.withRemoveWhitespace(removeWhitespace)
				.withMaxStringLength(maxStringLength)
				.withMaxSize(maxSize);
	}

	@Test
	public void contentAfterCutOffDocumentIsNotWritten() {
		for(JsonFilter filter : filters()) {
			for(String previousContent : PREVIOUS_CONTENT) {
				assertThat(filter).doesNotWriteContentAfterCutOffDocument(DOCUMENT, previousContent, "Z");
				assertThat(filter).doesNotWriteContentAfterCutOffDocument(STRING_DOCUMENT, previousContent, "Z");
			}
		}
	}

	@Test
	public void completeDocumentIsNotAffected() {
		for(JsonFilter filter : filters()) {
			for(String previousContent : PREVIOUS_CONTENT) {
				assertThat(filter).filtersDocumentInReusedArray(DOCUMENT, previousContent);
			}
		}
	}

	@Test
	public void emptyDocumentIsAccepted() {
		// whitespace is skipped from the end of the document, but not to before it
		String[] arrays = {
			"{ \n \"ZZ\"}",
			"  \n \"ZZ\"}",
			"   \n"
		};
		for(JsonFilter filter : filters()) {
			for(String array : arrays) {
				for(int offset = 1; offset <= 2; offset++) {
					for(int length = 0; length <= 2; length++) {
						assertThat(filter).acceptsEmptyDocument(array, offset, length);
					}
				}
			}
		}
	}
}
