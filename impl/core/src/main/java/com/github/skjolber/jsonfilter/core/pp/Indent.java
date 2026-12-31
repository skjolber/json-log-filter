package com.github.skjolber.jsonfilter.core.pp;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;

/**
 * Append whitespace to character outputs in levels.<br><br>
 * 
 * Keeps a set of prepared indent strings for improved performance.<br><br>
 *
 * The indent starts over from zero for each max levels, by default {@link #DEFAULT_MAX_LEVELS}, as the size of the output
 * is otherwise quadratic for documents with many levels.
 *
 */

public class Indent {

	/** The default max levels. The indent is the level modulo the max levels, so level 64 is not indented, and level 65 is indented once. */
	public static final int DEFAULT_MAX_LEVELS = 64;
	
	public static Builder newBuilder() {
		return new Builder();
	}

	public static class Builder {

		private char character = ' ';
		private int count = 2;
		private int preparedLevels = 32;
		private int maxLevels = DEFAULT_MAX_LEVELS;
		private LinebreakType linebreakType = LinebreakType.LineFeed;
		
		public Builder withCharacter(char character) {
			this.character = character;
			
			return this;
		}

		public Builder withSpace(int count) {
			return withCharacter(' ').withCount(count);
		}

		public Builder withTab() {
			return withCharacter('\t').withCount(1);
		}
		
		public Builder withCount(int count) {
			this.count = count;
			
			return this;
		}
		
		/**
		 * Set the number of levels to prepare. No more than the {@linkplain #withMaxLevels(int) max levels} - 1 are used.
		 *
		 * @param preparedLevels number of levels
		 * @return this
		 */

		public Builder withPreparedLevels(int preparedLevels) {
			if(preparedLevels < 1) {
				throw new IllegalArgumentException("Expected at least one prepared level, got " + preparedLevels);
			}
			this.preparedLevels = preparedLevels;
			
			return this;
		}
		
		/**
		 * Set the max levels, by default {@link Indent#DEFAULT_MAX_LEVELS}. The indent is the level modulo this number,
		 * so it starts over from zero for each max levels. The size of the output is quadratic in the number of
		 * levels up to this number.
		 *
		 * @param maxLevels max levels, at least one. {@link Integer#MAX_VALUE} for no limit.
		 * @return this
		 */

		public Builder withMaxLevels(int maxLevels) {
			if(maxLevels < 1) {
				throw new IllegalArgumentException("Expected at least one max level, got " + maxLevels);
			}
			this.maxLevels = maxLevels;
			
			return this;
		}
		
		public Builder withWindowsLinebreak() {
			return withLinebreak(LinebreakType.CarriageReturnLineFeed);
		}

		public Builder withUnixLinebreak() {
			return withLinebreak(LinebreakType.LineFeed);
		}

		public Builder withLinebreak(LinebreakType linebreak) {
			this.linebreakType = linebreak;
			return this;
		}
		
		public Indent build() {
			return new Indent(character, count, preparedLevels, maxLevels, linebreakType);
		}
			
	}
	
	protected final char[][] charIndentations;
	protected final byte[][] byteIndentations;
	protected final char character;
	protected final int count;
	protected final int preparedLevels;
	protected final int maxLevels;
	
	protected final LinebreakType linebreakType;
	
	/**
	 * Construct a new instance, with {@link #DEFAULT_MAX_LEVELS} max levels.
	 * 
	 * @param character whitespace character to use, i.e. usually space or tab
	 * @param count number of characters to each indented level
	 * @param preparedLevels number of prepared (cached) levels
	 * @param linebreak type of linebreak
	 */

	public Indent(char character, int count, int preparedLevels, LinebreakType linebreak) {
		this(character, count, preparedLevels, DEFAULT_MAX_LEVELS, linebreak);
	}

	/**
	 * Construct a new instance
	 * 
	 * @param character whitespace character to use, i.e. usually space or tab
	 * @param count number of characters to each indented level
	 * @param preparedLevels number of prepared (cached) levels
	 * @param maxLevels the indent is the level modulo this number
	 * @param linebreak type of linebreak
	 */

