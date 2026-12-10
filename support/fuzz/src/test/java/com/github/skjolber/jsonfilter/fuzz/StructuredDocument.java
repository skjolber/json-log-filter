package com.github.skjolber.jsonfilter.fuzz;

/**
 * A JSON document chosen by bytes: any bytes give a valid document, so that a fuzzer which mutates bytes stays within valid JSON.
 * Each byte picks the next part: a value type, the number of fields, a key (mostly one which the paths name, sometimes escaped),
 * string content (escapes, surrogate pairs, multi-byte characters, characters which are structural outside strings), numbers,
 * and whitespace. When the bytes run out, every choice is the first one, so the document closes.
 */

public final class StructuredDocument {

	static final String[] KEYS = {"key", "key1", "key2", "key3", "a", "b", "c", "d", "child1", "child2", "child3", "parent", "grandparent", "version",
			"references", "firstName", "address", "value", "name", "f0", "f1"};

	private static final String[] STRING_PARTS = {"\\\"", "\\\\", "\\/", "\\b", "\\f", "\\n", "\\r", "\\t", "\\u00e5", "\\uD83D\\uDE00", "\\u0000", "æ", "€", "😀",
			"{", "}", "[", "]", ",", ":", " ", "tru", "nul", "fals"};

	private static final String[] NUMBERS = {"0", "-1", "1.5", "-0.25", "1e3", "1E-3", "-1.5e+10", "123456789012345678901234567890", "0.0000001", "9223372036854775808"};

	private static final String WHITESPACE = " \t\r\n";

	private final byte[] bytes;
	private int index;
	private final StringBuilder builder = new StringBuilder();

	private StructuredDocument(byte[] bytes) {
		this.bytes = bytes;
	}

	public static String decode(byte[] bytes) {
		StructuredDocument document = new StructuredDocument(bytes);
		document.whitespace();
		document.value(0);
		document.whitespace();
		return document.builder.toString();
	}

	private int next() {
		if(index < bytes.length) {
			return bytes[index++] & 0xFF;
		}
		return 0;
	}

	private boolean exhausted() {
		return index >= bytes.length;
	}

	private void value(int depth) {
		int type = next() % (depth < 12 ? 7 : 5);
		switch(type) {
		case 0: string(); break;
		case 1: builder.append(NUMBERS[next() % NUMBERS.length]); break;
		case 2: builder.append(next() % 2 == 0 ? "true" : "false"); break;
		case 3: builder.append("null"); break;
		case 4: string(); break;
		case 5: object(depth + 1); break;
		default: array(depth + 1);
		}
	}

	private void object(int depth) {
		builder.append('{');
		int count = exhausted() ? 0 : next() % 6;
		for(int i = 0; i < count; i++) {
			if(i > 0) {
				whitespace();
				builder.append(',');
			}
			whitespace();
			key();
			whitespace();
			builder.append(':');
			whitespace();
			value(depth);
		}
		whitespace();
		builder.append('}');
	}

	private void array(int depth) {
		builder.append('[');
		int count = exhausted() ? 0 : next() % 6;
		for(int i = 0; i < count; i++) {
			if(i > 0) {
				whitespace();
				builder.append(',');
			}
			whitespace();
			value(depth);
		}
		whitespace();
		builder.append(']');
	}

	private void key() {
		int choice = next();
		if(choice < 192) {
			String key = KEYS[choice % KEYS.length];
			if(choice >= 160) {
				// one character escaped, which the filters must decode before matching
				int k = next() % key.length();
				key = key.substring(0, k) + String.format("\\u%04x", (int)key.charAt(k)) + key.substring(k + 1);
			}
			builder.append('"').append(key).append('"');
		} else {
			string();
		}
	}

	private void string() {
		builder.append('"');
		int length = next() % 48;
		for(int i = 0; i < length && !exhausted(); i++) {
			int c = next();
			if(c < 48) {
				builder.append(STRING_PARTS[c % STRING_PARTS.length]);
			} else {
				builder.append((char)('a' + c % 26));
			}
		}
		builder.append('"');
	}

	private void whitespace() {
		if(index < bytes.length && (bytes[index] & 0xFF) >= 224) {
			int length = (next() - 224) * 3;
			for(int i = 0; i < length; i++) {
				builder.append(WHITESPACE.charAt(i % 4 == 0 ? 2 + (i & 1) : 0));
			}
		}
	}
}
