package com.github.skjolber.jsonfilter.base.path;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Names to match at a single level, with lookup tables. The tables only depend on the names, so this can be 
 * shared by all path items which match the same names in the same order. Not modified after construction.
 */

public class PathNames {

	protected final String[] fieldNames;
	protected final byte[][] fieldNameBytes;
	protected final char[][] fieldNameChars;

	/** {@code byteDispatch[b]} lists the indices {@code i} where {@code fieldNameBytes[i][0] & 0xFF == b}. */
	protected final int[][] byteDispatch;
	/** {@code charDispatch[c]} lists the indices {@code i} where {@code fieldNameChars[i][0] & 0xFF == c}. */
	protected final int[][] charDispatch;

	public PathNames(List<String> fieldNames) {
		this(fieldNames.toArray(new String[fieldNames.size()]));
	}

	public PathNames(String[] names) {
		this.fieldNames = names.clone();
		this.fieldNameBytes = new byte[fieldNames.length][];
		this.fieldNameChars = new char[fieldNames.length][];
		for(int i = 0; i < fieldNames.length; i++) {
			fieldNameBytes[i] = fieldNames[i].getBytes(StandardCharsets.UTF_8);
			fieldNameChars[i] = fieldNames[i].toCharArray();
		}
		this.byteDispatch = PathItem.buildByteDispatch(fieldNameBytes);
		this.charDispatch = PathItem.buildCharDispatch(fieldNameChars);
	}

	public int size() {
		return fieldNames.length;
	}

}
