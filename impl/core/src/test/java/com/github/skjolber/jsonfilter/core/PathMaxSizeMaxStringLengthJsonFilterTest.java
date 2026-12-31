package com.github.skjolber.jsonfilter.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.apache.commons.io.IOUtils;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.parallel.ResourceLock;
import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterMetrics;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterTest;
import com.github.skjolber.jsonfilter.test.Generator;
import com.github.skjolber.jsonfilter.test.cache.MaxSizeJsonFilterPair.MaxSizeJsonFilterFunction;
import com.github.skjolber.jsonfilter.test.truth.JsonFilterSubject;

public class PathMaxSizeMaxStringLengthJsonFilterTest extends DefaultJsonFilterTest {

	private static class MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter extends PathMaxSizeMaxStringLengthJsonFilter {

		public MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(int maxStringLength, int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes, String pruneMessage,
				String anonymizeMessage, String truncateMessage) {
			super(maxStringLength, maxSize, maxPathMatches, anonymizes, prunes, pruneMessage, anonymizeMessage, truncateMessage);
		}

		public MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(int maxStringLength, int maxSize, int maxPathMatches, String[] anonymizes, String[] prunes) {
			super(maxStringLength, maxSize, maxPathMatches, anonymizes, prunes);
		}

		@Override
		protected boolean mustConstrainMaxSize(int length) {
			return true;
		}
	};
	
	public PathMaxSizeMaxStringLengthJsonFilterTest() throws Exception {
		super();
	}

	/**
	 * Filter through each entry point, with and without metrics, and check the output.
	 */

