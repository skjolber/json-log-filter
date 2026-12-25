package com.github.skjolber.jsonfilter.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.apache.commons.io.IOUtils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterMetrics;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterTest;
import com.github.skjolber.jsonfilter.test.Generator;
import com.github.skjolber.jsonfilter.test.cache.MaxSizeJsonFilterPair.MaxSizeJsonFilterFunction;

public class AnyPathMaxSizeJsonFilterTest extends DefaultJsonFilterTest {
	
	private static class MustContrainAnyPathMaxSizeJsonFilter extends AnyPathMaxSizeJsonFilter {

		public MustContrainAnyPathMaxSizeJsonFilter(int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes,
				String pruneMessage, String anonymizeMessage, String truncateMessage) {
			super(maxSize, maxPathMatches, anonymizes, prunes, pruneMessage, anonymizeMessage, truncateMessage);
		}

		public MustContrainAnyPathMaxSizeJsonFilter(int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes) {
			super(maxSize, maxPathMatches, anonymizes, prunes);
		}

		@Override
		protected boolean mustConstrainMaxSize(int length) {
			return true;
		}
	};
	
	public AnyPathMaxSizeJsonFilterTest() throws Exception {
		super();
	}

	/**
	 * Filter through each entry point, and check the output and what the metrics count.
	 */

