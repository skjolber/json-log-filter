package com.github.skjolber.jsonfilter.asm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import com.github.skjolber.jsonfilter.core.pp.Indent;
import com.github.skjolber.jsonfilter.core.pp.PrettyPrintingJsonFilter;

/**
 * Inputs for {@link AsmFuzzTarget}: the seed corpus for Jazzer, and a fuzzer without Jazzer, which mutates the test documents
 * at random with JSON-aware mutations (without coverage guidance).
 * <br>
 * Usage:
 * <ul>
 * <li>seeds [directory]: writes the seed corpus, the test documents of up to 32 KB (also pretty-printed) and generated ones, each with a random header</li>
 * <li>random [seconds] [seed] [findings directory]: runs random inputs until the first finding, or until the time is up</li>
 * </ul>
 */

public class AsmFuzzInputs {

	private static final Path SUPPORT_JSON = Paths.get("../../support/test/src/main/resources");
	private static final Path BENCHMARK_JSON = Paths.get("../../benchmark/jmh/src/test/resources/benchmark");

	private static final int MAX_DOCUMENT = 64 * 1024;

	private static final String[] KEYS = {"key", "key1", "key2", "key3", "a", "b", "c", "d", "child1", "child2", "child3", "parent", "grandparent", "version",
			"references", "CVE_Items", "cve", "firstName", "address", "value", "name"};

	private static final byte[][] TOKENS;

	static {
		String[] tokens = {"\"", "\\", "\\\"", "\\\\", "\\u00e5", "\\uD83D\\uDE00", "\\uD83D", "\\uDE00", "\\u", "\\u00", "{", "}", "[", "]", ":", ",", "{}", "[]",
				"true", "false", "null", "t", "n", "f", "\"key\":", "\"key3\":", "\"a\":{\"b\":[1,2]}", "æ", "😀", "€", "𝄞", "-1.5e3", "0", " ", "\t", "\r\n",
				"\"version\":", "\"references\":[", "\"\":\"\""};
		List<byte[]> list = new ArrayList<>();
		for(String token : tokens) {
			list.add(token.getBytes(StandardCharsets.UTF_8));
		}
		for(int b : new int[] {0x00, 0x1F, 0x7F, 0x80, 0xBF, 0xC3, 0xE2, 0xF0, 0xFF}) {
			list.add(new byte[] {(byte)b});
		}
		TOKENS = list.toArray(new byte[0][]);
	}

	private final List<byte[]> corpus;
	private final List<byte[]> smallCorpus = new ArrayList<>();

	public AsmFuzzInputs(List<byte[]> corpus) {
		this.corpus = corpus;
		for(byte[] document : corpus) {
			if(document.length <= 4096) {
				smallCorpus.add(document);
			}
		}
	}

	/** The test documents up to a size, and pretty-printed. */
	public static List<byte[]> corpus(int maxLength) throws IOException {
		List<byte[]> documents = new ArrayList<>();
		List<Path> files = new ArrayList<>();
		for(Path root : new Path[] {SUPPORT_JSON, BENCHMARK_JSON}) {
			try (Stream<Path> stream = Files.walk(root)) {
				stream.filter(p -> p.toString().endsWith(".json")).sorted().forEach(files::add);
			}
		}
		PrettyPrintingJsonFilter prettyPrinter = new PrettyPrintingJsonFilter(Indent.newBuilder().build());
		for(Path file : files) {
			byte[] bytes = Files.readAllBytes(file);
			if(bytes.length > maxLength) {
				continue;
			}
			documents.add(bytes);
			try {
				byte[] pretty = prettyPrinter.process(bytes);
				if(pretty != null && !Arrays.equals(pretty, bytes) && pretty.length <= maxLength) {
					documents.add(pretty);
				}
			} catch(Exception e) {
				// not valid
			}
		}
		return documents;
	}

	/** A header which decodes to any configuration, mostly with the default messages. */
	static byte[] header(Random r) {
		byte[] header = new byte[AsmFuzzTarget.HEADER];
		r.nextBytes(header);
		if(r.nextInt(10) < 7) {
			header[5] = 0;
			header[6] = 0;
			header[7] = 0;
		}
		header[23] = 0;
		return header;
	}

	static byte[] input(byte[] header, byte[] document) {
		byte[] data = Arrays.copyOf(header, header.length + document.length);
		System.arraycopy(document, 0, data, header.length, document.length);
		return data;
	}

	/** A test document or a generated one, mutated (mostly). */
	byte[] document(Random r) {
		byte[] document;
		int kind = r.nextInt(100);
		if(kind < 10) {
			StringBuilder builder = new StringBuilder();
			generate(builder, r, 0);
			document = builder.toString().getBytes(StandardCharsets.UTF_8);
		} else if(kind < 15) {
			document = AsmDifferentialTest.pruned(r).getBytes(StandardCharsets.UTF_8);
		} else {
			List<byte[]> source = kind < 85 && !smallCorpus.isEmpty() ? smallCorpus : corpus;
			document = source.get(r.nextInt(source.size()));
		}
		int mutations = r.nextInt(10) == 0 ? 0 : 1 + (int)Math.min(20, -Math.log(1 - r.nextDouble()) * 2);
		for(int i = 0; i < mutations && document.length <= MAX_DOCUMENT; i++) {
			document = mutate(document, r);
		}
		if(document.length > MAX_DOCUMENT) {
			document = Arrays.copyOf(document, MAX_DOCUMENT);
		}
		return document;
	}

