package com.github.skjolber.jsonfilter.core;

import static com.github.skjolber.jsonfilter.test.truth.JsonFilterSubject.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.github.skjolber.jsonfilter.JsonFilter;
import com.github.skjolber.jsonfilter.core.pp.Indent;
import com.github.skjolber.jsonfilter.core.pp.PrettyPrintingJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.MaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.core.ws.PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter;
import com.github.skjolber.jsonfilter.test.Generator;

/**
 * The bracket stacks of the max size filters start at 32 levels, and double, up to 512 levels. They do not grow further,
 * so documents with 511 levels are accepted, and those with more are refused.
 * Pretty-printing only keeps the level.<br><br>
 *
 * The documents are from {@link Generator}, with the levels as the first parameter. Their form is noted in each test.
 */
public class BracketStackGrowthTest {

	/** Paths which match nothing in the documents. */
	private static final String[] PATH = {"/x/y"};
	private static final String[] ANY_PATH = {"//y"};

	/** A value to cut the documents in. */
	private static final String TEXT = "x".repeat(20_000);
	private static final int HALF_TEXT = TEXT.length() / 2;

	@ParameterizedTest
	@ValueSource(ints = {31, 32, 33, 63, 64, 65, 127, 128, 129, 255, 256, 257, 511})
	public void closesObjectsAndArraysAroundEachGrowth(int levels) throws IOException {
		// [{"f1":[{"f3":[ ... ]}]}], so a wrong level gives the wrong closing bracket
		String json = toString(Generator.generateDeepMixedStructure(levels, false));

		// a few levels, about half of them, and all of them
		for(int maxSize : new int[] {json.length() / 8, json.length() / 4, json.length() - 4}) {
			for(JsonFilter filter : getMaxSizeFilters(maxSize)) {
				assertThat(filter).cuts(json, maxSize);
			}
		}
	}

	@Test
	public void acceptsMaxLevels() throws IOException {
		// {"f0":{"f1":{ ... {"deep":"xxxx"} ... }}} with 511 objects
		String json = toString(Generator.generateDeepObjectStructure(511, TEXT, false));

		// the cut is in the text, so all the levels are read in both directions
		int maxSize = json.length() - HALF_TEXT;
		for(JsonFilter filter : getMaxSizeFilters(maxSize)) {
			assertThat(filter).cuts(json, maxSize);
		}
		assertThat(new MaxSizeFromEndJsonFilter(maxSize)).cuts(json, maxSize);
	}

	@ParameterizedTest
	@ValueSource(ints = {512, 513, 1000, 5000})
	public void refusesMoreThanMaxLevels(int levels) throws IOException {
		// {"f0":{"f1":{ ... {"deep":"xxxx"} ... }}}
		String json = toString(Generator.generateDeepObjectStructure(levels, TEXT, false));

		// the cut is in the text, so all the levels are read in both directions
		int maxSize = json.length() - HALF_TEXT;
		for(JsonFilter filter : getMaxSizeFilters(maxSize)) {
			assertThat(filter).refuses(json);
		}
		assertThat(new MaxSizeFromEndJsonFilter(maxSize)).refuses(json);
	}

	/** Levels which are completed before the cut are counted by the scan from the start, which reads them. */
	@Test
	public void levelsBeforeTheCut() throws IOException {
		// {"deep":[[[ ... 1 ... ]]],"text":"xxxx"} with 510 and 511 arrays, so 511 and 512 levels
		String maxLevels = toString(Generator.generateObjectWithDeepArrayValue(510, "deep", "text", TEXT, false));
		String tooManyLevels = toString(Generator.generateObjectWithDeepArrayValue(511, "deep", "text", TEXT, false));

		// the cut is in the text
		int maxSize = maxLevels.length() - HALF_TEXT;
		for(JsonFilter filter : getMaxSizeFiltersFromStart(maxSize)) {
			assertThat(filter).cuts(maxLevels, maxSize);
			assertThat(filter).refuses(tooManyLevels);
		}

		// the scan from the end only reads the text
		assertThat(new MaxSizeFromEndJsonFilter(maxSize)).cuts(maxLevels, maxSize);
		assertThat(new MaxSizeFromEndJsonFilter(maxSize)).cuts(tooManyLevels, maxSize);
	}