	private static void assertOutputAndMetrics(JsonFilter filter, String json, String expected, int anonymize, int prune, int maxStringLength, int maxSize) {
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		DefaultJsonFilterMetrics[] metrics = {new DefaultJsonFilterMetrics(), new DefaultJsonFilterMetrics(), new DefaultJsonFilterMetrics(), new DefaultJsonFilterMetrics()};

		assertEquals(expected, filter.process(json, metrics[0]));
		assertEquals(expected, new String(filter.process(bytes, metrics[1]), StandardCharsets.UTF_8));

		StringBuilder builder = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), builder, metrics[2]));
		assertEquals(expected, builder.toString());

		ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(32);
		assertTrue(filter.process(bytes, 0, bytes.length, stream, metrics[3]));
		assertEquals(expected, stream.toString());

		for(DefaultJsonFilterMetrics m : metrics) {
			assertEquals(json.length(), m.getInputSize());
			assertEquals(expected.length(), m.getOutputSize());
			assertEquals(anonymize, m.getAnonymize());
			assertEquals(prune, m.getPrune());
			assertEquals(maxStringLength, m.getMaxStringLength());
			assertEquals(maxSize, m.getMaxSize());
		}

		// without metrics
		assertEquals(expected, filter.process(json));
		assertEquals(expected, filter.process(json, (JsonFilterMetrics)null));
		assertEquals(expected, new String(filter.process(bytes), StandardCharsets.UTF_8));
		assertEquals(expected, new String(filter.process(bytes, (JsonFilterMetrics)null), StandardCharsets.UTF_8));
	}

	@Test
	@ResourceLock(value = "jackson")
	public void testMaxSize() throws IOException {
		validate("/json/maxSize/cve2006.json.gz.json", (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, null, new String[] {"//CVE_data_meta"}));
	}
	
	@Test
	public void testDeepStructure() throws IOException {
		validateDeepStructure( (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[] {ANY_PASSTHROUGH_XPATH}, null));
	}
	
	@Test
	public void passthrough_success() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, null, null);
		
		maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{ANY_PASSTHROUGH_XPATH}, new String[]{ANY_PASSTHROUGH_XPATH});
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{ANY_PASSTHROUGH_XPATH}, new String[]{ANY_PASSTHROUGH_XPATH})).hasPassthrough();
	}

	@Test
	public void testNonStructuralIsKept() {
		// there is no smaller valid document
		AnyPathMaxSizeJsonFilter filter = new AnyPathMaxSizeJsonFilter(2, -1, new String[]{"//a"}, null);
		for(String json : new String[] {"\"abc\"", "-1.5e3", "123456", "true", "false", "null"}) {
			assertEquals(json, filter.process(json));
			assertEquals(json, new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
		}
	}
	
	@Test
	public void anonymize() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{DEFAULT_ANY_PATH}, null);
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{DEFAULT_ANY_PATH}, null)).hasAnonymized(DEFAULT_ANY_PATH).hasAnonymizeMetrics();
	}
	
	@Test
	public void anonymizeMaxPathMatches() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, 1, new String[]{DEFAULT_ANY_PATH}, null);
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, 1, new String[]{DEFAULT_ANY_PATH}, null)).hasAnonymized(DEFAULT_ANY_PATH).hasAnonymizeMetrics();
		
		maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, 2, new String[]{DEFAULT_ANY_PATH}, null);
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, 2, new String[]{DEFAULT_ANY_PATH}, null)).hasAnonymized(DEFAULT_ANY_PATH).hasAnonymizeMetrics();
	}

	@Test
	public void prune() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, null, new String[]{DEFAULT_ANY_PATH});
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, -1, null, new String[]{DEFAULT_ANY_PATH})).hasPruned(DEFAULT_ANY_PATH).hasPruneMetrics();
	}
	
	@Test
	public void pruneMaxPathMatches() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, 1, null, new String[]{DEFAULT_ANY_PATH});
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, 1, null, new String[]{DEFAULT_ANY_PATH})).hasPruned(DEFAULT_ANY_PATH).hasPruneMetrics();
		
		maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, 2, null, new String[]{DEFAULT_ANY_PATH});
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, 2, null, new String[]{DEFAULT_ANY_PATH})).hasPruned(DEFAULT_ANY_PATH).hasPruneMetrics();
	}

	@Test
	public void exception_returns_false() throws Exception {
		AnyPathMaxSizeJsonFilter filter = new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{DEFAULT_ANY_PATH}, new String[]{DEFAULT_ANY_PATH});
		assertFalse(filter.process(new char[] {}, 1, 1, new StringBuilder()));
		assertFalse(filter.process(new byte[] {}, 1, 1, new ResizableByteArrayOutputStream(128)));
	}

	@Test
	public void anonymizeObjectValue() throws Exception {
		// Triggers anonymizeSubtree when matched any-path key has an object/array value + maxSize active
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{"//key2"}, null);
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(200, -1, new String[]{"//key2"}, null)).hasAnonymized("//key2");

		maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, null, new String[]{"//key2"});
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(200, -1, null, new String[]{"//key2"})).hasPruned("//key2");
	}

	@Test
	public void testGrowSquareBrackets() throws Exception {
		// 35 levels of nesting forces the filter's bracket-tracking array to grow beyond its initial capacity.
		// An any-path filter is used so all nested objects are traversed rather than skipped.
		byte[] jsonBytes = Generator.generateDeepObjectStructure(35, "x".repeat(500), false);
		String json = new String(jsonBytes, StandardCharsets.UTF_8);

		MustContrainAnyPathMaxSizeJsonFilter filter = new MustContrainAnyPathMaxSizeJsonFilter(400, -1, new String[]{"//targetKey"}, null);
		assertNotNull(filter.process(json.toCharArray(), 0, json.length(), new StringBuilder()));

		assertNotNull(filter.process(jsonBytes));
	}

	@Test
	public void testNonStringValuesWithMaxSize() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{"//boolKey"}, null);
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{"//boolKey"}, null)).hasAnonymized("//boolKey").hasAnonymizeMetrics();

		MaxSizeJsonFilterFunction maxSizeNull = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{"//nullKey"}, null);
		assertThat(maxSizeNull, new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{"//nullKey"}, null)).hasAnonymized("//nullKey").hasAnonymizeMetrics();

		MaxSizeJsonFilterFunction maxSizeFalse = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{"//falseKey"}, null);
		assertThat(maxSizeFalse, new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{"//falseKey"}, null)).hasAnonymized("//falseKey").hasAnonymizeMetrics();

		MaxSizeJsonFilterFunction maxSizeNum = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{"//numKey"}, null);
		assertThat(maxSizeNum, new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{"//numKey"}, null)).hasAnonymized("//numKey").hasAnonymizeMetrics();

		MaxSizeJsonFilterFunction maxSizePruneBool = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, null, new String[]{"//boolKey"});
		assertThat(maxSizePruneBool, new AnyPathMaxSizeJsonFilter(-1, -1, null, new String[]{"//boolKey"})).hasPruned("//boolKey").hasPruneMetrics();
	}

	@Test
	public void testPruneMessageDoesNotFit() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, null, new String[]{"//k"});
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, -1, null, new String[]{"//k"})).hasPruned("//k").hasPruneMetrics();
	}

	@Test
	public void testAnonMessageDoesNotFit() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{"//k"}, null);
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{"//k"}, null)).hasAnonymized("//k").hasAnonymizeMetrics();
	}

	@Test
	public void testPruneObjectValueWithMaxSize() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, null, new String[]{"//k"});
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, -1, null, new String[]{"//k"})).hasPruned("//k").hasPruneMetrics();
	}

	@Test
	public void testAnonObjectValueWithMaxSize() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{"//k"}, null);
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{"//k"}, null)).hasAnonymized("//k").hasAnonymizeMetrics();
	}

	@Test
	public void testPruneWithRemoveLastFilter() throws Exception {
		// Exercises the "remove last filter" path when the pruned value pushes output beyond maxSize
		MustContrainAnyPathMaxSizeJsonFilter filter =
			new MustContrainAnyPathMaxSizeJsonFilter(15, -1, null, new String[]{"//k"}, "X", "X", "X");
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/shortKey/objectKLongN.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals("{\"k\":X,\"n\":\"v\"}", charOutput.toString());
		byte[] byteResult = filter.process(jsonBytes);
		assertNotNull(byteResult);
		assertEquals("{\"k\":X,\"n\":\"v\"}", new String(byteResult, StandardCharsets.UTF_8));
	}

	@Test
	public void testAnonWithRemoveLastFilter() throws Exception {
		// Exercises the "remove last filter" path when the anonymized value pushes output beyond maxSize
		MustContrainAnyPathMaxSizeJsonFilter filter =
			new MustContrainAnyPathMaxSizeJsonFilter(15, -1, new String[]{"//k"}, null, "X", "X", "X");
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/shortKey/objectKLongN.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals("{\"k\":X,\"n\":\"v\"}", charOutput.toString());
		byte[] byteResult = filter.process(jsonBytes);
		assertNotNull(byteResult);
		assertEquals("{\"k\":X,\"n\":\"v\"}", new String(byteResult, StandardCharsets.UTF_8));
	}

	@Test
	public void testMaxSizeWithinAnonymizedSubtree() throws Exception {
		// max size reached within an anonymized subtree: the value which does not fit is left out, not kept as-is
		for(String path : new String[] {"//secret", "//card"}) {
			MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{path}, null);
			assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{path}, null)).hasAnonymized(path);
		}

		// an anonymize message longer than string values, which the directory tests do not use
		String strings = readResource("/json/text/anonymizeMaxSize/objectCardStringsOther.json");
		int[] maxSizes = new int[] {20, 28, 37};
		String[] expected = new String[] {"{\"card\":{}}", "{\"card\":{}}", "{\"card\":{\"pin\":\"ANONYMIZED\"}}"};
		for(int i = 0; i < maxSizes.length; i++) {
			AnyPathMaxSizeJsonFilter filter = new AnyPathMaxSizeJsonFilter(maxSizes[i], -1, new String[]{"//card"}, null, "\"[removed]\"", "\"ANONYMIZED\"", "... + ");
			assertEquals(expected[i], filter.process(strings));
			assertEquals(expected[i], new String(filter.process(strings.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
		}
	}

	@Test
	public void testDocumentFitsAfterAnonymizing() throws Exception {
		for(String path : new String[] {"//password", "//key"}) {
			MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{path}, null);
			assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{path}, null)).hasAnonymized(path);
		}

		// the filter must not read beyond the given length, here into an unterminated string
		String json = readResource("/json/text/anonymizeMaxSize/objectUserPassword.json");
		String padded = "]]}}\"" + json + "\"x";
		AnyPathMaxSizeJsonFilter filter = new AnyPathMaxSizeJsonFilter(26, -1, new String[]{"//password"}, null);

		StringBuilder builder = new StringBuilder();
		assertTrue(filter.process(padded.toCharArray(), 5, json.length(), builder));
		assertEquals("{\"user\":{\"password\":\"*\"}}", builder.toString());

		byte[] bytes = filter.process(padded.getBytes(StandardCharsets.UTF_8), 5, json.length());
		assertNotNull(bytes);
		assertEquals("{\"user\":{\"password\":\"*\"}}", new String(bytes, StandardCharsets.UTF_8));
	}

	@Test
	public void testMustConstrainFalseCallsSuper() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{"//k"}, null);
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{"//k"}, null)).hasAnonymized("//k").hasAnonymizeMetrics();
	}

	@Test
	public void testExceptionInRangesReturnsFalse() throws Exception {
		// An invalid input offset causes the filter to return false rather than throw.
		MustContrainAnyPathMaxSizeJsonFilter filter =
			new MustContrainAnyPathMaxSizeJsonFilter(100, -1, new String[]{"//k"}, null);
		assertFalse(filter.process(new char[]{}, 1, 1, new StringBuilder()));
		assertFalse(filter.process(new byte[]{}, 1, 1, new ResizableByteArrayOutputStream(128)));
	}

	@Test
	public void testPathMatchesExhaustedLargeMaxSize() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, 1, new String[]{"//k"}, null);
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, 1, new String[]{"//k"}, null)).hasAnonymized("//k").hasAnonymizeMetrics();
	}

	@Test
	public void testPathMatchesExhaustedSmallMaxSize() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, 1, new String[]{"//k"}, null);
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, 1, new String[]{"//k"}, null)).hasAnonymized("//k").hasAnonymizeMetrics();
	}

	@Test
	public void testMaxSizeLimitReachedAfterMatch() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{"//k"}, null);
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{"//k"}, null)).hasAnonymized("//k").hasAnonymizeMetrics();
	}

	@Test
	public void testRangesMaxSizeBreakLoopOnOpenBracket() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, 1, null, new String[]{"//k"});
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, 1, null, new String[]{"//k"})).hasPruned("//k").hasPruneMetrics();
	}

	@Test
	public void testRangesMaxSizeGrowSquareBrackets() throws Exception {
		// With pathMatches=1, matching "k" hands off to rangesMaxSize for the remainder.
		// The deep nesting (35 levels) forces the bracket-tracking array in rangesMaxSize to grow.
		// maxSize must be <= json.length() so that maxSizeLimit < maxReadLimit when pathMatches
		// reaches 0, ensuring rangesMaxSize is called rather than the path-only shortcut.
		byte[] jsonBytes = Generator.generateObjectWithShallowKeyAndDeepValue(35, "k", "v", "deep", false);
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		String expectedJson = json.replace("\"v\"", "\"*\"");

		MustContrainAnyPathMaxSizeJsonFilter filter =
			new MustContrainAnyPathMaxSizeJsonFilter(json.length(), 1, new String[]{"//k"}, null);

		StringBuilder sb = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), sb));
		assertEquals(expectedJson, sb.toString());

		byte[] result = filter.process(jsonBytes);
		assertNotNull(result);
		assertEquals(expectedJson, new String(result, StandardCharsets.UTF_8));
	}

	@Test
	public void testPathOnlyModeWhenMatchesExhaustedAndLimitExpanded() throws Exception {
		// When the last path match is consumed (pathMatches reaches 0) and the preceding
		// operation has pushed maxSizeLimit to meet or exceed maxReadLimit, the filter
		// switches to "keep rest of document" mode: remaining bytes are appended as-is.
		// JSON: {"k":"longlonglong","n":"v"} (28 chars), maxSize=16, pathMatches=1, prune "//k".
		// After { reduces limit to 15 and pruning "longlonglong" (14 chars) saves 13 bytes,
		// maxSizeLimit becomes 28 = maxReadLimit, triggering the early return at pathMatches=0.
		MustContrainAnyPathMaxSizeJsonFilter filter =
			new MustContrainAnyPathMaxSizeJsonFilter(16, 1, null, new String[]{"//k"}, "X", "X", "X");

		String json = "{\"k\":\"longlonglong\",\"n\":\"v\"}";
		char[] chars = json.toCharArray();
		StringBuilder sb = new StringBuilder();
		assertTrue(filter.process(chars, 0, chars.length, sb));
		assertEquals("{\"k\":X,\"n\":\"v\"}", sb.toString());

		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		byte[] result = filter.process(bytes);
		assertNotNull(result);
		assertEquals("{\"k\":X,\"n\":\"v\"}", new String(result, StandardCharsets.UTF_8));
	}


	@Test
	public void testPathOnlyModeAfterPruneExpandsLimit() throws Exception {
		// When pruning a large value causes maxSizeLimit to reach maxReadLimit, the filter
		// transitions to path-only mode: remaining content is passed through with only path
		// filtering applied (no size truncation).
		// JSON: {"k":"longlonglong","n":"v"} (28 chars), maxSize=16, prune "//k" with message "X".
		// After { reduces limit to 15 and pruning "longlonglong" (14 chars) saves 13 bytes,
		// maxSizeLimit reaches 28 = maxReadLimit, triggering path-only mode for the tail.
		MustContrainAnyPathMaxSizeJsonFilter filter =
			new MustContrainAnyPathMaxSizeJsonFilter(16, -1, null, new String[]{"//k"}, "X", "X", "X");

		String json = "{\"k\":\"longlonglong\",\"n\":\"v\"}";
		char[] chars = json.toCharArray();
		StringBuilder sb = new StringBuilder();
		assertTrue(filter.process(chars, 0, chars.length, sb));
		assertEquals("{\"k\":X,\"n\":\"v\"}", sb.toString());

		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		byte[] result = filter.process(bytes);
		assertNotNull(result);
		assertEquals("{\"k\":X,\"n\":\"v\"}", new String(result, StandardCharsets.UTF_8));
	}

	@Test
	public void testPruneMessagesLongerThanValues() throws Exception {
		// The document fits within max size, but the output does not: each prune message is
		// longer than the value it replaces (46 chars in, 96 chars out without max size).
		// The document is not filtered again: what is written is cut from the end.
		String json = "[{\"id\":0},{\"id\":0},{\"id\":0},{\"id\":0},{\"id\":0}]";
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);

		AnyPathMaxSizeJsonFilter filter = new AnyPathMaxSizeJsonFilter(json.length(), -1, null, new String[]{"//id"});
		StringBuilder sb = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), sb));
		assertEquals("[{\"id\":\"[removed]\"},{\"id\":\"[removed]\"},{}]", sb.toString());

		byte[] result = filter.process(bytes);
		assertNotNull(result);
		assertEquals("[{\"id\":\"[removed]\"},{\"id\":\"[removed]\"},{}]", new String(result, StandardCharsets.UTF_8));

		// the metrics count the two prunes which are left, and the input from within the third object
		assertOutputAndMetrics(filter, json, "[{\"id\":\"[removed]\"},{\"id\":\"[removed]\"},{}]", 0, 2, 0, 26);

		// the same for a max size which is larger than the document
		filter = new AnyPathMaxSizeJsonFilter(60, -1, null, new String[]{"//id"});
		sb = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), sb));
		assertEquals("[{\"id\":\"[removed]\"},{\"id\":\"[removed]\"},{\"id\":\"[removed]\"}]", sb.toString());

		result = filter.process(bytes);
		assertNotNull(result);
		assertEquals("[{\"id\":\"[removed]\"},{\"id\":\"[removed]\"},{\"id\":\"[removed]\"}]", new String(result, StandardCharsets.UTF_8));

		assertOutputAndMetrics(filter, json, "[{\"id\":\"[removed]\"},{\"id\":\"[removed]\"},{\"id\":\"[removed]\"}]", 0, 3, 0, 19);
	}

	@Test
	public void testAnonymizeMessagesLongerThanValues() throws Exception {
		// The document fits within max size, but the output does not: each anonymize message is
		// longer than the value it replaces (46 chars in, 56 chars out without max size).
		String json = "[{\"id\":0},{\"id\":0},{\"id\":0},{\"id\":0},{\"id\":0}]";

		AnyPathMaxSizeJsonFilter filter = new AnyPathMaxSizeJsonFilter(json.length(), -1, new String[]{"//id"}, null);
		StringBuilder sb = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), sb));
		assertEquals("[{\"id\":\"*\"},{\"id\":\"*\"},{\"id\":\"*\"},{\"id\":\"*\"}]", sb.toString());

		byte[] result = filter.process(json.getBytes(StandardCharsets.UTF_8));
		assertNotNull(result);
		assertEquals("[{\"id\":\"*\"},{\"id\":\"*\"},{\"id\":\"*\"},{\"id\":\"*\"}]", new String(result, StandardCharsets.UTF_8));

		// the metrics count the four values which are left as anonymized, and the last object as left out by max size
		assertOutputAndMetrics(filter, json, "[{\"id\":\"*\"},{\"id\":\"*\"},{\"id\":\"*\"},{\"id\":\"*\"}]", 4, 0, 0, 10);
	}

	@Test
	public void testAnonymizeMessageLongerThanValueBeforeWhitespace() throws Exception {
		// The document is larger than max size once it is filtered, by the whitespace after it.
		// Cut from the end, the whitespace which fits is kept.
		String json = "{\"id\":0}    ";

		AnyPathMaxSizeJsonFilter filter = new AnyPathMaxSizeJsonFilter(json.length(), -1, new String[]{"//id"}, null);
		assertOutputAndMetrics(filter, json, "{\"id\":\"*\"}  ", 1, 0, 0, 2);
	}

	@Test
	public void testRawJsonPruneMessageLongerThanValuesIsCut() throws Exception {
		// The document fits within max size, but the output does not (28 chars in, 79 chars out without max size).
		// What is written is cut from the end as any other document, so an object or array as message can be cut too:
		// here the second message is left with one of its three numbers. It still counts as pruned.
		String json = "[{\"id\":0},{\"id\":0},{\"id\":0}]";

		AnyPathMaxSizeJsonFilter filter = new AnyPathMaxSizeJsonFilter(49, -1, null, new String[]{"//id"}, "{\"hidden\":[1,2,3]}", "\"*\"", "...");
		assertOutputAndMetrics(filter, json, "[{\"id\":{\"hidden\":[1,2,3]}},{\"id\":{\"hidden\":[1]}}]", 0, 2, 0, 11);
	}

	@Test
	public void testPruneMessagesLongerThanValuesAfterLongValue() throws Exception {
		// The document is over max size (67 chars). Pruning the long first value removes enough for the rest
		// of the document to fit, so its size is no longer checked. But the next prune messages are longer than
		// the values they replace (96 chars out without max size), so what is written is cut from the end.
		String json = "[{\"id\":\"0123456789abcdefghij\"},{\"id\":0},{\"id\":0},{\"id\":0},{\"id\":0}]";
		String expected = "[{\"id\":\"[removed]\"},{\"id\":\"[removed]\"},{\"id\":\"[removed]\"}]";

		AnyPathMaxSizeJsonFilter filter = new AnyPathMaxSizeJsonFilter(60, -1, null, new String[]{"//id"});
		StringBuilder sb = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), sb));
		assertEquals(expected, sb.toString());

		byte[] result = filter.process(json.getBytes(StandardCharsets.UTF_8));
		assertNotNull(result);
		assertEquals(expected, new String(result, StandardCharsets.UTF_8));

		// the metrics count the three prunes which are left, and the last two objects as left out by max size
		assertOutputAndMetrics(filter, json, expected, 0, 3, 0, 19);
	}

	@Test
	public void testAnonBreakLoopMessageTooLarge() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainAnyPathMaxSizeJsonFilter(size, -1, new String[]{"//k"}, null);
		assertThat(maxSize, new AnyPathMaxSizeJsonFilter(-1, -1, new String[]{"//k"}, null)).hasAnonymized("//k").hasAnonymizeMetrics();
	}

	@Test
	public void testAnonScalarBreakLoopWhenMessageDoesNotFit() throws Exception {
		// The anon pre-check fires when nextOffset + anonymizeMessageLength > maxSizeLimit.
		// {"k":"v"} is 9 chars. With maxSize=8, after { reduces the limit to 7, the check
		// (5 + 3 = 8 > 7) breaks the loop before applying the anonymization.
		// The output is a truncated document with no content inside the braces.
		MustContrainAnyPathMaxSizeJsonFilter filter =
			new MustContrainAnyPathMaxSizeJsonFilter(8, -1, new String[]{"//k"}, null);

		char[] chars = "{\"k\":\"v\"}".toCharArray();
		StringBuilder sb = new StringBuilder();
		assertTrue(filter.process(chars, 0, chars.length, sb));
		assertEquals("{}", sb.toString());

		byte[] bytes = "{\"k\":\"v\"}".getBytes(StandardCharsets.UTF_8);
		byte[] result = filter.process(bytes);
		assertNotNull(result);
		assertEquals("{}", new String(result, StandardCharsets.UTF_8));
	}

	@Test
	public void testRangesMaxSizeBracketAtSizeBoundary() throws Exception {
		// When pathMatches is exhausted and a '{' appears exactly at position maxSizeLimit-1
		// inside rangesMaxSize, the break-loop condition fires and the document is truncated.
		// JSON: {"k":"v","a":{"nested":"x"}} (28 chars), pathMatches=1, anon //k, maxSize=15.
		// After anonymizing "v", rangesMaxSize is called starting at the value position.
		// It processes ","a": and then hits '{' at position 13 = maxSizeLimit(14)-1, triggering the break.
		MustContrainAnyPathMaxSizeJsonFilter filter =
			new MustContrainAnyPathMaxSizeJsonFilter(15, 1, new String[]{"//k"}, null);

		String json = "{\"k\":\"v\",\"a\":{\"nested\":\"x\"}}";
		char[] chars = json.toCharArray();
		StringBuilder sb = new StringBuilder();
		assertTrue(filter.process(chars, 0, chars.length, sb));
		assertEquals("{\"k\":\"*\"}", sb.toString());

		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		byte[] result = filter.process(bytes);
		assertNotNull(result);
		assertEquals("{\"k\":\"*\"}", new String(result, StandardCharsets.UTF_8));
	}

}