	private byte[] mutate(byte[] in, Random r) {
		int n = in.length;
		switch(r.nextInt(11)) {
		case 0: { // overwrite with an interesting byte
			if(n == 0) {
				return TOKENS[r.nextInt(TOKENS.length)];
			}
			byte[] out = in.clone();
			out[r.nextInt(n)] = TOKENS[r.nextInt(TOKENS.length)][0];
			return out;
		}
		case 1: { // overwrite with any byte
			if(n == 0) {
				return in;
			}
			byte[] out = in.clone();
			out[r.nextInt(n)] = (byte)r.nextInt(256);
			return out;
		}
		case 2: // insert a token
			return insert(in, r.nextInt(n + 1), TOKENS[r.nextInt(TOKENS.length)]);
		case 3: { // delete a range
			if(n == 0) {
				return in;
			}
			int at = r.nextInt(n);
			return delete(in, at, Math.min(n - at, 1 + r.nextInt(r.nextBoolean() ? 4 : 64)));
		}
		case 4: { // duplicate a range
			if(n == 0) {
				return in;
			}
			int at = r.nextInt(n);
			int count = Math.min(n - at, 1 + r.nextInt(80));
			return insert(in, r.nextInt(n + 1), Arrays.copyOfRange(in, at, at + count));
		}
		case 5: // truncate
			return n == 0 ? in : Arrays.copyOf(in, r.nextInt(n));
		case 6: { // splice in a range of another document
			byte[] other = corpus.get(r.nextInt(corpus.size()));
			if(other.length == 0) {
				return in;
			}
			int at = r.nextInt(other.length);
			int count = Math.min(other.length - at, 1 + r.nextInt(200));
			int to = r.nextInt(n + 1);
			int replace = Math.min(n - to, r.nextInt(64));
			return insert(delete(in, to, replace), to, Arrays.copyOfRange(other, at, at + count));
		}
		case 7: { // a run of whitespace, sometimes with another byte <= 0x20 or >= 0x80
			byte[] run = new byte[r.nextInt(r.nextBoolean() ? 4 : 140)];
			for(int i = 0; i < run.length; i++) {
				run[i] = (byte)" \t\r\n".charAt(r.nextInt(4));
			}
			if(run.length > 0 && r.nextInt(8) == 0) {
				run[r.nextInt(run.length)] = (byte)(r.nextBoolean() ? 0x00 : 0x80 + r.nextInt(128));
			}
			return insert(in, r.nextInt(n + 1), run);
		}
		case 8: { // replace a key by one which the paths name, maybe escaped
			int at = n == 0 ? 0 : r.nextInt(n);
			for(int i = at; i < n - 1; i++) {
				if(in[i] == '"' && in[i + 1] == ':') {
					int begin = i - 1;
					while(begin >= 0 && in[begin] != '"') {
						begin--;
					}
					if(begin < 0) {
						return in;
					}
					String key = KEYS[r.nextInt(KEYS.length)];
					if(r.nextInt(4) == 0) {
						int k = r.nextInt(key.length());
						key = key.substring(0, k) + String.format("\\u%04x", (int)key.charAt(k)) + key.substring(k + 1);
					}
					return insert(delete(in, begin + 1, i - begin - 1), begin + 1, key.getBytes(StandardCharsets.UTF_8));
				}
			}
			return in;
		}
		case 9: { // a long string, across 32 and 64 byte boundaries
			StringBuilder builder = new StringBuilder("\"");
			int count = r.nextInt(150);
			for(int i = 0; i < count; i++) {
				switch(r.nextInt(16)) {
				case 0: builder.append("\\\""); break;
				case 1: builder.append("\\\\"); break;
				case 2: builder.append("\\u00e5"); break;
				case 3: builder.append("ø"); break;
				default: builder.append((char)('a' + r.nextInt(26)));
				}
			}
			builder.append('"');
			return insert(in, r.nextInt(n + 1), builder.toString().getBytes(StandardCharsets.UTF_8));
		}
		default: { // a generated value
			StringBuilder builder = new StringBuilder();
			value(builder, r, 2);
			return insert(in, r.nextInt(n + 1), builder.toString().getBytes(StandardCharsets.UTF_8));
		}
		}
	}

	private static byte[] insert(byte[] in, int at, byte[] bytes) {
		byte[] out = new byte[in.length + bytes.length];
		System.arraycopy(in, 0, out, 0, at);
		System.arraycopy(bytes, 0, out, at, bytes.length);
		System.arraycopy(in, at, out, at + bytes.length, in.length - at);
		return out;
	}

	private static byte[] delete(byte[] in, int at, int count) {
		byte[] out = new byte[in.length - count];
		System.arraycopy(in, 0, out, 0, at);
		System.arraycopy(in, at + count, out, at, in.length - at - count);
		return out;
	}

