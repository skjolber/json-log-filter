package com.github.skjolber.jsonfilter.asm;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

/**
 * Native memory with an inaccessible page on each side (Linux): a read or write just before or after it faults,
 * so that the assembly cannot read beyond the input or write beyond the output without crashing.
 * On the Java heap, such a read would go unnoticed.
 */

public final class GuardedMemory implements AutoCloseable {

	private static final long PAGE = 4096;
	private static final int PROT_NONE = 0;
	private static final int PROT_READ_WRITE = 3;
	private static final int MAP_PRIVATE_ANONYMOUS = 0x22;

	private static final MethodHandle MMAP;
	private static final MethodHandle MPROTECT;
	private static final MethodHandle MUNMAP;

	static {
		Linker linker = Linker.nativeLinker();
		SymbolLookup libc = linker.defaultLookup();
		MMAP = linker.downcallHandle(libc.find("mmap").orElseThrow(), FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG));
		MPROTECT = linker.downcallHandle(libc.find("mprotect").orElseThrow(), FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG, JAVA_INT));
		MUNMAP = linker.downcallHandle(libc.find("munmap").orElseThrow(), FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG));
	}

	private final MemorySegment mapping;
	private final MemorySegment region;

	public GuardedMemory(long size) {
		long regionSize = (size + PAGE - 1) / PAGE * PAGE;
		long total = regionSize + 2 * PAGE;
		try {
			MemorySegment base = (MemorySegment)MMAP.invokeExact(MemorySegment.NULL, total, PROT_READ_WRITE, MAP_PRIVATE_ANONYMOUS, -1, 0L);
			if(base.address() == -1L) {
				throw new IllegalStateException("mmap failed");
			}
			mapping = base.reinterpret(total);
			if((int)MPROTECT.invokeExact(mapping, PAGE, PROT_NONE) != 0 || (int)MPROTECT.invokeExact(mapping.asSlice(PAGE + regionSize), PAGE, PROT_NONE) != 0) {
				throw new IllegalStateException("mprotect failed");
			}
		} catch(RuntimeException | Error e) {
			throw e;
		} catch(Throwable e) {
			throw new IllegalStateException(e);
		}
		region = mapping.asSlice(PAGE, regionSize);
	}

	public long size() {
		return region.byteSize();
	}

	/** the last length bytes, followed by the guard page */
	public MemorySegment atEnd(int length) {
		return region.asSlice(region.byteSize() - length, length);
	}

	/** the first length bytes, after the guard page */
	public MemorySegment atStart(int length) {
		return region.asSlice(0, length);
	}

	@Override
	public void close() {
		try {
			int result = (int)MUNMAP.invokeExact(mapping, mapping.byteSize());
			if(result != 0) {
				throw new IllegalStateException("munmap failed");
			}
		} catch(RuntimeException | Error e) {
			throw e;
		} catch(Throwable e) {
			throw new IllegalStateException(e);
		}
	}
}
