package com.github.skjolber.jsonfilter.jackson;
import java.io.IOException;

import org.apache.commons.io.output.StringBuilderWriter;

import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import com.github.skjolber.jsonfilter.JsonFilterMetrics;
import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;
import com.github.skjolber.jsonfilter.base.AbstractJsonFilter;

public class JacksonMaxStringLengthJsonFilter extends AbstractJsonFilter implements JacksonJsonFilter {

	public static void writeMaxStringLength(final JsonParser parser, JsonGenerator generator, StringBuilder builder, int maxStringLength, char[] truncateStringValue)
			throws IOException {

		writeMaxStringLength(parser, generator, builder, maxStringLength, truncateStringValue, null);
	}

	static void writeMaxStringLength(JsonParser parser, JsonGenerator generator, StringBuilder builder, int maxStringLength, char[] truncateStringValue,
			JsonFilterMetrics metrics) throws IOException {
		char[] textCharacters = parser.getTextCharacters();
		int textOffset = parser.getTextOffset();
		int textLength = parser.getTextLength();

		// for UTF-8 output the truncate message counts in bytes, so that truncation never makes the value longer
		boolean utf8 = JacksonOutputSize.isUtf8(generator);
		int keepLength = getTruncatedLength(textCharacters, textOffset, textLength, maxStringLength, JacksonOutputSize.getRawSize(truncateStringValue, utf8));
		if(keepLength != -1) {
			builder.append('"');
			quoteKept(textCharacters, textOffset, textOffset + keepLength, builder, utf8);
			builder.append(truncateStringValue);
			builder.append(textLength - keepLength);
			builder.append('"');

			generator.writeRawValue(builder.toString());
			builder.setLength(0);
			if(metrics != null) {
				metrics.onMaxStringLength(1);
			}
		} else {
			generator.writeString(textCharacters, textOffset, textLength);
		}
	}

	/**
	 * Quote the characters which a truncated value keeps, for a raw value, as the generator writes a string. For UTF-8 output, an
	 * unpaired surrogate (which an escape in the input can give) is escaped, as the UTF-8 generator rejects it in a raw value; a
	 * surrogate pair is kept as it is. For characters, an unpaired surrogate is kept as it is, as the character generator does: so the
	 * output is never longer than the input, which the max size filters rely on (an unpaired surrogate can be a single character in
	 * a char[] input, but not in a byte[] input, which the UTF-8 output is for).
	 *
	 * @param chars characters
	 * @param offset start offset
	 * @param limit end offset
	 * @param builder output
	 * @param utf8 true if the output is UTF-8 bytes, false if characters
	 */

	static void quoteKept(char[] chars, int offset, int limit, StringBuilder builder, boolean utf8) {
		if(!utf8) {
			quoteAsString(chars, offset, limit, builder);
			return;
		}
		int start = offset;
		for(int i = offset; i < limit; i++) {
			char c = chars[i];
			if(Character.isSurrogate(c)) {
				if(Character.isHighSurrogate(c) && i + 1 < limit && Character.isLowSurrogate(chars[i + 1])) {
					i++;
					continue;
				}
				quoteAsString(chars, start, i, builder);
				builder.append('\\').append('u').append(HC[c >> 12]).append(HC[(c >> 8) & 0xF]).append(HC[(c >> 4) & 0xF]).append(HC[c & 0xF]);
				start = i + 1;
			}
		}
		quoteAsString(chars, start, limit, builder);
	}

	/**
	 * Builder for {@link #writeMaxStringLength(JsonParser, JsonGenerator, StringBuilder, int, char[])}. The filters
	 * allocate it when the first value is truncated, as most documents have none, and reuse it for the rest of the
	 * document.
	 *
	 * @param maxStringLength max string length
	 * @param truncateStringValue truncate message
	 * @return builder sized for one truncated value, which grows if the value has escapes
	 */

	static StringBuilder newTruncationBuilder(int maxStringLength, char[] truncateStringValue) {
		// the kept characters, the message, the number of removed characters and the quotes
		return new StringBuilder(Math.min(maxStringLength, 16 * 1024) + truncateStringValue.length + 11 + 2);
	}

	/**
	 * Number of characters to keep when truncating a string value longer than max string length. Used both
	 * for writing and for the size of what is written, so that the two agree.
	 *
	 * @param textCharacters characters of the string value
	 * @param textOffset offset of the string value
	 * @param textLength length of the string value, more than max string length
	 * @param maxStringLength max string length
	 * @param truncateStringValue truncate message
	 * @return characters to keep, or -1 if the value is kept as it is, as the truncate message and digits would not make it shorter
	 */

	public static int getTruncatedLength(char[] textCharacters, int textOffset, int textLength, int maxStringLength, char[] truncateStringValue) {
		return getTruncatedLength(textCharacters, textOffset, textLength, maxStringLength, truncateStringValue.length);
	}

	/**
	 * Number of characters to keep when truncating a string value longer than max string length, for a truncate
	 * message of the given size. For UTF-8 output the size is in bytes: a removed character is at least one byte,
	 * so the truncated value is never longer than the value it replaces, which the max size filters rely on.
	 *
	 * @param textCharacters characters of the string value
	 * @param textOffset offset of the string value
	 * @param textLength length of the string value, more than max string length
	 * @param maxStringLength max string length
	 * @param truncateSize size of the truncate message, in bytes (UTF-8) or characters
	 * @return characters to keep, or -1 if the value is kept as it is, as the truncate message and digits would not make it shorter
	 */

