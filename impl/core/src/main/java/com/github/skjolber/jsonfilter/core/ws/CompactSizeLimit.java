package com.github.skjolber.jsonfilter.core.ws;

import java.util.Arrays;
import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;

/** Trim an already compacted document in its output buffer. */
final class CompactSizeLimit {

	private CompactSizeLimit() {
	}

	static void trim(IntUnaryOperator at, IntConsumer resize, IntConsumer append, int start, int end, int maxSize,
			CompactReplacements replacements) {
		int limit = start + maxSize;
		char[] closing = new char[32];
		int depth = 0;
		int pos = end;
		loop:
		while(pos > start) {
			if(replacements != null) {
				pos = replacements.skipReplacement(pos);
			}
			int c = at.applyAsInt(--pos);
			switch(c) {
				case '}':
				case ']':
					if(depth == closing.length) {
						closing = Arrays.copyOf(closing, depth * 2);
					}
					closing[depth++] = (char)c;
					break;
				case ',':
					if(pos <= limit - depth) {
						break loop;
					}
					break;
				case '{':
				case '[':
					if(pos + 1 <= limit - depth) {
						pos++;
						break loop;
					}
					depth--;
					break;
				case '"':
					// Ignore punctuation inside a value or field name, including escaped quotes.
					while(pos > start) {
						if(at.applyAsInt(--pos) == '"') {
							int before = pos;
							while(before > start && at.applyAsInt(before - 1) == '\\') {
								before--;
							}
							if(((pos - before) & 1) == 0) {
								break;
							}
							pos = before;
						}
					}
					break;
			}
		}
		resize.accept(pos);
		while(depth > 0) {
			append.accept(closing[--depth]);
		}
	}
}
