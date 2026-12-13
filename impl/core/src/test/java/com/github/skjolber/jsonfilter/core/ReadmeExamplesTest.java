package com.github.skjolber.jsonfilter.core;

import static com.google.common.truth.Truth.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;

/**
 * The input and output documents of the examples in the README: each section shows an input document and then the
 * output of a filter, and the filter of the section must turn the one into the other.
 */
public class ReadmeExamplesTest {

	private static final Pattern JSON_BLOCK = Pattern.compile("```json\n(.*?)\n```", Pattern.DOTALL);

	private static String readme;

	@BeforeAll
	public static void read() throws IOException {
		// the headings and the documents are found by line feeds, also in a checkout with CRLF line endings
		readme = Files.readString(Path.of("../../README.md"), StandardCharsets.UTF_8).replace("\r\n", "\n");
	}

	/** The first two JSON documents after a heading: the input and the output. */
	private static List<String> example(String heading) {
		int index = readme.indexOf("\n" + heading + "\n");
		assertThat(index).isAtLeast(0);
		Matcher matcher = JSON_BLOCK.matcher(readme);
		List<String> documents = new ArrayList<>();
		for(int from = index; documents.size() < 2 && matcher.find(from); from = matcher.end()) {
			documents.add(matcher.group(1));
		}
		assertThat(documents).hasSize(2);
		return documents;
	}

	private static void assertExample(String heading, JsonFilter filter) {
		List<String> example = example(heading);
		assertThat(filter.process(example.get(0))).isEqualTo(example.get(1));
	}

	@Test
	public void testQuickstart() {
		assertExample("## Quickstart", DefaultJsonLogFilterBuilder.anonymizeKeys("ssn", "token"));
	}

	@Test
	public void testAnonymize() {
		assertExample("## Anonymize (mask values)", DefaultJsonLogFilterBuilder.newBuilder().withAnonymizeKeys("name", "credentials").build());
	}

	@Test
	public void testPrune() {
		assertExample("## Prune (remove subtrees)", DefaultJsonLogFilterBuilder.newBuilder().withPruneKeys("appMeta").build());
	}

	@Test
	public void testTruncate() {
		assertExample("## Truncate long strings", DefaultJsonLogFilterBuilder.newBuilder().withMaxStringLength(32).build());
	}
}