	static int getTruncatedLength(char[] textCharacters, int textOffset, int textLength, int maxStringLength, int truncateSize) {
		// A high surrogate precedes a low surrogate. Do not split such a pair.
		// An unpaired low surrogate (which an escape in the input can give) can also be the first character.

		int keepLength;
		int cut = textOffset + maxStringLength;
		if(maxStringLength > 0 && Character.isLowSurrogate(textCharacters[cut]) && Character.isHighSurrogate(textCharacters[cut - 1])) {
			keepLength = maxStringLength - 1;
		} else {
			keepLength = maxStringLength;
		}

		int removeLength = textLength - keepLength;

		// if truncate message + digits is smaller than the actual payload, trim it.
		if(removeLength - truncateSize - lengthToDigits(removeLength) > 0) {
			return keepLength;
		}
		return -1;
	}
	
	protected final JsonFactory jsonFactory;

	public JacksonMaxStringLengthJsonFilter(int maxStringLength) {
		this(maxStringLength, new JsonFactory());
	}

	public JacksonMaxStringLengthJsonFilter(int maxStringLength, JsonFactory jsonFactory) {
		this(maxStringLength, FILTER_PRUNE_MESSAGE, FILTER_ANONYMIZE, FILTER_TRUNCATE_MESSAGE, jsonFactory);
	}

	public JacksonMaxStringLengthJsonFilter(int maxStringLength, String pruneMessage, String anonymizeMessage, String truncateMessage) {
		this(maxStringLength, pruneMessage, anonymizeMessage, truncateMessage, new JsonFactory());
	}

	public JacksonMaxStringLengthJsonFilter(int maxStringLength, String pruneMessage, String anonymizeMessage, String truncateMessage, JsonFactory jsonFactory) {
		this(maxStringLength, -1, pruneMessage, anonymizeMessage, truncateMessage, jsonFactory);
	}
	
	public JacksonMaxStringLengthJsonFilter(int maxStringLength, int maxSize, String pruneJson, String anonymizeJson, String truncateJsonString, JsonFactory jsonFactory) {
		super(maxStringLength, maxSize, pruneJson, anonymizeJson, truncateJsonString);
		this.jsonFactory = jsonFactory;
	}

	protected char[] getPruneJsonValue() {
		return pruneJsonValue;
	}
	
	protected char[] getAnonymizeJsonValue() {
		return anonymizeJsonValue;
	}
	
	protected char[] getTruncateStringValue() {
		return truncateStringValue;
	}

	public boolean process(char[] chars, int offset, int length, StringBuilder output, JsonFilterMetrics metrics) {
		if(chars.length < offset + length) {
			return false;
		}
		output.ensureCapacity(output.length() + length);

		int outputSize = output.length();
		try (
			JsonGenerator generator = jsonFactory.createGenerator(new StringBuilderWriter(output));
			JsonParser parser = jsonFactory.createParser(chars, offset, length)
			) {
			if(process(parser, generator, metrics)) {
				if(metrics != null) {
					// writes buffered output and closes open structures, so the output size is final
					generator.close();
					metrics.onInput(length);
					metrics.onOutput(output.length() - outputSize);
				}
				return true;
			}
		} catch(final Exception e) {
			// fall through
		}
		// leave the output as it was
		output.setLength(outputSize);
		return false;
	}
	
	@Override
	public boolean process(byte[] bytes, int offset, int length, StringBuilder output, JsonFilterMetrics metrics) {
		if(bytes.length < offset + length) {
			return false;
		}
		output.ensureCapacity(output.length() + length);

		int outputSize = output.length();
		try (
			JsonGenerator generator = jsonFactory.createGenerator(new StringBuilderWriter(output));
			JsonParser parser = jsonFactory.createParser(bytes, offset, length)
			) {
			if(process(parser, generator, metrics)) {
				if(metrics != null) {
					// writes buffered output and closes open structures, so the output size is final
					generator.close();
					metrics.onInput(length);
					metrics.onOutput(output.length() - outputSize);
				}
				return true;
			}
		} catch(final Exception e) {
			// fall through
		}
		// leave the output as it was
		output.setLength(outputSize);
		return false;
	}

	public boolean process(byte[] bytes, int offset, int length, ResizableByteArrayOutputStream output, JsonFilterMetrics metrics) {
		if(bytes.length < offset + length) {
			return false;
		}
		int outputSize = output.size();
		try (
			JsonGenerator generator = jsonFactory.createGenerator(output);
			JsonParser parser = jsonFactory.createParser(bytes, offset, length)
			) {
			if(process(parser, generator, metrics)) {
				if(metrics != null) {
					// writes buffered output and closes open structures, so the output size is final
					generator.close();
					metrics.onInput(length);
					metrics.onOutput(output.size() - outputSize);
				}
				return true;
			}
		} catch(final Exception e) {
			// fall through
		}
		// leave the output as it was
		output.setSize(outputSize);
		return false;
	}
	
	public boolean process(final JsonParser parser, JsonGenerator generator, JsonFilterMetrics metrics) throws IOException {
		StringBuilder builder = null; // allocated when the first value is truncated

		while(true) {
			JsonToken nextToken = parser.nextToken();
			if(nextToken == null) {
				break;
			}
			
			if(nextToken == JsonToken.VALUE_STRING && parser.getTextLength() > maxStringLength) {
				if(builder == null) {
					builder = newTruncationBuilder(maxStringLength, truncateStringValue);
				}
				writeMaxStringLength(parser, generator, builder, maxStringLength, truncateStringValue, metrics);
				
				continue;
			}
			JacksonEvents.copyCurrentEvent(parser, generator);
		}
		generator.flush(); // don't close

		return JacksonEvents.isSingleRootValue(parser);
	}


}