	private static void assertOutput(JsonFilter filter, String json, String expected) {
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

		// the metrics have the sizes. What is replaced and left out is not counted for a document which is cut from the end
		for(DefaultJsonFilterMetrics m : metrics) {
			assertEquals(json.length(), m.getInputSize());
			assertEquals(expected.length(), m.getOutputSize());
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
		validate("/json/maxSize/cve2006.json.gz.json", (size) -> new PathMaxSizeMaxStringLengthJsonFilter(128, size, -1, new String[] {"/CVE_Items/cve/CVE_data_meta"}, null));
		validate("/json/maxSize/cve2006.json.gz.json", (size) -> new PathMaxSizeMaxStringLengthJsonFilter(128, size, -1, null, new String[] {"/CVE_Items/cve/CVE_data_meta"}));
		
		validate("/json/maxSize/cve2006.json.gz.json", (size) -> new PathMaxSizeMaxStringLengthJsonFilter(128, size, -1,new String[] {"/CVE_Items/impact/baseMetricV2/severity"}, null));
		validate("/json/maxSize/cve2006.json.gz.json", (size) -> new PathMaxSizeMaxStringLengthJsonFilter(128, size, -1,null, new String[] {"/CVE_Items/impact/baseMetricV2/severity"}));

		validate("/json/maxSize/cve2006.json.gz.json", (size) -> new PathMaxSizeMaxStringLengthJsonFilter(128, size, -1,new String[] {"/CVE_Items/impact/baseMetricV2/impactScore"}, null));
		validate("/json/maxSize/cve2006.json.gz.json", (size) -> new PathMaxSizeMaxStringLengthJsonFilter(128, size, -1,null, new String[] {"/CVE_Items/impact/baseMetricV2/impactScore"}));
		
		validate("/json/maxSize/cve2006.json.gz.json", (size) -> new PathMaxSizeMaxStringLengthJsonFilter(128, size, -1,new String[] {"/CVE_Items/impact/baseMetricV2/obtainAllPrivilege"}, null));
		validate("/json/maxSize/cve2006.json.gz.json", (size) -> new PathMaxSizeMaxStringLengthJsonFilter(128, size, -1,null, new String[] {"/CVE_Items/impact/baseMetricV2/obtainAllPrivilege"}));
	}
	
	@Test
	public void testDeepStructure() throws IOException {
		validateDeepStructure( (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(128, size, -1, new String[] {"/CVE_Items/cve/CVE_data_meta"}, null));
	}
	
	@Test
	public void passthrough_success() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, null, null);
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, null, null)).hasPassthrough();
		
		maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, new String[]{PASSTHROUGH_XPATH}, new String[]{PASSTHROUGH_XPATH});
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, new String[]{PASSTHROUGH_XPATH}, new String[]{PASSTHROUGH_XPATH})).hasPassthrough();
	}

	@Test
	public void testNonStructuralIsKept() {
		// there is no smaller valid document
		for(int maxStringLength : new int[] {-1, 5}) {
			PathMaxSizeMaxStringLengthJsonFilter filter = new PathMaxSizeMaxStringLengthJsonFilter(maxStringLength, 2, -1, new String[]{"/a"}, null);
			for(String json : new String[] {"\"abc\"", "-1.5e3", "123456", "true", "false", "null"}) {
				assertEquals(json, filter.process(json));
				assertEquals(json, new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
			}
		}
	}
	
	@Test
	public void anonymize() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, new String[]{DEFAULT_PATH}, null);
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, new String[]{DEFAULT_PATH}, null)).hasAnonymized(DEFAULT_PATH).hasAnonymizeMetrics();
		
		maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, new String[]{DEFAULT_PATH, PASSTHROUGH_XPATH}, new String[]{PASSTHROUGH_XPATH});
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, new String[]{DEFAULT_PATH, PASSTHROUGH_XPATH},
				new String[]{PASSTHROUGH_XPATH})).hasAnonymized(DEFAULT_PATH).hasAnonymizeMetrics();
		
		maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, new String[]{DEEP_PATH1, PASSTHROUGH_XPATH}, new String[]{PASSTHROUGH_XPATH});
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, new String[]{DEEP_PATH1, PASSTHROUGH_XPATH}, new String[]{PASSTHROUGH_XPATH})).hasAnonymized(DEEP_PATH1).hasAnonymizeMetrics();
	}
	
	@Test
	public void anonymizeMaxPathMatches() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, 1, new String[]{"/key1"}, null);
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, 1, new String[]{"/key1"}, null)).hasAnonymized("/key1");
		

		maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, 1, new String[]{DEFAULT_PATH}, null);
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, 1, new String[]{DEFAULT_PATH}, null)).hasAnonymized(DEFAULT_PATH).hasAnonymizeMetrics();
		
		maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, 2, new String[]{DEFAULT_PATH}, null);
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, 2, new String[]{DEFAULT_PATH}, null)).hasAnonymized(DEFAULT_PATH).hasAnonymizeMetrics();
	}

	@Test
	public void anonymizeWildcard() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, new String[]{DEFAULT_WILDCARD_PATH}, null);
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, new String[]{DEFAULT_WILDCARD_PATH}, null)).hasAnonymized(DEFAULT_WILDCARD_PATH).hasAnonymizeMetrics();
	}
	
	@Test
	public void anonymizeAny() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, new String[]{DEFAULT_ANY_PATH}, null);
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, new String[]{DEFAULT_ANY_PATH}, null)).hasAnonymized(DEFAULT_ANY_PATH).hasAnonymizeMetrics();
	}

	@Test
	public void prune() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, null, new String[]{DEFAULT_PATH});
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, null, new String[]{DEFAULT_PATH})).hasPruned(DEFAULT_PATH).hasPruneMetrics();
		
		maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, null, new String[]{DEFAULT_PATH, PASSTHROUGH_XPATH});
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, null, new String[]{DEFAULT_PATH, PASSTHROUGH_XPATH})).hasPruned(DEFAULT_PATH).hasPruneMetrics();
		
		maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, null, new String[]{DEEP_PATH3, PASSTHROUGH_XPATH});
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, null, new String[]{DEEP_PATH3, PASSTHROUGH_XPATH})).hasPruned(DEEP_PATH3).hasPruneMetrics();
	}
	
	@Test
	public void pruneMaxPathMatches() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, 1, null, new String[]{"/key3"});
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, 1, null, new String[]{"/key3"})).hasPruned("/key3").hasPruneMetrics();
		
		maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, 1, null, new String[]{DEFAULT_PATH});
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, 1, null, new String[]{DEFAULT_PATH})).hasPruned(DEFAULT_PATH).hasPruneMetrics();
		
		maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, 2, null, new String[]{DEFAULT_PATH});
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, 2, null, new String[]{DEFAULT_PATH})).hasPruned(DEFAULT_PATH).hasPruneMetrics();
	}

	@Test
	public void pruneWildcard() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, null, new String[]{DEFAULT_WILDCARD_PATH});
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, null, new String[]{DEFAULT_WILDCARD_PATH})).hasPruned(DEFAULT_WILDCARD_PATH).hasPruneMetrics();
	}
	
	@Test
	public void pruneAny() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, null, new String[]{DEFAULT_ANY_PATH});
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, null, new String[]{DEFAULT_ANY_PATH})).hasPruned(DEFAULT_ANY_PATH).hasPruneMetrics();
	}

	@Test
	public void maxStringLength() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(DEFAULT_MAX_STRING_LENGTH, size, -1, null, null);
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(DEFAULT_MAX_STRING_LENGTH, -1, null, null)).hasMaxStringLength(DEFAULT_MAX_STRING_LENGTH).hasMaxStringLengthMetrics();
	}
	
	@Test
	public void maxStringLengthAnonymizePrune() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(DEFAULT_MAX_STRING_LENGTH, size, 2, new String[]{"/key1"}, new String[]{"/key3"});

		assertThat(maxSize, new PathMaxStringLengthJsonFilter(DEFAULT_MAX_STRING_LENGTH, 2, new String[]{"/key1"}, new String[]{"/key3"}))
			.hasMaxStringLength(DEFAULT_MAX_STRING_LENGTH)
			.hasMaxPathMatches(2)
			.hasPruned("/key3").hasPruneMetrics()
			.hasAnonymized("/key1").hasAnonymizeMetrics();
	}

	@Test
	public void exception_returns_false() throws Exception {
		PathMaxStringLengthJsonFilter filter = new PathMaxSizeMaxStringLengthJsonFilter(-1, -1, -1, new String[]{PASSTHROUGH_XPATH}, new String[]{PASSTHROUGH_XPATH});
		assertFalse(filter.process(new char[] {}, 1, 1, new StringBuilder()));
		assertFalse(filter.process(new byte[] {}, 1, 1, new ResizableByteArrayOutputStream(128)));
	}

	@Test
	public void maxStringLengthWithAnonymizeDeepPath() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(
			-1, size, -1, new String[]{DEEP_PATH1}, null);
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, new String[]{DEEP_PATH1}, null))
			.hasAnonymized(DEEP_PATH1).hasAnonymizeMetrics();
	}

	@Test
	public void maxStringLengthWithAnonymizeAny() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(
			-1, size, -1, new String[]{DEFAULT_ANY_PATH}, null);
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, new String[]{DEFAULT_ANY_PATH}, null))
			.hasAnonymized(DEFAULT_ANY_PATH).hasAnonymizeMetrics();
	}

	@Test
	public void maxStringLengthWithPruneAny() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(
			-1, size, -1, null, new String[]{DEFAULT_ANY_PATH});
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, null, new String[]{DEFAULT_ANY_PATH}))
			.hasPruned(DEFAULT_ANY_PATH).hasPruneMetrics();
	}

	@Test
	public void maxStringLengthWithBothPathsAndMaxPathMatches1() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(
			DEFAULT_MAX_STRING_LENGTH, size, 2, new String[]{"/key1"}, new String[]{"/key3"});
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(DEFAULT_MAX_STRING_LENGTH, 2, new String[]{"/key1"}, new String[]{"/key3"}))
			.hasMaxStringLength(DEFAULT_MAX_STRING_LENGTH)
			.hasMaxPathMatches(2)
			.hasPruned("/key3").hasPruneMetrics()
			.hasAnonymized("/key1").hasAnonymizeMetrics();
	}

	@Test
	public void anonymizeObjectValue() throws Exception {
		// Triggers anonymizeSubtree when matched path key has an object/array value + maxSize active
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, new String[]{"/key2"}, null);
		assertThat(maxSize, new PathMaxSizeMaxStringLengthJsonFilter(-1, 200, -1, new String[]{"/key2"}, null)).hasAnonymized("/key2");

		maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, null, new String[]{"/key2"});
		assertThat(maxSize, new PathMaxSizeMaxStringLengthJsonFilter(-1, 200, -1, null, new String[]{"/key2"})).hasPruned("/key2");

		// Triggers skipObjectMaxStringLength for sibling object + anonymizeSubtree for object value + maxSize
		maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(DEFAULT_MAX_STRING_LENGTH, size, -1, new String[]{"/key1"}, null);
		assertThat(maxSize, new PathMaxSizeMaxStringLengthJsonFilter(DEFAULT_MAX_STRING_LENGTH, 200, -1, new String[]{"/key1"}, null)).hasAnonymized("/key1");
	}

	@Test
	public void testNonStringValuesAtMatchedPath() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, new String[]{"/boolKey"}, null);
		assertThat(maxSize, new PathMaxSizeMaxStringLengthJsonFilter(-1, -1, -1, new String[]{"/boolKey"}, null)).hasAnonymized("/boolKey").hasAnonymizeMetrics();

		MaxSizeJsonFilterFunction maxSizeNull = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, new String[]{"/nullKey"}, null);
		assertThat(maxSizeNull, new PathMaxSizeMaxStringLengthJsonFilter(-1, -1, -1, new String[]{"/nullKey"}, null)).hasAnonymized("/nullKey").hasAnonymizeMetrics();

		MaxSizeJsonFilterFunction maxSizeFalse = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, new String[]{"/falseKey"}, null);
		assertThat(maxSizeFalse, new PathMaxSizeMaxStringLengthJsonFilter(-1, -1, -1, new String[]{"/falseKey"}, null)).hasAnonymized("/falseKey").hasAnonymizeMetrics();

		MaxSizeJsonFilterFunction maxSizeNum = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, new String[]{"/numKey"}, null);
		assertThat(maxSizeNum, new PathMaxSizeMaxStringLengthJsonFilter(-1, -1, -1, new String[]{"/numKey"}, null)).hasAnonymized("/numKey").hasAnonymizeMetrics();

		MaxSizeJsonFilterFunction maxSizePruneBool = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, null, new String[]{"/boolKey"});
		assertThat(maxSizePruneBool, new PathMaxSizeMaxStringLengthJsonFilter(-1, -1, -1, null, new String[]{"/boolKey"})).hasPruned("/boolKey").hasPruneMetrics();
	}

	@Test
	public void testPruneMessageDoesNotFit() throws Exception {
		// maxSize=10 → after '{' maxSizeLimit=9. Path /k matches. nextOffset=5.
		// Default pruneMessage is ~13 chars. 5+13=18 > 9 → break loop.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, 10, -1, null, new String[]{"/k"});
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/shortKey/objectKLongNext.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals("{}", charOutput.toString());
		byte[] byteResult = filter.process(jsonBytes);
		assertNotNull(byteResult);
		assertEquals("{}", new String(byteResult, StandardCharsets.UTF_8));
	}

	@Test
	public void testAnonMessageDoesNotFit() throws Exception {
		// Same as above but with anonymize path
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, 10, -1, new String[]{"/k"}, null);
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/shortKey/objectKLongNext.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals("{\"k\":\"*\"}", charOutput.toString());
		byte[] byteResult = filter.process(jsonBytes);
		assertNotNull(byteResult);
		assertEquals("{\"k\":\"*\"}", new String(byteResult, StandardCharsets.UTF_8));
	}


	@Test
	public void testPruneWithRemoveLastFilter() throws Exception {
		// After pruning, if the cursor moves past the size limit, the filter removes the partial entry to stay within bounds.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, 15, -1, null, new String[]{"/k"}, "X", "X", "X");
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
		// After anonymizing, if the cursor moves past the size limit, the filter removes the partial entry.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, 15, -1, new String[]{"/k"}, null, "X", "X", "X");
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
		for(String path : new String[] {"/secret", "/card"}) {
			MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, new String[]{path}, null);
			assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, new String[]{path}, null)).hasAnonymized(path);
		}

		// with max string length, which the directory tests for these files do not use
		String json = readResource("/json/text/anonymizeMaxSize/objectSecretNumbersOtherLong.json");
		int[] maxSizes = {15, 18, 27};
		String[] expected = {"{\"secret\":[]}", "{\"secret\":[\"*\"]}", "{\"secret\":[\"*\",\"*\",\"*\"]}"};
		for(int i = 0; i < maxSizes.length; i++) {
			PathMaxSizeMaxStringLengthJsonFilter filter = new PathMaxSizeMaxStringLengthJsonFilter(50, maxSizes[i], -1, new String[]{"/secret"}, null);
			assertEquals(expected[i], filter.process(json));
			assertEquals(expected[i], new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
		}

		// an anonymize message longer than the values, which the directory tests do not use
		json = readResource("/json/text/anonymizeMaxSize/objectCardNumbersOther.json");
		maxSizes = new int[] {18, 24, 26, 35, 37};
		expected = new String[] {"{\"card\":{}}", "{\"card\":{}}", "{\"card\":{}}", "{\"card\":{\"pin\":\"ANONYMIZED\"}}", "{\"card\":{\"pin\":\"ANONYMIZED\"}}"};
		for(int i = 0; i < maxSizes.length; i++) {
			PathMaxSizeMaxStringLengthJsonFilter filter = new PathMaxSizeMaxStringLengthJsonFilter(-1, maxSizes[i], -1, new String[]{"/card"}, null, "\"[removed]\"", "\"ANONYMIZED\"", "... + ");
			assertEquals(expected[i], filter.process(json));
			assertEquals(expected[i], new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
		}
	}

	@Test
	public void testDocumentFitsAfterAnonymizing() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, -1, new String[]{"/user/password"}, null);
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, -1, new String[]{"/user/password"}, null)).hasAnonymized("/user/password");
	}

	@Test
	public void testMaxPathMatchesUsedUpClosesStructureOnce() throws Exception {
		MaxSizeJsonFilterFunction maxSize = (size) -> new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, size, 1, new String[]{"/a"}, null);
		assertThat(maxSize, new PathMaxStringLengthJsonFilter(-1, 1, new String[]{"/a"}, null)).hasAnonymized("/a");
	}

	@Test
	public void testExceptionInRangesReturnsFalse() throws Exception {
		// An invalid input offset causes the filter to return false rather than throw.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, 100, -1, new String[]{"/k"}, null);
		assertFalse(filter.process(new char[]{}, 1, 1, new StringBuilder()));
		assertFalse(filter.process(new byte[]{}, 1, 1, new ResizableByteArrayOutputStream(128)));
	}

	@Test
	public void testPathMatchesExhaustedWithMaxSize() throws Exception {
		// After the single allowed match is consumed with a tight size limit, the filter switches to the size-constrained path.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, 15, 1, null, new String[]{"/k"});
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/shortKey/objectKVOtherVeryLong.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals("{}", charOutput.toString());
		byte[] byteResult2 = filter.process(jsonBytes);
		assertNotNull(byteResult2);
		assertEquals("{}", new String(byteResult2, StandardCharsets.UTF_8));
	}

	@Test
	public void testPathMatchesExhaustedWithMaxSizeWithinArray() throws Exception {
		// After the last allowed match, the rest of the document is filtered for max size and max string length
		// only. That scan moves the size limit when it enters the array, and the document is cut within the array.
		String json = "{\"s\":0,\"t\":[\"x\",0]}";
		String expected = "{\"s\":\"*\",\"t\":[]}";

		PathMaxSizeMaxStringLengthJsonFilter filter =
			new PathMaxSizeMaxStringLengthJsonFilter(1, 18, 1, new String[]{"//s"}, null);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals(expected, charOutput.toString());

		byte[] byteResult = filter.process(json.getBytes(StandardCharsets.UTF_8));
		assertNotNull(byteResult);
		assertEquals(expected, new String(byteResult, StandardCharsets.UTF_8));
	}

	@Test
	public void testPruneRemoveLastFilterLargePruneMessage() throws Exception {
		// When the prune message is much larger than the value being replaced, the added size may push the cursor past the size limit, and the filter removes the partial entry.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, 20, -1, null, new String[]{"/k"},
				"X".repeat(25), "X".repeat(25), "X".repeat(25));
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/shortKey/objectKVN.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals("{}", charOutput.toString());
		byte[] byteResult = filter.process(jsonBytes);
		assertNotNull(byteResult);
		assertEquals("{}", new String(byteResult, StandardCharsets.UTF_8));
	}

	@Test
	public void testAnonRemoveLastFilterLargeAnonMessage() throws Exception {
		// When the anonymization message is larger than the value being replaced, the added size may push the cursor past the size limit, and the filter removes the partial entry.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, 20, -1, new String[]{"/k"}, null,
				"X".repeat(25), "X".repeat(25), "X".repeat(25));
		byte[] jsonBytes2 = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/shortKey/objectKVN.json"));
		String json2 = new String(jsonBytes2, StandardCharsets.UTF_8);
		StringBuilder charOutput2 = new StringBuilder();
		assertTrue(filter.process(json2.toCharArray(), 0, json2.length(), charOutput2));
		assertEquals("{}", charOutput2.toString());
		byte[] byteResult2 = filter.process(jsonBytes2);
		assertNotNull(byteResult2);
		assertEquals("{}", new String(byteResult2, StandardCharsets.UTF_8));
	}

	@Test
	public void testStringLengthBreakLoop() throws Exception {
		// When the string-length limit added to the current position exceeds the size limit, the filter stops and truncates.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(3, 8, -1, new String[]{"/other"}, null);
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/shortKey/objectKLongOtherShort.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals("{}", charOutput.toString());
		byte[] byteResult = filter.process(jsonBytes);
		assertNotNull(byteResult);
		assertEquals("{}", new String(byteResult, StandardCharsets.UTF_8));
	}

	@Test
	public void testAnonObjectValueRemoveLastFilter() throws Exception {
		// When anonymizing an object value and the anonymized subtree is larger than the remaining allowed size, the filter truncates cleanly.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, 25, -1, new String[]{"/k"}, null);
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/shortKey/objectKObjectOther.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals("{\"k\":{\"a\":\"*\",\"c\":\"*\"}}", charOutput.toString());
		byte[] byteResult = filter.process(jsonBytes);
		assertNotNull(byteResult);
		assertEquals("{\"k\":{\"a\":\"*\",\"c\":\"*\"}}", new String(byteResult, StandardCharsets.UTF_8));
	}

	@Test
	public void testStringLengthRemoveLastFilterViaLongValue() throws Exception {
		// Truncating a long non-path string value with a tight size limit may move the cursor past the limit, causing the filter to remove the partial entry.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(5, 24, -1, new String[]{"/other"}, null);
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/shortKey/objectNoMatchLong.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals("{}", charOutput.toString());
		byte[] byteResult2 = filter.process(jsonBytes);
		assertNotNull(byteResult2);
		assertEquals("{}", new String(byteResult2, StandardCharsets.UTF_8));
	}

	@Test
	public void testSkipObjectWithLongValueBreakLoop() throws Exception {
		// When a string inside a skipped nested object hits both the string-length limit and the size limit simultaneously, the filter stops cleanly.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(5, 35, -1, new String[]{"/a"}, null);
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/nestedObject/deepPath/objectABCKeyLongValue.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals("{\"a\":\"*\",\"b\":{\"c\":{}}}", charOutput.toString());
		byte[] byteResult = filter.process(jsonBytes);
		assertNotNull(byteResult);
		assertEquals("{\"a\":\"*\",\"b\":{\"c\":{}}}", new String(byteResult, StandardCharsets.UTF_8));
	}

	@Test
	public void testSkipDeepObjectGrow() throws Exception {
		// Deep nesting inside a non-matched object forces the bracket-tracking array to grow during the skip-and-truncate path.
		StringBuilder deepValue = new StringBuilder();
		for (int i = 0; i < 35; i++) {
			deepValue.append("{\"n").append(String.format("%02d", i)).append("\":");
		}
		deepValue.append("1");
		for (int i = 0; i < 35; i++) {
			deepValue.append("}");
		}
		String json = "{\"a\":\"v\",\"b\":{\"c\":" + deepValue + "}}";
		int maxSize = json.length(); // match exactly to avoid crash

		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, maxSize, -1, new String[]{"/a"}, null);
		assertNotNull(filter.process(json.toCharArray(), 0, json.length(), new StringBuilder()));
		assertNotNull(filter.process(json.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	public void testAnonDeepObjectGrow() throws Exception {
		// The anonymized value contains 35 levels of nesting, forcing the filter's bracket-tracking to grow during subtree anonymization.
		StringBuilder deepValue = new StringBuilder();
		for (int i = 0; i < 35; i++) {
			deepValue.append("{\"n").append(String.format("%02d", i)).append("\":");
		}
		deepValue.append("1");
		for (int i = 0; i < 35; i++) {
			deepValue.append("}");
		}
		String json = "{\"k\":" + deepValue + ",\"other\":\"v\"}";
		int maxSize = json.length();

		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, maxSize, -1, new String[]{"/k"}, null);
		assertNotNull(filter.process(json.toCharArray(), 0, json.length(), new StringBuilder()));
		assertNotNull(filter.process(json.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	public void testPathMatchesExhaustedWithMaxSizeLargerThanReadLimit() throws Exception {
		// After the single allowed match is consumed, if pruning increases the size limit to cover the document, the filter transitions to unconstrained processing.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, 30, 1, null, new String[]{"/k"});
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/shortKey/objectKLongXOther.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals("{\"k\":\"[removed]\",\"other\":\"v\"}", charOutput.toString());
		byte[] byteResult2 = filter.process(jsonBytes);
		assertNotNull(byteResult2);
		assertEquals("{\"k\":\"[removed]\",\"other\":\"v\"}", new String(byteResult2, StandardCharsets.UTF_8));
	}

	@Test
	public void testMaxSizeLargerThanReadLimitAfterMatch() throws Exception {
		// After a match with remaining budget, if pruning causes the size limit to cover the rest of the document, the filter transitions to unconstrained processing.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, 30, 2, null, new String[]{"/k"});
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/shortKey/objectKLongXOther.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		StringBuilder charOutput3 = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput3));
		assertEquals("{\"k\":\"[removed]\",\"other\":\"v\"}", charOutput3.toString());
		byte[] byteResult3 = filter.process(jsonBytes);
		assertNotNull(byteResult3);
		assertEquals("{\"k\":\"[removed]\",\"other\":\"v\"}", new String(byteResult3, StandardCharsets.UTF_8));
	}

	@Test
	public void testPruneAndAnonymizeMessagesLongerThanValues() throws Exception {
		// The document fits within max size, but the output does not: the prune and anonymize messages
		// are longer than the values they replace (50 chars in, 66 chars out without max size).
		// The growth (16 chars) is less than the max size, so for byte[] this only works if the
		// ranges filter knows the input length.
		// The document is not filtered again: what is written is cut from the end. The same for max size 60,
		// which is larger than the document.
		String json = "{\"id\":1,\"a\":{\"id\":true,\"b\":[1,2]},\"c\":{\"id\":null}}";
		byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);
		String expected = "{\"id\":\"*\",\"a\":{\"id\":\"[removed]\",\"b\":[1,2]},\"c\":{}}";

		for(int maxSize : new int[] {json.length(), 60}) {
			PathMaxSizeMaxStringLengthJsonFilter filter =
				new PathMaxSizeMaxStringLengthJsonFilter(-1, maxSize, -1, new String[]{"//id"}, new String[]{"/a/id", "/c/id"});
			StringBuilder charOutput = new StringBuilder();
			assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
			assertEquals(expected, charOutput.toString());
			byte[] byteResult = filter.process(jsonBytes);
			assertNotNull(byteResult);
			assertEquals(expected, new String(byteResult, StandardCharsets.UTF_8));

			assertOutput(filter, json, expected);
		}
	}

	@Test
	public void testAnonymizeMessageLongerThanValueBeforeWhitespace() throws Exception {
		// The document is larger than max size once it is filtered, by the whitespace after it.
		// Cut from the end, the whitespace which fits is kept.
		String json = "{\"id\":0}    ";

		PathMaxSizeMaxStringLengthJsonFilter filter =
			new PathMaxSizeMaxStringLengthJsonFilter(-1, json.length(), -1, new String[]{"/id"}, null);
		assertOutput(filter, json, "{\"id\":\"*\"}  ");
	}

	@Test
	public void testTruncateAndPruneMessagesLongerThanValues() throws Exception {
		// The document fits within max size, but the output does not: the prune messages are longer than
		// the values they replace (46 chars in, 69 chars out without max size).
		String json = "{\"a\":\"0123456789abcdefghij\",\"b\":1,\"c\":2,\"d\":3}";

		PathMaxSizeMaxStringLengthJsonFilter filter =
			new PathMaxSizeMaxStringLengthJsonFilter(5, json.length(), -1, null, new String[]{"/b", "/c", "/d"});
		assertOutput(filter, json, "{\"a\":\"01234... + 15\",\"b\":\"[removed]\"}");
	}

	@Test
	public void testPruneMessagesLongerThanValuesAfterLongValue() throws Exception {
		// The document is over max size (46 chars). Pruning the long first value removes enough for the rest
		// of the document to fit, so its size is no longer checked. But the next prune messages are longer than
		// the values they replace (65 chars out without max size), so what is written is cut from the end.
		String json = "{\"a\":\"0123456789abcdefghij\",\"b\":1,\"c\":2,\"d\":3}";
		String expected = "{\"a\":\"[removed]\",\"b\":\"[removed]\"}";

		PathMaxSizeMaxStringLengthJsonFilter filter =
			new PathMaxSizeMaxStringLengthJsonFilter(-1, 40, -1, null, new String[]{"/a", "/b", "/c", "/d"});
		assertOutput(filter, json, expected);
	}

	@Test
	public void testSkipObjectMaxSizeOverflow() throws Exception {
		// Truncating a long string inside a non-matched nested object can bring the remaining size limit up to the document length, causing the filter to transition to unconstrained processing.
		String longVal = "a".repeat(200);
		String json = "{\"a\":{\"b\":{\"inner\":\"" + longVal + "\"}},\"path\":\"v\"}";
		int maxSize = json.length() - 4; // mustConstrainMaxSize returns true
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(5, maxSize, -1, new String[]{"/path"}, null);
		assertNotNull(filter.process(json.toCharArray(), 0, json.length(), new StringBuilder()));
		assertNotNull(filter.process(json.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	public void testMainLoopGrowOnObject() throws Exception {
		// Processing 35 nested objects in the main loop forces the bracket-tracking array to grow (lines 64/376).
		// anyPathFilters is non-null so the skip condition is never triggered.
		byte[] jsonBytes = Generator.generateDeepObjectStructure(35, "value", false);
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, json.length(), -1, new String[]{"//nonexistent"}, null);
		assertNotNull(filter.process(json.toCharArray(), 0, json.length(), new StringBuilder()));
		assertNotNull(filter.process(jsonBytes));
	}

	@Test
	public void testMainLoopGrowOnArray() throws Exception {
		// Processing 35 nested arrays in the main loop forces the bracket-tracking array to grow (lines 109/421).
		// anyPathFilters is non-null so the skip condition is never triggered.
		byte[] jsonBytes = Generator.generateObjectWithDeepArrayValue(35, "arr", "other", "v", false);
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, json.length(), -1, new String[]{"//nonexistent"}, null);
		assertNotNull(filter.process(json.toCharArray(), 0, json.length(), new StringBuilder()));
		assertNotNull(filter.process(jsonBytes));
	}

	@Test
	public void testStringLengthTransitionToPathOnlyMode() throws Exception {
		// Truncating a long non-path string value can expand the size limit to equal the document length,
		// causing the filter to transition to unconstrained path processing (lines 172/174 and 485/486).
		// JSON: {"k":"AAAAAAAAAAAAAAAAAAA","path":"v"} = 38 chars, maxStringLength=5 (internal=7),
		// maxSize=33: after truncation saving=6, maxSizeLimit reaches 38=maxReadLimit.
		String json = "{\"k\":\"AAAAAAAAAAAAAAAAAAA\",\"path\":\"v\"}";
		byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(5, 33, -1, new String[]{"/path"}, null);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals("{\"k\":\"AAAAA... + 14\",\"path\":\"*\"}", charOutput.toString());
		byte[] byteResult = filter.process(jsonBytes);
		assertNotNull(byteResult);
		assertEquals("{\"k\":\"AAAAA... + 14\",\"path\":\"*\"}", new String(byteResult, StandardCharsets.UTF_8));
	}

	@Test
	public void testAnonSubtreeScalarCannotFit() throws Exception {
		// When the anonymization message for a scalar value inside a matched subtree does not fit in the remaining size budget, the filter truncates cleanly.
		MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter filter =
			new MustContrainMultiPathMaxSizeMaxStringLengthJsonFilter(-1, 17, -1, new String[]{"/key"}, null);
		byte[] jsonBytes = IOUtils.toByteArray(getClass().getResourceAsStream("/json/text/shortKey/objectKeyNestedBool.json"));
		String json = new String(jsonBytes, StandardCharsets.UTF_8);
		StringBuilder charOutput = new StringBuilder();
		assertTrue(filter.process(json.toCharArray(), 0, json.length(), charOutput));
		assertEquals("{\"key\":{}}", charOutput.toString());
		byte[] byteResult = filter.process(jsonBytes);
		assertNotNull(byteResult);
		assertEquals("{\"key\":{}}", new String(byteResult, StandardCharsets.UTF_8));
	}

	@Test
	public void keepsContentAfterTruncatedStringInSkippedObject() {
		// the document is one character over max size. No path matches within /x, so that object is skipped,
		// and truncating the string in it makes room for the rest of the document.
		String document = """
			{"x":{"s":"abcdefghijklmnopqrstuvwxyz"},"k":1}""";
		String expected = """
			{"x":{"s":"abcde... + 21"},"k":"[removed]"}""";

		JsonFilter filter = new PathMaxSizeMaxStringLengthJsonFilter(5, document.length() - 1, -1, null, new String[] {"/k"});

		JsonFilterSubject.assertThat(filter).filters(document, expected);
	}

	@Test
	public void refusesRootObjectNotClosedAfterSkippedObject() {
		// the root object is not closed. No path matches within /x, so that object is skipped,
		// and truncating the string in it makes room for the rest of the document.
		String document = """
			{"x":{"s":"abcdefghijklmnopqrstuvwxyz"},"c":[1]""";

		JsonFilter filter = new PathMaxSizeMaxStringLengthJsonFilter(5, document.length() - 1, -1, new String[] {"/zz"}, null);

		// the array can hold more than the document
		for(String afterDocument : new String[] {"", "}", "]", " "}) {
			String array = document + afterDocument;

			StringBuilder characters = new StringBuilder("existing");
			assertFalse(filter.process(array.toCharArray(), 0, document.length(), characters));
			assertEquals("existing", characters.toString());

			ResizableByteArrayOutputStream bytes = new ResizableByteArrayOutputStream(16);
			bytes.write('y');
			assertFalse(filter.process(array.getBytes(StandardCharsets.UTF_8), 0, document.length(), bytes));
			assertEquals(1, bytes.size());
		}
	}

	private static Stream<String> skippedObjectsNotClosed() {
		// no path matches within /x, so the object there is skipped
		return Stream.of(
			"""
			{"x":{"s":"abcdefghijklmnopqrstuvwxyz","c":[1]""",
			"""
			{"x":{"y":{"s":"abcdefghijklmnopqrstuvwxyz","c":[1]""",
			"""
			{"x":{"s":"abcdefghijklmnopqrstuvwxyz","c":[1,{"d":[2""",
			"""
			{"x":{"s":"abcdefghijklmnopqrstuvwxyz","c":{"""
		);
	}

	@ParameterizedTest
	@MethodSource("skippedObjectsNotClosed")
	public void refusesSkippedObjectNotClosedWithinDocument(String document) {
		// truncating the string makes room for the rest of the document, so the document is not cut,
		// and brackets must not be added for the levels which are not closed
		JsonFilter filter = new PathMaxSizeMaxStringLengthJsonFilter(5, document.length() - 1, -1, new String[] {"/zz"}, null);

		// the array can hold more than the document
		for(String afterDocument : new String[] {"", "}", "]", " ", "}}}}"}) {
			String array = document + afterDocument;

			StringBuilder characters = new StringBuilder("existing");
			assertFalse(filter.process(array.toCharArray(), 0, document.length(), characters), afterDocument);
			assertEquals("existing", characters.toString());

			ResizableByteArrayOutputStream bytes = new ResizableByteArrayOutputStream(16);
			bytes.write('y');
			assertFalse(filter.process(array.getBytes(StandardCharsets.UTF_8), 0, document.length(), bytes), afterDocument);
			assertEquals(1, bytes.size());
		}
	}

	@Test
	public void keepsLevelsAfterTruncatedStringInSkippedObject() {
		// the document is one character over max size, and fits once the string is truncated
		String document = """
			{"x":{"s":"abcdefghijklmnopqrstuvwxyz","c":[1,{"d":[2,"abcdefghijklmnopqrstuvwxyz"]}],"e" : "abcdefghijklmnopqrstuvwxyz"},"k":1}""";
		String expected = """
			{"x":{"s":"abcde... + 21","c":[1,{"d":[2,"abcde... + 21"]}],"e" : "abcde... + 21"},"k":"[removed]"}""";

		JsonFilter filter = new PathMaxSizeMaxStringLengthJsonFilter(5, document.length() - 1, -1, null, new String[] {"/k"});

		JsonFilterSubject.assertThat(filter).filters(document, expected);
	}

}
