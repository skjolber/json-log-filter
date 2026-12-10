package com.github.skjolber.jsonfilter.fuzz;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Random;
import java.util.stream.Stream;

import com.github.skjolber.jsonfilter.core.pp.Indent;
import com.github.skjolber.jsonfilter.core.pp.PrettyPrintingJsonFilter;

/**
 * Inputs for {@link CoreFuzzTarget}: the seed corpus for Jazzer, and a fuzzer without Jazzer, which mutates the test documents at
 * random with JSON-aware mutations (no coverage guidance). Findings are grouped by signature (check and filter class), and the run
 * goes on after them.
 * <br>
 * Usage:
 * <ul>
 * <li>seeds [directory]: the test documents up to 32 KB (also pretty-printed), generated and structured documents, each with a random header</li>
 * <li>random [seconds] [seed] [findings directory]: mutated inputs</li>
 * <li>baseline [seconds] [seed] [findings directory]: the test documents as they are, with random configurations</li>
 * </ul>
 */

public class CoreFuzzInputs {

	private static final Path SUPPORT_JSON = Paths.get("../test/src/main/resources");
	private static final Path BENCHMARK_JSON = Paths.get("../../benchmark/jmh/src/test/resources/benchmark");

	private static final int MAX_DOCUMENT = 64 * 1024;
	private static final int SAVED_PER_SIGNATURE = 3;

	private static final byte[][] TOKENS;

