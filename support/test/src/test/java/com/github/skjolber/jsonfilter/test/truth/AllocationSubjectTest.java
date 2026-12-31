package com.github.skjolber.jsonfilter.test.truth;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

public class AllocationSubjectTest {

	private static final int SIZE = 1024 * 1024;

	@Test
	public void testAllocatesLessThan() {
		AllocationSubject.assertThat(() -> new byte[SIZE]).allocatesLessThan(2 * SIZE);
		AllocationSubject.assertThat(() -> new byte[SIZE]).withWarmupCalls(0).allocatesLessThan(2 * SIZE);
	}

	@Test
	public void testAllocatesMore() {
		AssertionError error = assertThrows(AssertionError.class, () -> AllocationSubject.assertThat("one megabyte", () -> new byte[SIZE]).allocatesLessThan(SIZE));

		assertThat(error).hasMessageThat().contains("one megabyte");
		assertThat(error).hasMessageThat().contains("expected to allocate less than: 1048576 bytes");
		assertThat(error).hasMessageThat().contains("but allocated");
	}

	@Test
	public void testNoResult() {
		AssertionError error = assertThrows(AssertionError.class, () -> AllocationSubject.assertThat(() -> null).allocatesLessThan(SIZE));

		assertThat(error).hasMessageThat().contains("expected a result, but there was none");
	}
}