	public Indent(char character, int count, int preparedLevels, int maxLevels, LinebreakType linebreak) {
		if(count < 0) {
			throw new IllegalArgumentException("Expected non-negative indent count");
		}
		if(preparedLevels < 0) {
			throw new IllegalArgumentException("Expected non-negative prepared level");
		}
		if(maxLevels < 1) {
			throw new IllegalArgumentException("Expected at least one max level, got " + maxLevels);
		}
		if(linebreak == null) {
			throw new IllegalArgumentException("Expected non-null linebreak parameter");
		}
		this.character = character;
		this.count = count;
		this.preparedLevels = preparedLevels;
		this.maxLevels = maxLevels;
		this.linebreakType = linebreak;
		
		this.charIndentations = prepareChars(character, count, linebreak, preparedLevels);
		this.byteIndentations = prepareBytes(character, count, linebreak, preparedLevels);
	}

	protected static byte[][] prepareBytes(char character, int count, LinebreakType linebreak, int levels) {
		byte[][] indentations = new byte[levels + 1][]; // count zero as a level

		indentations[0] = linebreak.getCharacters().getBytes(StandardCharsets.UTF_8);
		
		StringBuilder increment = new StringBuilder(count);
		for(int k = 0; k < count; k++) {
			increment.append(character);
		}
		byte[] incrementBytes = increment.toString().getBytes(StandardCharsets.UTF_8);
		
		ByteArrayOutputStream builder = new ByteArrayOutputStream(levels * count + linebreak.length());
		builder.write(indentations[0], 0, indentations[0].length);
		
		for(int i = 1; i < indentations.length; i++) {
			builder.write(incrementBytes, 0, incrementBytes.length);
			
			indentations[i] = builder.toByteArray();
		}
		return indentations;
	}

	protected static char[][] prepareChars(char character, int count, LinebreakType linebreak, int levels) {
		char[][] indentations = new char[levels + 1][]; // count zero as a level

		indentations[0] = linebreak.getCharacters().toCharArray();
		StringBuilder increment = new StringBuilder(count);
		for(int k = 0; k < count; k++) {
			increment.append(character);
		}
		
		StringBuilder builder = new StringBuilder(levels * count + linebreak.length());
		builder.append(indentations[0]);
		for(int i = 1; i < indentations.length; i++) {
			builder.append(increment);
			
			builder.getChars(0, builder.length(), indentations[i] = new char[builder.length()], 0);
		}
		return indentations;
	}
	
	public void append(ResizableByteArrayOutputStream stream, int level) {
		if(level >= maxLevels) {
			level %= maxLevels;
		}
		if(level < charIndentations.length) {
			stream.write(byteIndentations[level], 0, byteIndentations[level].length);
		} else {
			// do not ensure capacity here, leave that up to the caller
			// append a longer intent than we have prepared
			byte[] bs = byteIndentations[level % preparedLevels];
			
			stream.write(bs, 0, bs.length);

			for(int i = 0; i < level / preparedLevels; i++) {
				stream.write(byteIndentations[preparedLevels], linebreakType.length(), byteIndentations[preparedLevels].length - linebreakType.length());
			}
		}
	}

	public void append(StringBuilder buffer, int level) {
		if(level >= maxLevels) {
			level %= maxLevels;
		}
		if(level < charIndentations.length) {
			buffer.append(charIndentations[level]);
		} else {
			// do not ensure capacity here, leave that up to the caller
			// append a longer intent than we have prepared
			buffer.append(charIndentations[level % preparedLevels]);

			for(int i = 0; i < level / preparedLevels; i++) {
				buffer.append(charIndentations[preparedLevels], linebreakType.length(), charIndentations[preparedLevels].length - linebreakType.length());
			}
		}
	}

	public String asIndent() {
		StringBuilder increment = new StringBuilder(count);
		for(int k = 0; k < count; k++) {
			increment.append(character);
		}
		return increment.toString();
	}
	
	public String asLinebreak() {
		return linebreakType.characters;
	}
}