	static {
		String[] tokens = {"\"", "\\", "\\\"", "\\\\", "\\u00e5", "\\uD83D\\uDE00", "\\uD83D", "\\uDE00", "\\u", "\\u00", "{", "}", "[", "]", ":", ",", "{}", "[]",
				"true", "false", "null", "t", "n", "f", "\"key\":", "\"key3\":", "\"a\":{\"b\":[1,2]}", "æ", "😀", "€", "𝄞", "-1.5e3", "0", " ", "\t", "\r\n",
				"\"version\":", "\"\":\"\"", "1e400", "-0", "0.000"};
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

	public CoreFuzzInputs(List<byte[]> corpus) {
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

	/** A header which decodes to any configuration, mostly with the default messages; not structured. */
	static byte[] header(Random r) {
		byte[] header = new byte[CoreFuzzTarget.HEADER];
		r.nextBytes(header);
		if(r.nextInt(10) < 7) {
			header[5] = 0;
			header[6] = 0;
			header[7] = 0;
		}
		header[4] &= ~2;
		return header;
	}

	static byte[] input(byte[] header, byte[] document) {
		byte[] data = Arrays.copyOf(header, header.length + document.length);
		System.arraycopy(document, 0, data, header.length, document.length);
		return data;
	}

	/** An input: mostly a test document or a generated one, mutated; sometimes a structured document. */
	byte[] input(Random r) {
		byte[] header = header(r);
		if(r.nextInt(10) == 0) {
			header[4] |= 2;
			byte[] bytes = new byte[r.nextInt(400)];
			r.nextBytes(bytes);
			return input(header, bytes);
		}
		return input(header, document(r));
	}

	byte[] document(Random r) {
		byte[] document;
		int kind = r.nextInt(100);
		if(kind < 10) {
			StringBuilder builder = new StringBuilder();
			generate(builder, r, 0);
			document = builder.toString().getBytes(StandardCharsets.UTF_8);
		} else {
			List<byte[]> source = kind < 85 && !smallCorpus.isEmpty() ? smallCorpus : corpus;
			document = source.get(r.nextInt(source.size()));
		}
		int mutations = r.nextInt(4) == 0 ? 0 : 1 + (int)Math.min(20, -Math.log(1 - r.nextDouble()) * 2);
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
					String key = StructuredDocument.KEYS[r.nextInt(StructuredDocument.KEYS.length)];
					if(r.nextInt(4) == 0) {
						int k = r.nextInt(key.length());
						key = key.substring(0, k) + String.format("\\u%04x", (int)key.charAt(k)) + key.substring(k + 1);
					}
					return insert(delete(in, begin + 1, i - begin - 1), begin + 1, key.getBytes(StandardCharsets.UTF_8));
				}
			}
			return in;
		}
		case 9: { // a long string
			StringBuilder builder = new StringBuilder("\"");
			int count = r.nextInt(150);
			for(int i = 0; i < count; i++) {
				switch(r.nextInt(16)) {
				case 0: builder.append("\\\""); break;
				case 1: builder.append("\\\\"); break;
				case 2: builder.append("\\u00e5"); break;
				case 3: builder.append("ø"); break;
				case 4: builder.append("\\uD83D\\uDE00"); break;
				case 5: builder.append("😀"); break;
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
				builder.append('"').append(StructuredDocument.KEYS[r.nextInt(StructuredDocument.KEYS.length)]).append('"');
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
		for(int i = 0; i < 300; i++) {
			byte[] header = header(r);
			header[4] |= 2;
			byte[] bytes = new byte[r.nextInt(400)];
			r.nextBytes(bytes);
			Files.write(directory.resolve(String.format("seed-%05d", count++)), input(header, bytes));
		}
		System.out.println("Wrote " + count + " seeds to " + directory);
	}

	/** the input being run, for the watchdog */
	private static volatile byte[] current;
	private static volatile long finished;

	/**
	 * Runs inputs until the time is up, grouping the findings by signature.
	 *
	 * @return the number of signatures found
	 */
	private static int run(boolean mutate, long seconds, long seed, Path findings) throws IOException {
		List<byte[]> corpus = corpus(64 * 1024);
		CoreFuzzInputs inputs = new CoreFuzzInputs(corpus);
		Random r = new Random(seed);
		System.out.println((mutate ? "Random inputs" : "Baseline: the test documents with random configurations") + " for " + seconds + " s with seed " + seed + ", "
				+ corpus.size() + " documents");
		Files.createDirectories(findings);
		watchdog(findings);

		Map<String, Integer> signatures = new LinkedHashMap<>();
		long start = System.currentTimeMillis();
		long deadline = start + seconds * 1000;
		long nextReport = start + 60_000;
		while(System.currentTimeMillis() < deadline) {
			byte[] data = mutate ? inputs.input(r) : input(header(r), corpus.get(r.nextInt(corpus.size())));
			current = data;
			String signature;
			String description;
			try {
				CoreFuzzTarget.Finding finding = CoreFuzzTarget.check(data);
				signature = finding == null ? null : finding.signature;
				description = finding == null ? null : finding.toString();
			} catch(Throwable e) {
				signature = "check-threw " + e.getClass().getSimpleName();
				description = signature + ": " + e + " at " + Arrays.toString(Arrays.copyOf(e.getStackTrace(), Math.min(5, e.getStackTrace().length)));
			}
			finished++;
			if(signature != null) {
				int count = signatures.merge(signature, 1, Integer::sum);
				if(count <= SAVED_PER_SIGNATURE) {
					Path file = findings.resolve(signature.replaceAll("[^A-Za-z0-9-]+", "_") + "-" + count);
					Files.write(file, data);
					Files.writeString(findings.resolve(file.getFileName() + ".txt"), description + "\n\n" + CoreFuzzTarget.decode(data) + "\n");
					if(count == 1) {
						System.out.println("FINDING " + signature + " after " + (System.currentTimeMillis() - start) + " ms, " + CoreFuzzTarget.STATISTICS.inputs
								+ " inputs: " + file + "\n  " + description.lines().limit(6).reduce((a, b) -> a + "\n  " + b).orElse(""));
					}
				}
			}
			if(System.currentTimeMillis() >= nextReport) {
				System.out.println(((System.currentTimeMillis() - start) / 1000) + " s: " + CoreFuzzTarget.STATISTICS.inputs + " inputs, findings " + signatures);
				nextReport += 60_000;
			}
		}
		current = null;
		System.out.println("Done: " + CoreFuzzTarget.STATISTICS);
		System.out.println("Findings by signature: " + (signatures.isEmpty() ? "none" : ""));
		signatures.forEach((k, v) -> System.out.println("  " + v + "  " + k));
		return signatures.size();
	}

	/** A Java loop which does not end still reaches safepoints, so a thread can save the input and stop the JVM. */
	private static void watchdog(Path findings) {
		Thread thread = new Thread(() -> {
			long last = -1;
			long lastChange = System.currentTimeMillis();
			while(true) {
				try {
					Thread.sleep(5_000);
				} catch(InterruptedException e) {
					return;
				}
				long now = System.currentTimeMillis();
				if(finished != last) {
					last = finished;
					lastChange = now;
				} else if(current != null && now - lastChange > 60_000) {
					try {
						Path file = findings.resolve("hang-" + now);
						Files.write(file, current);
						System.out.println("FINDING hang: no input finished for 60 s, saved to " + file + "\n" + CoreFuzzTarget.decode(current));
					} catch(IOException e) {
						e.printStackTrace();
					}
					Runtime.getRuntime().halt(3);
				}
			}
		});
		thread.setDaemon(true);
		thread.start();
	}

	/** Delete chunks of the bytes after the header for as long as the finding keeps its signature, for at most the given seconds. */
	private static void minimize(Path input, Path output, long seconds) throws IOException {
		byte[] data = Files.readAllBytes(input);
		CoreFuzzTarget.Finding finding = CoreFuzzTarget.check(data);
		if(finding == null) {
			System.out.println(input + ": no finding");
			System.exit(1);
		}
		String signature = finding.signature;
		long deadline = System.currentTimeMillis() + seconds * 1000;
		int chunk = Math.max(1, (data.length - CoreFuzzTarget.HEADER) / 2);
		while(chunk >= 1 && System.currentTimeMillis() < deadline) {
			boolean removed = false;
			for(int start = CoreFuzzTarget.HEADER; start + chunk <= data.length && System.currentTimeMillis() < deadline; ) {
				byte[] candidate = new byte[data.length - chunk];
				System.arraycopy(data, 0, candidate, 0, start);
				System.arraycopy(data, start + chunk, candidate, start, data.length - start - chunk);
				CoreFuzzTarget.Finding f = CoreFuzzTarget.check(candidate);
				if(f != null && f.signature.equals(signature)) {
					data = candidate;
					removed = true;
				} else {
					start += chunk;
				}
			}
			System.out.println("chunk " + chunk + ": " + (data.length - CoreFuzzTarget.HEADER) + " bytes after the header");
			if(!removed) {
				chunk /= 2;
			}
		}
		Files.write(output, data);
		Files.writeString(output.resolveSibling(output.getFileName() + ".txt"), CoreFuzzTarget.check(data) + "\n\n" + CoreFuzzTarget.decode(data) + "\n");
		System.out.println(signature + ": " + output + " (" + data.length + " bytes)");
	}

	public static void main(String[] args) throws Exception {
		String mode = args.length > 0 ? args[0] : "";
		switch(mode) {
		case "seeds":
			seeds(Paths.get(args.length > 1 ? args[1] : "target/fuzz/seeds"));
			break;
		case "random":
		case "baseline":
			int found = run(mode.equals("random"), args.length > 1 ? Long.parseLong(args[1]) : 60, args.length > 2 ? Long.parseLong(args[2]) : System.nanoTime(),
					Paths.get(args.length > 3 ? args[3] : "target/fuzz/findings"));
			System.exit(found == 0 ? 0 : 1);
			break;
		case "minimize":
			minimize(Paths.get(args[1]), Paths.get(args.length > 2 ? args[2] : args[1] + ".min"), args.length > 3 ? Long.parseLong(args[3]) : 120);
			break;
		case "replay":
			int failed = 0;
			for(int i = 1; i < args.length; i++) {
				Map<String, Long> before = new TreeMap<>(CoreFuzzTarget.STATISTICS.tolerated);
				CoreFuzzTarget.Finding finding = CoreFuzzTarget.check(Files.readAllBytes(Paths.get(args[i])));
				List<String> rules = new ArrayList<>();
				CoreFuzzTarget.STATISTICS.tolerated.forEach((rule, count) -> {
					if(!count.equals(before.get(rule))) {
						rules.add(rule);
					}
				});
				System.out.println(args[i] + ": " + (finding == null ? "ok" : finding.signature) + (rules.isEmpty() ? "" : ", tolerated " + rules));
				if(finding != null) {
					failed++;
				}
			}
			System.exit(failed == 0 ? 0 : 1);
			break;
		default:
			System.err.println("Usage: CoreFuzzInputs seeds [directory] | replay files... | random [seconds] [seed] [findings directory] | baseline [seconds] [seed] [findings directory]");
			System.exit(2);
		}
	}
}
