package com.github.skjolber.jsonfilter.core.ws;

import static org.junit.Assert.assertFalse;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterMetrics;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterTest;

public class PathMaxStringLengthRemoveWhitespaceJsonFilterTest extends DefaultJsonFilterTest {

	public PathMaxStringLengthRemoveWhitespaceJsonFilterTest() throws Exception {
		super();
	}

	@Test
	public void passthrough_success() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, null, null)).hasPassthrough();
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, new String[]{PASSTHROUGH_XPATH}, new String[]{PASSTHROUGH_XPATH})).hasPassthrough();
	}
	
	@Test
	public void exception_returns_false() throws Exception {
		PathMaxStringLengthRemoveWhitespaceJsonFilter filter = new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, new String[]{PASSTHROUGH_XPATH}, new String[]{PASSTHROUGH_XPATH});
		assertFalse(filter.process(new char[] {}, 1, 1, new StringBuilder()));
		assertFalse(filter.process(new byte[] {}, 1, 1, new ResizableByteArrayOutputStream(128)));
	}

	@Test
	public void exception_leaves_output_untouched() throws Exception {
		PathMaxStringLengthRemoveWhitespaceJsonFilter filter = new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, new String[]{PASSTHROUGH_XPATH}, new String[]{PASSTHROUGH_XPATH});
		assertExceptionLeavesOutputUntouched(filter, UNTERMINATED_LAST_STRING);
	}
	
	@Test
	public void anonymize() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, new String[]{DEFAULT_PATH}, null)).hasAnonymized(DEFAULT_PATH);
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, new String[]{DEFAULT_PATH, PASSTHROUGH_XPATH},
				new String[]{PASSTHROUGH_XPATH})).hasAnonymized(DEFAULT_PATH).hasAnonymizeMetrics();
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, new String[]{DEEP_PATH1, PASSTHROUGH_XPATH},
				new String[]{PASSTHROUGH_XPATH})).hasAnonymized(DEEP_PATH1).hasAnonymizeMetrics();
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, new String[]{"/k"}, null)).hasAnonymized("/k").hasAnonymizeMetrics();
	}
	
	@Test
	public void anonymizeMaxPathMatches() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, 1, new String[]{"/key1"}, null)).hasAnonymized("/key1");
		
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, 1, new String[]{DEFAULT_PATH}, null)).hasAnonymized(DEFAULT_PATH).hasAnonymizeMetrics();
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, 2, new String[]{DEFAULT_PATH}, null)).hasAnonymized(DEFAULT_PATH).hasAnonymizeMetrics();
	}

	@Test
	public void anonymizeWildcard() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, new String[]{DEFAULT_WILDCARD_PATH}, null)).hasAnonymized(DEFAULT_WILDCARD_PATH).hasAnonymizeMetrics();
	}
	
	@Test
	public void anonymizeAny() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, new String[]{DEFAULT_ANY_PATH}, null)).hasAnonymized(DEFAULT_ANY_PATH).hasAnonymizeMetrics();
	}

	@Test
	public void prune() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, null, new String[]{DEFAULT_PATH})).hasPruned(DEFAULT_PATH).hasPruneMetrics();
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, null, new String[]{DEFAULT_PATH, PASSTHROUGH_XPATH})).hasPruned(DEFAULT_PATH).hasPruneMetrics();
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, null, new String[]{DEEP_PATH3, PASSTHROUGH_XPATH})).hasPruned(DEEP_PATH3).hasPruneMetrics();
	}
	
	@Test
	public void pruneMaxPathMatches() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, 1, null, new String[]{"/key3"})).hasPruned("/key3").hasPruneMetrics();
		
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, 1, null, new String[]{DEFAULT_PATH})).hasPruned(DEFAULT_PATH).hasPruneMetrics();
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, 2, null, new String[]{DEFAULT_PATH})).hasPruned(DEFAULT_PATH).hasPruneMetrics();
	}

	@Test
	public void pruneWildcard() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, null, new String[]{DEFAULT_WILDCARD_PATH})).hasPruned(DEFAULT_WILDCARD_PATH).hasPruneMetrics();
	}
	
	@Test
	public void pruneAny() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(-1, -1, null, new String[]{DEFAULT_ANY_PATH})).hasPruned(DEFAULT_ANY_PATH).hasPruneMetrics();
	}

	@Test
	public void maxStringLength() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(DEFAULT_MAX_STRING_LENGTH, -1, null, null)).hasMaxStringLength(DEFAULT_MAX_STRING_LENGTH).hasMaxStringLengthMetrics();
	}
	
	@Test
	public void maxStringLengthAnonymizePrune() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(DEFAULT_MAX_STRING_LENGTH, 2, new String[]{"/key1"}, new String[]{"/key3"}))
			.hasMaxStringLength(DEFAULT_MAX_STRING_LENGTH)
			.hasMaxPathMatches(2)
			.hasPruned("/key3").hasPruneMetrics()
			.hasAnonymized("/key1").hasAnonymizeMetrics();
	}

	@Test
	public void maxStringLengthTopLevelString() throws Exception {
		// a document which is a single string has no structural character after the string
		String string = " \"hello world, a long string\"\n";
		String truncated = "\"hello... + 21\"";
		PathMaxStringLengthRemoveWhitespaceJsonFilter filter = new PathMaxStringLengthRemoveWhitespaceJsonFilter(DEFAULT_MAX_STRING_LENGTH, -1, new String[]{DEFAULT_PATH},
				new String[]{PASSTHROUGH_XPATH});

		DefaultJsonFilterMetrics metrics = new DefaultJsonFilterMetrics();
		assertEquals(truncated, filter.process(string, metrics));
		assertArrayEquals(truncated.getBytes(StandardCharsets.UTF_8), filter.process(string.getBytes(StandardCharsets.UTF_8), metrics));
		assertEquals(2, metrics.getMaxStringLength());

		// a colon after the slice must not make the string look like a key
		String input = "x" + string + ":y";

		StringBuilder builder = new StringBuilder();
		assertTrue(filter.process(input.toCharArray(), 1, string.length(), builder));
		assertEquals(truncated, builder.toString());

		ResizableByteArrayOutputStream output = new ResizableByteArrayOutputStream(128);
		assertTrue(filter.process(input.getBytes(StandardCharsets.UTF_8), 1, string.length(), output));
		assertEquals(truncated, output.toString(StandardCharsets.UTF_8));
	}

	@Test
	public void anonymizeWithShortPathAndMaxStringLength() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(3, -1, new String[]{"/k"}, null))
			.hasAnonymized("/k").hasAnonymizeMetrics();
	}

	@Test
	public void pruneWithShortPathAndMaxStringLength() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(3, -1, null, new String[]{"/k"}))
			.hasPruned("/k").hasPruneMetrics();
	}

	@Test
	public void anonymizeTopWithMaxStringLength() throws Exception {
		assertThat(new PathMaxStringLengthRemoveWhitespaceJsonFilter(5, -1, new String[]{"/top"}, null))
			.hasAnonymized("/top").hasAnonymizeMetrics().hasMaxStringLengthMetrics();
	}

	@Test
	public void compactAndPrettyPrintedDocumentsGiveSameOutput() {
		String compact = "{\"a\":{\"b\":{\"c\":\"abcdefghijklmnopqrstuvwxyz\",\"d\":[1,\"x\",{}]},\"s\":\"secret\"},\"e\":[{\"f\":\"g\"},\"h\"],\"s\":\"i\"}";
		String expected = "{\"a\":{\"b\":{\"c\":\"abcde... + 21\",\"d\":[1,\"x\",{}]},\"s\":\"*\"},\"e\":[{\"f\":\"g\"},\"h\"],\"s\":\"i\"}";
		String spaced = compact.replace(",", " ,\n ").replace(":", " :\t").replace("}", "\r\n}").replace("{", "{ ");

		PathMaxStringLengthRemoveWhitespaceJsonFilter filter = new PathMaxStringLengthRemoveWhitespaceJsonFilter(5, -1, new String[] {"/a/s"}, null);
		for(String input : new String[] {compact, spaced}) {
			assertEquals(expected, filter.process(input));
			assertEquals(expected, new String(filter.process(input.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
		}
	}

	@Test
	public void skippedObjectNotClosedWithinDocument() {
		String input = "{\"a\":{\"b\":{\"c\":1}}}";
		int length = input.indexOf('}');

		PathMaxStringLengthRemoveWhitespaceJsonFilter filter = new PathMaxStringLengthRemoveWhitespaceJsonFilter(5, -1, new String[] {"/x"}, null);

		StringBuilder output = new StringBuilder("y");
		assertFalse(filter.process(input.toCharArray(), 0, length, output));
		assertEquals("y", output.toString());

		ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(16);
		stream.write('y');
		assertFalse(filter.process(input.getBytes(StandardCharsets.UTF_8), 0, length, stream));
		assertEquals(1, stream.size());
	}
}
