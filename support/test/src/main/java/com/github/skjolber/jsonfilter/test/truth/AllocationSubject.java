package com.github.skjolber.jsonfilter.test.truth;

import static com.google.common.truth.Fact.fact;
import static com.google.common.truth.Fact.simpleFact;
import static com.google.common.truth.Truth.assertAbout;
import static com.google.common.truth.Truth.assertWithMessage;

import java.lang.management.ManagementFactory;
import java.util.function.Supplier;

import com.google.common.truth.FailureMetadata;
import com.google.common.truth.Subject;

/**
 * Propositions for the memory which an operation allocates, i.e. a call to a filter.<br><br>
 *
 * The operation is first called a few times, so that classes are loaded and reusable buffers are created.
 * Then the bytes allocated by the current thread in a single call are measured.
 */
public class AllocationSubject extends Subject {

	/** Calls before the measured call. */
	public static final int DEFAULT_WARMUP_CALLS = 5;

	public static AllocationSubject assertThat(Supplier<?> operation) {
		return assertAbout(allocations()).that(operation);
	}

	/**
	 * @param description included in the failure message, i.e. the name of the filter
	 * @param operation operation to measure
	 * @return subject
	 */

	public static AllocationSubject assertThat(String description, Supplier<?> operation) {
		return assertWithMessage(description).about(allocations()).that(operation);
	}

	public static Subject.Factory<AllocationSubject, Supplier<?>> allocations() {
		return AllocationSubject::new;
	}

	private final Supplier<?> actual;
	private int warmupCalls = DEFAULT_WARMUP_CALLS;

	private AllocationSubject(FailureMetadata metadata, Supplier<?> actual) {
		super(metadata, actual);
		this.actual = actual;
	}

	public AllocationSubject withWarmupCalls(int warmupCalls) {
		this.warmupCalls = warmupCalls;
		return this;
	}

	/**
	 * Check that a call returns a result, and allocates less than the given number of bytes.
	 *
	 * @param bytes number of bytes
	 */

	public void allocatesLessThan(long bytes) {
		com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();

		for(int i = 0; i < warmupCalls; i++) {
			if(actual.get() == null) {
				failWithoutActual(simpleFact("expected a result, but there was none"));
				return;
			}
		}

		long before = threads.getCurrentThreadAllocatedBytes();
		Object result = actual.get();
		long allocated = threads.getCurrentThreadAllocatedBytes() - before;

		if(result == null) {
			failWithoutActual(simpleFact("expected a result, but there was none"));
		} else if(allocated >= bytes) {
			failWithoutActual(fact("expected to allocate less than", bytes + " bytes"), fact("but allocated", allocated + " bytes"));
		}
	}
}
