package com.github.skjolber.jsonfilter.core.pp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;

import com.github.skjolber.jsonfilter.ResizableByteArrayOutputStream;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class IndentTest {
	
	@Test
	public void testConstructors() {
		Assertions.assertThrows(
			IllegalArgumentException.class,
			() -> {
				new Indent(' ', -1, 0, LinebreakType.CarriageReturn);
			}
		);
		Assertions.assertThrows(
				IllegalArgumentException.class,
				() -> {
					new Indent(' ', 0, -1, LinebreakType.CarriageReturn);
				}
			);
		Assertions.assertThrows(
				IllegalArgumentException.class,
				() -> {
					new Indent(' ', 0, 0, null);
				}
			);
	}

	@Test
	public void testSpaces() {
		Indent build = Indent.newBuilder().withSpace(2).withUnixLinebreak().build();
		assertEquals(build.asIndent(), "  ");
	}
	
	@Test
	public void testTab() {
		Indent build = Indent.newBuilder().withTab().withUnixLinebreak().build();
		assertEquals(build.asIndent(), "\t");
	}

	@Test
	public void testWindows() {
		Indent build = Indent.newBuilder().withTab().withWindowsLinebreak().build();
		assertEquals(build.asLinebreak(), "\r\n");
	}

	@Test
	public void testPreparedLevels() {
		Indent build = Indent.newBuilder().withSpace(2).withUnixLinebreak().withPreparedLevels(64).build();
		assertEquals(build.asIndent(), "  ");
	}

	@Test
	public void testBuilderRejectsZeroPreparedLevels() {
		Assertions.assertThrows(IllegalArgumentException.class, () -> Indent.newBuilder().withPreparedLevels(0));
		Assertions.assertThrows(IllegalArgumentException.class, () -> Indent.newBuilder().withPreparedLevels(-1));
	}

	@Test
	public void indentsUpToMaxLevels() {
		for(int preparedLevels : new int[] {1, 5, 32, 63, 64}) {
			Indent indent = Indent.newBuilder().withPreparedLevels(preparedLevels).build();
			for(int level : new int[] {0, 1, 31, 32, 33, 63, 64}) {
				assertIndent(indent, level, level);
			}
			for(int level : new int[] {65, 66, 100, 1000, Integer.MAX_VALUE}) {
				assertIndent(indent, level, Indent.MAX_LEVELS);
			}
		}
	}

	@Test
	public void indentsAllPreparedLevels() {
		Indent indent = Indent.newBuilder().withPreparedLevels(100).build();
		for(int level : new int[] {64, 65, 99, 100}) {
			assertIndent(indent, level, level);
		}
		assertIndent(indent, 101, 100);
		assertIndent(indent, 1000, 100);
	}

	private static void assertIndent(Indent indent, int level, int expectedLevels) {
		String expected = "\n" + "  ".repeat(expectedLevels);

		StringBuilder builder = new StringBuilder();
		indent.append(builder, level);
		assertEquals(expected, builder.toString());

		ResizableByteArrayOutputStream stream = new ResizableByteArrayOutputStream(16);
		indent.append(stream, level);
		assertEquals(expected, new String(stream.toByteArray(), StandardCharsets.UTF_8));
	}
}
