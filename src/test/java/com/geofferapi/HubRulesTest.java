package com.geofferapi;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/**
 * Fails the build when plugin code (src/main) uses an API the Plugin Hub rejects, so a slip is caught before review.
 * See https://github.com/runelite/runelite/wiki/Rejected-or-Rolled-Back-Features
 */
public class HubRulesTest
{
	private static final String[][] FORBIDDEN = {
		{"java\\.lang\\.reflect|\\.getDeclaredField|\\.getDeclaredMethod|setAccessible\\(", "reflection"},
		{"java\\.net\\.http|HttpURLConnection|java\\.net\\.URL\\b", "network client other than the injected OkHttp"},
		{"new OkHttpClient", "own OkHttp instance (inject the client's)"},
		{"new Gson\\b|new GsonBuilder", "own Gson instance (inject the client's)"},
		{"Thread\\.sleep|\\.interrupt\\(\\)", "Thread.sleep / interrupt"},
		{"System\\.getenv|Runtime\\.getRuntime|java\\.lang\\.management|ProcessBuilder", "environment, Runtime or processes"},
		{"java\\.io\\.File\\b|FileOutputStream|FileWriter|Files\\.write|Files\\.newBufferedWriter", "file writes"},
		{"Desktop\\.getDesktop|java\\.awt\\.Robot|KeyboardFocusManager", "desktop, Robot or focus APIs"},
		{"\\.menuAction\\(", "invoking menu actions (automation)"},
		{"setVarcStrValue|MESLAYERINPUT", "inserting text into the chatbox input"},
		{"KeyManager|KeyListener", "key handling (this plugin only listens to game events)"},
		{"^package net\\.runelite", "net.runelite package"},
	};

	@Test
	public void pluginCodeUsesNoForbiddenApis() throws IOException
	{
		List<String> problems = new ArrayList<>();
		List<Path> sources;
		try (Stream<Path> s = Files.walk(Paths.get("src/main/java")))
		{
			sources = s.filter(p -> p.toString().endsWith(".java")).collect(java.util.stream.Collectors.toList());
		}
		assertTrue("no plugin sources found", !sources.isEmpty());
		for (Path file : sources)
		{
			List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
			for (int i = 0; i < lines.size(); i++)
			{
				String line = lines.get(i).replaceAll("//.*$", "");
				for (String[] rule : FORBIDDEN)
				{
					if (Pattern.compile(rule[0]).matcher(line).find())
					{
						problems.add(file.getFileName() + ":" + (i + 1) + " uses " + rule[1]);
					}
				}
			}
		}
		assertTrue(String.join("\n", problems), problems.isEmpty());
	}
}
