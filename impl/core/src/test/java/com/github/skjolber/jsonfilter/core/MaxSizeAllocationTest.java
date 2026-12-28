package com.github.skjolber.jsonfilter.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.base.DefaultJsonFilterMetrics;
import com.github.skjolber.jsonfilter.core.ws.MaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;

/** A small max size must not allocate an output buffer the size of the input */
public class MaxSizeAllocationTest {

	private static final int INPUT_SIZE = 4 * 1024 * 1024;
	private static final int MAX_SIZE = 64;
	/** room for parser and filter buffers */
	private static final int MAX_ALLOCATED = 256 * 1024;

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

			assertAllocated(name + " byte[]", () -> new String(filter.process(bytes), StandardCharsets.UTF_8), 0);
			assertAllocated(name + " byte[] metrics", () -> new String(filter.process(bytes, new DefaultJsonFilterMetrics()), StandardCharsets.UTF_8), 0);
			assertAllocated(name + " char[]", () -> filter.process(chars), 0);
			assertAllocated(name + " char[] metrics", () -> filter.process(chars, new DefaultJsonFilterMetrics()), 0);
			// the characters of the string are copied
			assertAllocated(name + " String", () -> filter.process(json), 2 * INPUT_SIZE);
			assertAllocated(name + " StringBuilder", () -> {
				StringBuilder output = new StringBuilder();
				assertTrue(filter.process(chars, 0, chars.length, output));
				return output.toString();
			}, 0);
		}
	}

	@Test
	public void testScalarLongerThanMaxSize() {
		// max size does not apply, so the output must grow beyond it
		String json = "\"" + "x".repeat(100_000) + "\"";
		for(JsonFilter filter : FILTERS) {
			String name = filter.getClass().getSimpleName();
			assertEquals(json, filter.process(json), name);
			assertEquals(json, new String(filter.process(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8), name);
		}
	}

	@Test
	public void testDocumentsSlightlyLongerThanMaxSize() {
		// the stream grows by at least 16 KB, so it should not have to
		String string = "\"" + "a".repeat(MAX_SIZE - 1) + "\"";
		String array = "[" + "1,".repeat((MAX_SIZE - 2) / 2) + "10]";
		for(String json : new String[] {string, array}) {
			byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
			for(JsonFilter filter : FILTERS) {
				String name = filter.getClass().getSimpleName() + " " + json.charAt(0);
				assertAllocated(name, () -> filter.process(bytes));
				assertAllocated(name + " metrics", () -> filter.process(bytes, new DefaultJsonFilterMetrics()));
			}
			if(json == string) {
				for(JsonFilter filter : FILTERS) {
					assertEquals(json, new String(filter.process(bytes), StandardCharsets.UTF_8));
				}
			}
		}
	}

	@Test
	public void testAlwaysConstrainedDocumentWithinMaxSize() {
		// the capacity is the input length, also when the filter always takes the max size path
		String json = "{\"id\":222222}";
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		for(int maxSize : new int[] {-1, 1024 * 1024}) {
			JsonFilter filter = new PathMaxSizeMaxStringLengthJsonFilter(-1, maxSize, -1, new String[] {"/id"}, null) {
				@Override
				protected boolean mustConstrainMaxSize(int length) {
					return true;
				}
			};
			assertEquals("{\"id\":\"*\"}", filter.process(json.toCharArray()));
			assertEquals("{\"id\":\"*\"}", new String(filter.process(bytes), StandardCharsets.UTF_8));
			assertAllocated("byte[] " + maxSize, () -> filter.process(bytes));
			assertAllocated("char[] " + maxSize, () -> filter.process(json.toCharArray()).getBytes(StandardCharsets.UTF_8));
		}
	}

	private static void assertAllocated(String name, Supplier<byte[]> filter) {
		com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
		// first calls load classes and create reusable parser buffers
		for(int i = 0; i < 5; i++) {
			assertNotNull(filter.get(), name);
		}
		long before = threads.getCurrentThreadAllocatedBytes();
		filter.get();
		long allocated = threads.getCurrentThreadAllocatedBytes() - before;
		assertTrue(allocated < 8 * 1024, name + " allocated " + allocated);
	}

	private static void assertAllocated(String name, Supplier<String> filter, long input) {
		com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
		// first call loads classes
		filter.get();
		long before = threads.getCurrentThreadAllocatedBytes();
		String output = filter.get();
		long allocated = threads.getCurrentThreadAllocatedBytes() - before;

		assertNotNull(output, name);
		assertTrue(output.length() <= MAX_SIZE && output.startsWith("[0,1,1") && output.endsWith("]"), name + ": " + output);
		assertTrue(allocated - input < MAX_ALLOCATED, name + " allocated " + allocated);
	}

}
