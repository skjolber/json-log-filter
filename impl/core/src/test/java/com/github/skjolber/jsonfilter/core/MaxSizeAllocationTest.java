package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.base.DefaultJsonFilterMetrics;
import com.github.skjolber.jsonfilter.test.truth.AllocationSubject;
import com.github.skjolber.jsonfilter.test.truth.JsonFilterSubject;
import com.github.skjolber.jsonfilter.core.ws.MaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;

/** A small max size must not allocate an output buffer the size of the input */
public class MaxSizeAllocationTest {

	private static final int INPUT_SIZE = 4 * 1024 * 1024;
	private static final int MAX_SIZE = 64;
	/** room for parser and filter buffers */
	private static final int MAX_ALLOCATED = 256 * 1024;
	/** for small documents, once the reusable buffers are created */
	private static final int MAX_ALLOCATED_SMALL = 8 * 1024;

	private static final String[] PATH = {"/a/b"};
	private static final String[] ANY_PATH = {"//b"};

	private static final JsonFilter[] FILTERS = {
		new CompositeMaxSizeJsonFilter(MAX_SIZE),
		new MaxSizeJsonFilter(MAX_SIZE),
		new MaxStringLengthMaxSizeJsonFilter(-1, MAX_SIZE),
		new AnyPathMaxSizeJsonFilter(MAX_SIZE, -1, ANY_PATH, null),
		new PathMaxSizeMaxStringLengthJsonFilter(-1, MAX_SIZE, -1, PATH, null),
		new MaxSizeRemoveWhitespaceJsonFilter(MAX_SIZE),
		new MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(-1, MAX_SIZE),
		new PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(-1, MAX_SIZE, -1, PATH, null)
	};

	@Test
	public void testOutputBufferIsBoundByMaxSize() {
		String json = "[0," + "1,".repeat((INPUT_SIZE - 6) / 2) + "10]";
		char[] chars = json.toCharArray();
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);

		for(JsonFilter filter : FILTERS) {
			String name = filter.getClass().getSimpleName();

			AllocationSubject.assertThat(name, () -> filter.process(bytes)).allocatesLessThan(MAX_ALLOCATED);
			AllocationSubject.assertThat(name, () -> filter.process(bytes, new DefaultJsonFilterMetrics())).allocatesLessThan(MAX_ALLOCATED);
			AllocationSubject.assertThat(name, () -> filter.process(chars)).allocatesLessThan(MAX_ALLOCATED);
			AllocationSubject.assertThat(name, () -> filter.process(chars, new DefaultJsonFilterMetrics())).allocatesLessThan(MAX_ALLOCATED);
			AllocationSubject.assertThat(name, () -> filter.process(chars, 0, chars.length, new StringBuilder())).allocatesLessThan(MAX_ALLOCATED);

			// the characters of the string are copied
			AllocationSubject.assertThat(name, () -> filter.process(json)).allocatesLessThan(2 * INPUT_SIZE + MAX_ALLOCATED);
		}
	}

	@Test
	public void testCutsToMaxSize() {
		String json = "[0," + "1,".repeat((INPUT_SIZE - 6) / 2) + "10]";

		for(JsonFilter filter : FILTERS) {
			String output = filter.process(json);

			assertThat(output).startsWith("[0,1,1");
			assertThat(output).endsWith("]");
			assertThat(output.length()).isAtMost(MAX_SIZE);

			assertThat(new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8)).isEqualTo(output);
		}
	}

	@Test
	public void testScalarLongerThanMaxSize() {
		// max size does not apply, so the output must grow beyond it
		String json = "\"" + "x".repeat(100_000) + "\"";
		for(JsonFilter filter : FILTERS) {
			JsonFilterSubject.assertThat(filter).filters(json, json);
		}
	}

	@Test
	public void testDocumentsSlightlyLongerThanMaxSize() {
		// the stream grows by at least 16 KB, so it should not have to
		String string = "\"" + "a".repeat(MAX_SIZE - 1) + "\"";
		String array = "[" + "1,".repeat((MAX_SIZE - 2) / 2) + "10]";

		for(JsonFilter filter : FILTERS) {
			String name = filter.getClass().getSimpleName();
			for(String json : new String[] {string, array}) {
				byte[] bytes = json.getBytes(StandardCharsets.UTF_8);

				AllocationSubject.assertThat(name, () -> filter.process(bytes)).allocatesLessThan(MAX_ALLOCATED_SMALL);
				AllocationSubject.assertThat(name, () -> filter.process(bytes, new DefaultJsonFilterMetrics())).allocatesLessThan(MAX_ALLOCATED_SMALL);
			}
			// max size does not apply to a single value
			JsonFilterSubject.assertThat(filter).filters(string, string);
		}
	}

	@Test
	public void testAlwaysConstrainedDocumentWithinMaxSize() {
		// the capacity is the input length, also when the filter always takes the max size path
		String json = """
			{"id":222222}""";
		String anonymized = """
			{"id":"*"}""";

		char[] chars = json.toCharArray();
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		for(int maxSize : new int[] {-1, 1024 * 1024}) {
			JsonFilter filter = new PathMaxSizeMaxStringLengthJsonFilter(-1, maxSize, -1, new String[] {"/id"}, null) {
				@Override
				protected boolean mustConstrainMaxSize(int length) {
					return true;
				}
			};
			JsonFilterSubject.assertThat(filter).filters(json, anonymized);

			AllocationSubject.assertThat("max size " + maxSize, () -> filter.process(bytes)).allocatesLessThan(MAX_ALLOCATED_SMALL);
			AllocationSubject.assertThat("max size " + maxSize, () -> filter.process(chars)).allocatesLessThan(MAX_ALLOCATED_SMALL);
		}
	}

}