	static void generate(StringBuilder builder, Random r, int depth) {
		whitespace(builder, r);
		boolean array = r.nextInt(3) == 0;
		builder.append(array ? '[' : '{');
		int count = r.nextInt(6);
		for(int i = 0; i < count; i++) {
			if(i > 0) {
				builder.append(',');
			}
			whitespace(builder, r);
			if(!array) {
				builder.append('"').append(KEYS[r.nextInt(KEYS.length)]).append('"');
				whitespace(builder, r);
				builder.append(':');
				whitespace(builder, r);
			}
			if(depth < 5 && r.nextInt(3) == 0) {
				generate(builder, r, depth + 1);
			} else {
				value(builder, r, depth);
			}
			whitespace(builder, r);
		}
		builder.append(array ? ']' : '}');
	}

	private static void value(StringBuilder builder, Random r, int depth) {
		switch(r.nextInt(depth < 4 ? 8 : 7)) {
		case 0: builder.append("true"); break;
		case 1: builder.append("false"); break;
		case 2: builder.append("null"); break;
		case 3: builder.append(r.nextInt(2000000) - 1000); break;
		case 4:
		case 5:
		case 6: {
			builder.append('"');
			int length = r.nextInt(r.nextBoolean() ? 12 : 90);
			for(int k = 0; k < length; k++) {
				switch(r.nextInt(20)) {
				case 0: builder.append("\\\""); break;
				case 1: builder.append("\\\\"); break;
				case 2: builder.append("\\u00e5"); break;
				case 3: builder.append("\\uD83D\\uDE00"); break;
				case 4: builder.append("æ"); break;
				case 5: builder.append("😀"); break;
				default: builder.append("ab[]{}tnf ,:xyz".charAt(r.nextInt(15)));
				}
			}
			builder.append('"');
			break;
		}
		default: generate(builder, r, depth + 1);
		}
	}

	private static void whitespace(StringBuilder builder, Random r) {
		if(r.nextInt(3) == 0) {
			int length = r.nextInt(r.nextBoolean() ? 3 : 40);
			for(int i = 0; i < length; i++) {
				builder.append(" \t\r\n".charAt(r.nextInt(4)));
			}
		}
	}

	private static void seeds(Path directory) throws IOException {
		Files.createDirectories(directory);
		Random r = new Random(1);
		int count = 0;
		for(byte[] document : corpus(32 * 1024)) {
			Files.write(directory.resolve(String.format("seed-%05d", count++)), input(header(r), document));
		}
		for(int i = 0; i < 300; i++) {
			StringBuilder builder = new StringBuilder();
			generate(builder, r, 0);
			Files.write(directory.resolve(String.format("seed-%05d", count++)), input(header(r), builder.toString().getBytes(StandardCharsets.UTF_8)));
		}
		for(int i = 0; i < 60; i++) {
			Files.write(directory.resolve(String.format("seed-%05d", count++)), input(header(r), AsmDifferentialTest.pruned(r).getBytes(StandardCharsets.UTF_8)));
		}
		System.out.println("Wrote " + count + " seeds to " + directory);
	}

	private static int random(long seconds, long seed, Path findings) throws IOException {
		AsmFuzzTarget.fuzzerInitialize();
		AsmFuzzInputs inputs = new AsmFuzzInputs(corpus(64 * 1024));
		Random r = new Random(seed);
		System.out.println("Random inputs for " + seconds + " s with seed " + seed);
		long start = System.currentTimeMillis();
		long deadline = start + seconds * 1000;
		while(System.currentTimeMillis() < deadline) {
			byte[] data = input(header(r), inputs.document(r));
			String difference;
			try {
				difference = AsmFuzzTarget.check(data);
			} catch(Throwable e) {
				difference = e.toString();
			}
			if(difference != null) {
				Files.createDirectories(findings);
				Path file = findings.resolve("random-" + System.currentTimeMillis());
				Files.write(file, data);
				System.out.println("FINDING after " + (System.currentTimeMillis() - start) + " ms, " + AsmFuzzTarget.STATISTICS.inputs + " inputs: " + file + "\n"
						+ difference + "\n" + AsmFuzzTarget.decode(data));
				return 1;
			}
		}
		System.out.println("No finding in " + seconds + " s");
		return 0;
	}

	public static void main(String[] args) throws Exception {
		switch(args.length > 0 ? args[0] : "") {
		case "seeds":
			seeds(Paths.get(args.length > 1 ? args[1] : "target/fuzz/seeds"));
			break;
		case "random":
			int exit = random(args.length > 1 ? Long.parseLong(args[1]) : 60, args.length > 2 ? Long.parseLong(args[2]) : System.nanoTime(),
					Paths.get(args.length > 3 ? args[3] : "target/fuzz/findings"));
			System.exit(exit);
			break;
		default:
			System.err.println("Usage: AsmFuzzInputs seeds [directory] | random [seconds] [seed] [findings directory]");
			System.exit(2);
		}
	}
}