	/** Levels after the cut are counted by the scan from the end, which reads them. */
	@Test
	public void levelsAfterTheCut() throws IOException {
		// {"text":"xxxx","deep":{"f0":{"f1":{ ... {"leaf":"value"} ... }}}} with 510 and 511 objects below the first, so 511 and 512 levels
		String maxLevels = toString(Generator.generateObjectWithShallowKeyAndDeepValue(510, "text", TEXT, "deep", false));
		String tooManyLevels = toString(Generator.generateObjectWithShallowKeyAndDeepValue(511, "text", TEXT, "deep", false));

		// the cut is in the text
		int maxSize = HALF_TEXT;
		assertThat(new MaxSizeFromEndJsonFilter(maxSize)).cuts(maxLevels, maxSize);
		assertThat(new MaxSizeFromEndJsonFilter(maxSize)).refuses(tooManyLevels);

		// the scan from the start only reads the text
		for(JsonFilter filter : getMaxSizeFiltersFromStart(maxSize)) {
			assertThat(filter).cuts(maxLevels, maxSize);
			assertThat(filter).cuts(tooManyLevels, maxSize);
		}
	}

	@Test
	public void removesWhitespaceForDocumentWithinMaxSize() throws IOException {
		// ["a0",["a1",[ ... ]]] with 512 arrays
		String compact = toString(Generator.generateDeepArrayStructure(512, false));
		String prettyPrinted = toString(Generator.generateDeepArrayStructure(512, true));
		String compactWithLinebreak = compact + "\n";

		int maxSize = compact.length();
		for(JsonFilter filter : new JsonFilter[] {
				new MaxSizeRemoveWhitespaceJsonFilter(maxSize),
				new MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(-1, maxSize),
				new MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(32, maxSize)}) {
			assertThat(filter).filters(compact, compact);

			// these skip the size limit if the document fits without the trailing whitespace
			assertThat(filter).filters(compactWithLinebreak, compact);

			// with whitespace within the document, the levels are read, although the output would fit
			assertThat(filter).refuses(prettyPrinted);
		}

		// with paths, the size limit is not skipped for trailing whitespace
		JsonFilter filter = new PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(-1, maxSize, -1, PATH, null);
		assertThat(filter).filters(compact, compact);
		assertThat(filter).refuses(compactWithLinebreak);
		assertThat(filter).refuses(prettyPrinted);
	}

	@ParameterizedTest
	@ValueSource(ints = {31, 32, 33, 511, 512, 513, 1000})
	public void prettyPrintsAnyLevels(int levels) throws IOException {
		// [{"f1":[{"f3":[ ... ]}]}]
		String json = toString(Generator.generateDeepMixedStructure(levels, false));

		assertThat(new PrettyPrintingJsonFilter(Indent.newBuilder().build())).filtersToEquivalent(json, json);
	}

	private static JsonFilter[] getMaxSizeFilters(int maxSize) {
		return new JsonFilter[] {
			new CompositeMaxSizeJsonFilter(maxSize),
			new MaxSizeJsonFilter(maxSize),
			new MaxStringLengthMaxSizeJsonFilter(-1, maxSize),
			new AnyPathMaxSizeJsonFilter(maxSize, -1, ANY_PATH, null),
			new PathMaxSizeMaxStringLengthJsonFilter(-1, maxSize, -1, PATH, null),
			new MaxSizeRemoveWhitespaceJsonFilter(maxSize),
			new MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(-1, maxSize),
			new PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(-1, maxSize, -1, PATH, null)
		};
	}

	/** Without the composite filter, which chooses the direction of the scan. */
	private static JsonFilter[] getMaxSizeFiltersFromStart(int maxSize) {
		return new JsonFilter[] {
			new MaxSizeJsonFilter(maxSize),
			new MaxStringLengthMaxSizeJsonFilter(-1, maxSize),
			new AnyPathMaxSizeJsonFilter(maxSize, -1, ANY_PATH, null),
			new PathMaxSizeMaxStringLengthJsonFilter(-1, maxSize, -1, PATH, null),
			new MaxSizeRemoveWhitespaceJsonFilter(maxSize),
			new MaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(-1, maxSize),
			new PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter(-1, maxSize, -1, PATH, null)
		};
	}

	private static String toString(byte[] json) {
		return new String(json, StandardCharsets.UTF_8);
	}
}
