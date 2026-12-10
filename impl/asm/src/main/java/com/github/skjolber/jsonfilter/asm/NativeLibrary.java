package com.github.skjolber.jsonfilter.asm;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * Loads the assembly library (src/main/asm) for linux x86-64 with AVX2 and BMI1.
 * <br>
 * The filter function is bound as a critical downcall which may access the Java heap directly,
 * so that the input and output arrays are not copied.
 * <br>
 * Set the system property {@value #DISABLED_PROPERTY} to {@code true} to not load it, or {@value #LIBRARY_PROPERTY}
 * to the path of a library to load in place of the bundled one (for example to profile it, which needs the file).
 */

public final class NativeLibrary {

	public static final String DISABLED_PROPERTY = "jsonfilter.asm.disabled";
	public static final String LIBRARY_PROPERTY = "jsonfilter.asm.library";

	/** must match ABI_VERSION in jsonlogfilter.S */
	private static final int ABI_VERSION = 2;

	private static final String RESOURCE = "/native/linux-x86-64/libjsonlogfilter.so";

	/** int32 jlf_process_max_size(config, chars, charsLength, out, outCapacity, state) */
	static final MethodHandle PROCESS_MAX_SIZE;
	/** int32 jlf_process_fits(config, chars, charsLength, out, outCapacity, state) */
	static final MethodHandle PROCESS_FITS;
	private static final Throwable UNAVAILABLE_CAUSE;

	static {
		MethodHandle[] handles = null;
		Throwable cause = null;
		try {
			handles = load();
		} catch(Throwable e) {
			cause = e;
		}
		PROCESS_MAX_SIZE = handles != null ? handles[0] : null;
		PROCESS_FITS = handles != null ? handles[1] : null;
		UNAVAILABLE_CAUSE = cause;
	}

	private NativeLibrary() {
	}

	private static MethodHandle[] load() throws Throwable {
		if(Boolean.getBoolean(DISABLED_PROPERTY)) {
			throw new IllegalStateException("Disabled via system property " + DISABLED_PROPERTY);
		}
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
		if(!os.contains("linux") || !(arch.equals("amd64") || arch.equals("x86_64"))) {
			throw new IllegalStateException("Unsupported platform " + os + "/" + arch);
		}

		String library = System.getProperty(LIBRARY_PROPERTY);
		if(library != null) {
			return bind(SymbolLookup.libraryLookup(Path.of(library), Arena.global()));
		}

		Path file = Files.createTempFile("jsonlogfilter", ".so");
		try {
			try (InputStream in = NativeLibrary.class.getResourceAsStream(RESOURCE)) {
				if(in == null) {
					throw new IllegalStateException("Missing " + RESOURCE);
				}
				Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
			}
			return bind(SymbolLookup.libraryLookup(file, Arena.global()));
		} finally {
			// the library stays mapped
			Files.deleteIfExists(file);
		}
	}

	private static MethodHandle[] bind(SymbolLookup lookup) throws Throwable {
		Linker linker = Linker.nativeLinker();

		MethodHandle abiVersion = linker.downcallHandle(lookup.find("jlf_abi_version").orElseThrow(), FunctionDescriptor.of(JAVA_INT));
		int version = (int)abiVersion.invokeExact();
		if(version != ABI_VERSION) {
			throw new IllegalStateException("Expected ABI version " + ABI_VERSION + ", got " + version);
		}
		MethodHandle cpuSupported = linker.downcallHandle(lookup.find("jlf_cpu_supported").orElseThrow(), FunctionDescriptor.of(JAVA_INT));
		if((int)cpuSupported.invokeExact() != 1) {
			throw new IllegalStateException("CPU without AVX2 and BMI1");
		}

		FunctionDescriptor descriptor = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS, JAVA_LONG, ADDRESS);
		return new MethodHandle[] {
			linker.downcallHandle(lookup.find("jlf_process_max_size").orElseThrow(), descriptor, Linker.Option.critical(true)),
			linker.downcallHandle(lookup.find("jlf_process_fits").orElseThrow(), descriptor, Linker.Option.critical(true))
		};
	}

	public static boolean isAvailable() {
		return PROCESS_MAX_SIZE != null;
	}

	public static Throwable getUnavailableCause() {
		return UNAVAILABLE_CAUSE;
	}
}
