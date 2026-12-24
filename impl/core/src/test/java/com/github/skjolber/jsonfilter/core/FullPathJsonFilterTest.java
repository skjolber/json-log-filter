package com.github.skjolber.jsonfilter.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.test.DefaultJsonFilterTest;

public class FullPathJsonFilterTest extends DefaultJsonFilterTest {

	public FullPathJsonFilterTest() throws Exception {
		super();
	}

	@Test
	public void testConstructor() throws Exception {
		Assertions.assertThrows(IllegalArgumentException.class, () -> {
			new FullPathJsonFilter(-1, new String[]{"//abc"}, null);
		});
	}

	@Test
	public void passthrough_success() throws Exception {
		assertThat(new FullPathJsonFilter(-1, null, null)).hasPassthrough();
		assertThat(new FullPathJsonFilter(-1, new String[]{PASSTHROUGH_XPATH}, new String[]{PASSTHROUGH_XPATH})).hasPassthrough();
	}

	@Test
	public void exception_returns_false() throws Exception {
		FullPathJsonFilter filter = new FullPathJsonFilter(-1, null, null);
		assertFalse(filter.process(new char[] {}, 1, 1, new StringBuilder()));
		assertFalse(filter.process(new byte[] {}, 1, 1, new ResizableByteArrayOutputStream(128)));
	}

	@Test
	public void exception_incorrect_level() throws Exception {
		FullPathJsonFilter filter = new FullPathJsonFilter(127, new String[]{PASSTHROUGH_XPATH}, new String[]{PASSTHROUGH_XPATH});
		assertFalse(filter.process(INCORRECT_LEVEL, new StringBuilder()));
		assertNull(filter.process(INCORRECT_LEVEL.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	public void testByteArrayRangesMaxOutputLength() throws Exception {
		// The prune message is 4 chars longer than the value it replaces. The byte[] ranges filter must
		// know the input length to tell the output length, like the char[] ranges filter.
		String json = "{\"key\":\"value\",\"other\":\"value\"}";
		FullPathJsonFilter filter = new FullPathJsonFilter(-1, null, new String[]{"/key"});
		Assertions.assertEquals(json.length() + 4, filter.ranges(json.getBytes(StandardCharsets.UTF_8), 0, json.length()).getMaxOutputLength());
		Assertions.assertEquals(json.length() + 4, filter.ranges(json.toCharArray(), 0, json.length()).getMaxOutputLength());
	}

	@Test
	public void anonymize() throws Exception {
		assertThat(new FullPathJsonFilter(-1, new String[]{DEFAULT_PATH}, null)).hasAnonymized(DEFAULT_PATH).hasAnonymizeMetrics();
		assertThat(new FullPathJsonFilter(-1, new String[]{DEFAULT_PATH, PASSTHROUGH_XPATH}, new String[]{PASSTHROUGH_XPATH})).hasAnonymized(DEFAULT_PATH).hasAnonymizeMetrics();
		assertThat(new FullPathJsonFilter(-1, new String[]{DEEP_PATH1}, new String[]{PASSTHROUGH_XPATH})).hasAnonymized(DEEP_PATH1).hasAnonymizeMetrics();
	}

	@Test
	public void anonymizeMaxPathMatches() throws Exception {
		assertThat(new FullPathJsonFilter(1, new String[]{"/key1"}, null)).hasAnonymized("/key1");

		assertThat(new FullPathJsonFilter(1, new String[]{DEFAULT_PATH}, null)).hasAnonymized(DEFAULT_PATH).hasAnonymizeMetrics();
		assertThat(new FullPathJsonFilter(2, new String[]{DEFAULT_PATH}, null)).hasAnonymized(DEFAULT_PATH).hasAnonymizeMetrics();

	}

	@Test
	public void anonymizeWildcard() throws Exception {
		assertThat(new FullPathJsonFilter(-1, new String[]{DEFAULT_WILDCARD_PATH}, null)).hasAnonymized(DEFAULT_WILDCARD_PATH).hasAnonymizeMetrics();
	}

	@Test
	public void prune() throws Exception {
		assertThat(new FullPathJsonFilter(-1, null, new String[]{DEFAULT_PATH})).hasPruned(DEFAULT_PATH).hasPruneMetrics();
		assertThat(new FullPathJsonFilter(-1, null, new String[]{DEFAULT_PATH, PASSTHROUGH_XPATH})).hasPruned(DEFAULT_PATH).hasPruneMetrics();
		assertThat(new FullPathJsonFilter(-1, new String[]{PASSTHROUGH_XPATH}, new String[]{DEEP_PATH3})).hasPruned(DEEP_PATH3).hasPruneMetrics();
	}

	@Test
	public void pruneMaxPathMatches() throws Exception {
		assertThat(new FullPathJsonFilter(1, null, new String[]{"/key3"})).hasPruned("/key3");

		assertThat(new FullPathJsonFilter(1, null, new String[]{DEFAULT_PATH})).hasPruned(DEFAULT_PATH).hasPruneMetrics();
		assertThat(new FullPathJsonFilter(2, null, new String[]{DEFAULT_PATH})).hasPruned(DEFAULT_PATH).hasPruneMetrics();
	}

	@Test
	public void pruneWildcard() throws Exception {
		assertThat(new FullPathJsonFilter(-1, null, new String[]{DEFAULT_WILDCARD_PATH})).hasPruned(DEFAULT_WILDCARD_PATH).hasPruneMetrics();
	}

	@Test
	public void AnonymizePrune() throws Exception {
		assertThat(new FullPathJsonFilter(-1, new String[]{"/key1"}, new String[]{"/key3"}))
		.hasPruned("/key3")
		.hasAnonymized("/key1");

		assertThat(new FullPathJsonFilter(-1, new String[]{DEEP_PATH1}, new String[]{DEEP_PATH3}))
		.hasPruned(DEEP_PATH3).hasPruneMetrics()
		.hasAnonymized(DEEP_PATH1).hasAnonymizeMetrics();

	}

	@Test
	public void testOnlyASingleValueIsAScalar() {
		FullPathJsonFilter filter = new FullPathJsonFilter(-1, new String[]{"/key"}, null);

		// not valid JSON, but the object is still filtered; a byte order mark is the common case
		for(String prefix : new String[] {"\uFEFF", " \uFEFF ", "x"}) {
			String json = prefix + "{\"key\":\"value\",\"other\":\"value\"}";
			String expected = prefix + "{\"key\":\"*\",\"other\":\"value\"}";
			Assertions.assertEquals(expected, filter.process(json));
			Assertions.assertEquals(expected, new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
		}

		// an object after a scalar is rejected
		for(String json : new String[] {"1{\"key\":\"value\"}", "null{\"key\":\"value\"}", "\"a\"{\"key\":\"value\"}"}) {
			assertNull(filter.process(json));
			assertNull(filter.process(json.getBytes(StandardCharsets.UTF_8)));

			StringBuilder chars = new StringBuilder("log");
			assertFalse(filter.process(json.toCharArray(), 0, json.length(), chars));
			Assertions.assertEquals("log", chars.toString());
		}
	}

	@Test
	public void testAnonymizeObjectValue() throws Exception {
		assertThat(new FullPathJsonFilter(-1, new String[]{"/key"}, null)).hasAnonymized("/key").hasAnonymizeMetrics();
		assertThat(new FullPathJsonFilter(-1, new String[]{"/a/key"}, null)).hasAnonymized("/a/key").hasAnonymizeMetrics();
	}


}
