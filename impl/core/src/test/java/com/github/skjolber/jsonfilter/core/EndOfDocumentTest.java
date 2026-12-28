package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.DefaultJsonFilterMetrics;
import com.github.skjolber.jsonfilter.core.pp.Indent;
import com.github.skjolber.jsonfilter.core.pp.PrettyPrintingJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.RemoveWhitespaceNewlineStringJsonFilter;

/**
 * A document which is cut off, in an array with other content after it: that content must never be written.
 */

public class EndOfDocumentTest {

	private static final String DOCUMENT = "{\"a\":{\"b\":\"first value\",\"c\" : [1, true, \"x\\\"y\"]}, \"d\":\"second longer value\",\n\"e\":[{\"b\":null},{\"f\":\"g\"}], \"h\":{\"i\":123}}";

	/** Not an object or array. */
	private static final String STRING_DOCUMENT = "\"some long value \\\" which is cut off\"";

	private static final String[] FOLLOWING = {
			"ZZZ\",\"ZZ\":\"ZZZZZZZZ\",\"Z\":{\"ZZ\":[\"Z\",{}]},\"ZZ\":\"ZZZ\"}]}]}",
			"\"ZZ\",\"ZZ\" : \"ZZ\"}}}}ZZ\"]}",
			"ZZZ\"}Z]Z}Z",
			" ZZ, \"ZZ\" }]}]}"
	};

	private static List<JsonFilter> filters() {
		List<JsonFilter> filters = new ArrayList<>();
		String[][] paths = {null, {"/a/b"}, {"/d"}, {"/a", "/x/y"}, {"/a/*", "/e/f"}, {"//b"}, {"//d", "//e"}, {"//b", "/h/i"}};
		for(String[] path : paths) {
			for(int i = 0; i < 48; i++) {
				if(path == null && i >= 12) {
					break;
				}
				DefaultJsonLogFilterBuilder builder = DefaultJsonLogFilterBuilder.newBuilder().withPruneMessage("p").withTruncateMessage("~");
				if(path != null) {
					if((i / 12 & 1) == 0) {
						builder.withAnonymizePaths(path);
					} else {
						builder.withPrunePaths(path);
					}
					if(i >= 24) {
						builder.withMaxPathMatches(1);
					}
				}
				builder.withRemoveWhitespace((i & 1) != 0);
				if((i & 2) != 0) {
					builder.withMaxStringLength(3);
				}
				if(i % 12 / 4 > 0) {
					builder.withMaxSize(i % 12 / 4 == 1 ? 20 : 50);
				}
				filters.add(builder.build());
			}
		}
		filters.add(new RemoveWhitespaceNewlineStringJsonFilter());
		filters.add(new PrettyPrintingJsonFilter(Indent.newBuilder().build()));
		return filters;
	}

	@Test
	public void contentAfterDocumentIsNotWritten() {
		assertContentAfterDocumentIsNotWritten(DOCUMENT);
		assertContentAfterDocumentIsNotWritten(STRING_DOCUMENT);
	}

	private static void assertContentAfterDocumentIsNotWritten(String document) {
		for(JsonFilter filter : filters()) {
			for(String following : FOLLOWING) {
				for(int length = 1; length < document.length(); length++) {
					String array = " " + document.substring(0, length) + following;
					String message = filter + " for " + array;

					StringBuilder output = new StringBuilder();
					filter.process(array.toCharArray(), 1, length, output);
					assertWithMessage(message).that(output.toString()).doesNotContain("Z");

					output = new StringBuilder();
					filter.process(array.toCharArray(), 1, length, output, new DefaultJsonFilterMetrics());
					assertWithMessage(message).that(output.toString()).doesNotContain("Z");

					byte[] bytes = array.getBytes(StandardCharsets.UTF_8);
					ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(128);
					filter.process(bytes, 1, length, stream);
					assertWithMessage(message).that(new String(stream.toByteArray(), StandardCharsets.UTF_8)).doesNotContain("Z");

					byte[] result = filter.process(bytes, 1, length);
					if(result != null) {
						assertWithMessage(message).that(new String(result, StandardCharsets.UTF_8)).doesNotContain("Z");
					}
				}
			}
		}
	}

	@Test
	public void completeDocumentIsNotAffected() {
		for(JsonFilter filter : filters()) {
			String expected = filter.process(DOCUMENT);
			for(String following : FOLLOWING) {
				StringBuilder output = new StringBuilder();
				boolean success = filter.process((" " + DOCUMENT + following).toCharArray(), 1, DOCUMENT.length(), output);
				assertWithMessage(filter.toString()).that(success).isTrue();
				assertWithMessage(filter.toString()).that(output.toString()).isEqualTo(expected);
			}
		}
	}

	@Test
	public void emptyDocumentIsAccepted() {
		// whitespace is skipped from the end of the document, but not to before it
		for(String array : new String[] {"{ \n \"ZZ\"}", "  \n \"ZZ\"}", "   \n"}) {
			assertEmptyDocumentIsAccepted(array, 1);
			assertEmptyDocumentIsAccepted(array, 2);
		}
	}

	private static void assertEmptyDocumentIsAccepted(String array, int offset) {
		for(JsonFilter filter : filters()) {
			for(int length = 0; length <= 2; length++) {
				StringBuilder output = new StringBuilder();
				assertWithMessage(filter.toString()).that(filter.process(array.toCharArray(), offset, length, output)).isTrue();
				assertWithMessage(filter.toString()).that(output.toString().trim()).isEmpty();

				ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(128);
				assertWithMessage(filter.toString()).that(filter.process(array.getBytes(StandardCharsets.UTF_8), offset, length, stream)).isTrue();
				assertWithMessage(filter.toString()).that(new String(stream.toByteArray(), StandardCharsets.UTF_8).trim()).isEmpty();
			}
		}
	}
}
