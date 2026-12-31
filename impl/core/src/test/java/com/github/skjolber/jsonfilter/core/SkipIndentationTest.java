package com.github.skjolber.jsonfilter.core;

import static com.github.skjolber.jsonfilter.test.truth.JsonFilterSubject.assertThat;

import org.junit.jupiter.api.Test;

import com.github.skjolber.jsonfilter.JsonFilter;

/**
 * Whitespace of all kinds and lengths within objects and arrays which are skipped or removed.<br><br>
 *
 * The same document is written out with each kind of indentation: /a and /b are skipped or pruned, and /c is anonymized.
 */

public class SkipIndentationTest {

	private record Document(String document, String pruned) {
	}

	/** Runs of one to five spaces. */
	private static final Document ONE_SPACE = new Document("""
			{
			 "a": {
			  "x": [
			   1,
			   "abcdefghijklmnopqrstuvwxyz",
			   true,
			   {
			    "deep": [
			     "æ\\n"
			    ]
			   }
			  ],
			  "y": {
			  },
			  "z": [
			  ]
			 },
			 "b": [
			  {
			   "x": "abcdefghijklmnopqrstuvwxyz"
			  }
			 ],
			 "c": "secret"
			}""", """
			{
			 "a": "x",
			 "b": "x",
			 "c": "secret"
			}""");

	/** Runs of four to twenty spaces. */
	private static final Document FOUR_SPACES = new Document("""
			{
			    "a": {
			        "x": [
			            1,
			            "abcdefghijklmnopqrstuvwxyz",
			            true,
			            {
			                "deep": [
			                    "æ\\n"
			                ]
			            }
			        ],
			        "y": {
			        },
			        "z": [
			        ]
			    },
			    "b": [
			        {
			            "x": "abcdefghijklmnopqrstuvwxyz"
			        }
			    ],
			    "c": "secret"
			}""", """
			{
			    "a": "x",
			    "b": "x",
			    "c": "secret"
			}""");

	/** Tabs, and carriage return before each line feed. */
	private static final Document TABS_AND_CARRIAGE_RETURNS = new Document("""
			{\r
			\t"a": {\r
			\t\t"x": [\r
			\t\t\t1,\r
			\t\t\t"abcdefghijklmnopqrstuvwxyz",\r
			\t\t\ttrue,\r
			\t\t\t{\r
			\t\t\t\t"deep": [\r
			\t\t\t\t\t"æ\\n"\r
			\t\t\t\t]\r
			\t\t\t}\r
			\t\t],\r
			\t\t"y": {\r
			\t\t},\r
			\t\t"z": [\r
			\t\t]\r
			\t},\r
			\t"b": [\r
			\t\t{\r
			\t\t\t"x": "abcdefghijklmnopqrstuvwxyz"\r
			\t\t}\r
			\t],\r
			\t"c": "secret"\r
			}""", """
			{\r
			\t"a": "x",\r
			\t"b": "x",\r
			\t"c": "secret"\r
			}""");

	/** A space before each line feed, and blank lines. */
	private static final Document BLANK_LINES = new Document("""
			{\s

			  "a": {\s

			    "x": [\s

			      1,\s

			      "abcdefghijklmnopqrstuvwxyz",\s

			      true,\s

			      {\s

			        "deep": [\s

			          "æ\\n"\s

			        ]\s

			      }\s

			    ],\s

			    "y": {\s

			    },\s

			    "z": [\s

			    ]\s

			  },\s

			  "b": [\s

			    {\s

			      "x": "abcdefghijklmnopqrstuvwxyz"\s

			    }\s

			  ],\s

			  "c": "secret"\s

			}""", """
			{\s

			  "a": "x",\s

			  "b": "x",\s

			  "c": "secret"\s

			}""");

	/** No whitespace. */
	private static final Document COMPACT = new Document("""
			{"a":{"x":[1,"abcdefghijklmnopqrstuvwxyz",true,{"deep":["æ\\n"]}],"y":{},"z":[]},"b":[{"x":"abcdefghijklmnopqrstuvwxyz"}],"c":"secret"}""", """
			{"a":"x","b":"x","c":"secret"}""");

	private static final Document[] DOCUMENTS = {COMPACT, ONE_SPACE, FOUR_SPACES, TABS_AND_CARRIAGE_RETURNS, BLANK_LINES};

	@Test
	public void skippedObjects() {
		JsonFilter onePath = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths("/c").build();
		JsonFilter twoPaths = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths("/c", "/d").build();

		for(Document document : DOCUMENTS) {
			// the same document, with /c anonymized
			String expected = document.document().replace("\"secret\"", "\"*\"");

			assertThat(onePath).filters(document.document(), expected);
			assertThat(twoPaths).filters(document.document(), expected);
		}
	}

	@Test
	public void skippedObjectsWithLongStrings() {
		JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder().withAnonymizePaths("/c").withMaxStringLength(5).build();

		for(Document document : DOCUMENTS) {
			// the same document, with /c anonymized and the long strings truncated
			String expected = document.document().replace("\"secret\"", "\"*\"").replace("abcdefghijklmnopqrstuvwxyz", "abcde... + 21");

			assertThat(filter).filters(document.document(), expected);
		}
	}

	@Test
	public void prunedObjectsAndArrays() {
		JsonFilter paths = DefaultJsonLogFilterBuilder.newBuilder().withPrunePaths("/a", "/b").withPruneMessage("x").build();
		JsonFilter keys = DefaultJsonLogFilterBuilder.newBuilder().withPruneKeys("a", "b").withPruneMessage("x").build();

		for(Document document : DOCUMENTS) {
			assertThat(paths).filters(document.document(), document.pruned());
			assertThat(keys).filters(document.document(), document.pruned());
		}
	}
}
