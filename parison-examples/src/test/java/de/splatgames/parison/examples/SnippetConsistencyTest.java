/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.parison.examples;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks that every inline JavaDoc snippet in the Parison sources is an exact copy of its compiled region in this
 * module, and that every region is used.
 *
 * <p>The examples in {@code src/main/java} are the compiled originals of the examples in the JavaDoc of the Parison
 * artifacts. Each example is a region between {@code // @start region="name"} and {@code // @end}. The JavaDoc of the
 * documented type shows the same code as an inline snippet with {@code id=name}, so IDEs render it; this test fails
 * when the two differ. An example therefore always compiles against the current API. The examples are sorted into
 * packages by what they show ({@code definition}, {@code work}, {@code release}, {@code reference}, {@code format},
 * {@code parts}, {@code extension}, {@code template}); the example modules they use have packages of their own.
 *
 * <p>Documentation comments inside a region are left out of the comparison: they keep the compiled original
 * documented, while the inline copy shows only the code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SnippetConsistencyTest {

    /**
     * The repository root, seen from this module's directory, where the tests run.
     */
    private static final Path ROOT = Path.of("..").toAbsolutePath().normalize();

    /**
     * The opening line of an inline snippet with an id.
     */
    private static final Pattern SNIPPET_START = Pattern.compile("^\\s*\\* \\{@snippet lang=java id=(\\w+) :\\s*$");

    /**
     * The opening line of a region.
     */
    private static final Pattern REGION_START = Pattern.compile("^\\s*// @start region=\"(\\w+)\"\\s*$");

    /**
     * The closing line of a region.
     */
    private static final Pattern REGION_END = Pattern.compile("^\\s*// @end\\s*$");

    @Test
    @DisplayName("every inline snippet equals its compiled region, and every region is used")
    void inlineSnippetsMatchTheirRegions() {
        final Map<String, List<String>> regions = new LinkedHashMap<>();
        final Map<String, List<String>> snippets = new LinkedHashMap<>();
        for (final Path file : javaSources(ROOT.resolve("parison-examples/src/main/java"))) {
            regions.putAll(regionsOf(file));
        }
        for (final Path module : modules()) {
            for (final Path file : javaSources(module.resolve("src/main/java"))) {
                snippets.putAll(snippetsOf(file));
            }
        }

        assertThat(snippets).as("inline snippets").isNotEmpty();
        assertThat(regions.keySet()).as("regions without an inline snippet").containsExactlyInAnyOrderElementsOf(
                snippets.keySet());
        for (final Map.Entry<String, List<String>> snippet : snippets.entrySet()) {
            assertThat(snippet.getValue()).as("inline snippet '%s'", snippet.getKey())
                    .containsExactlyElementsOf(regions.get(snippet.getKey()));
        }
    }

    /**
     * Returns the module directories of the repository, except this one.
     *
     * @return every directory below the root, or below an aggregator directly below it, whose name starts with
     *         {@code parison-} and that has Java sources
     */
    @NotNull
    private static List<Path> modules() {
        final List<Path> modules = new ArrayList<>();
        for (final Path child : children(ROOT)) {
            modules.add(child);
            modules.addAll(children(child));
        }
        return modules.stream()
                .filter(path -> !path.getFileName().toString().equals("parison-examples"))
                .filter(path -> Files.isDirectory(path.resolve("src/main/java")))
                .sorted()
                .toList();
    }

    /**
     * Returns the directories in a directory whose name starts with {@code parison-}.
     *
     * @param directory the directory
     * @return the matching directories, sorted
     */
    @NotNull
    private static List<Path> children(@NotNull final Path directory) {
        try (Stream<Path> children = Files.list(directory)) {
            return children.filter(Files::isDirectory)
                    .filter(path -> path.getFileName().toString().startsWith("parison-"))
                    .sorted()
                    .toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Returns every Java source file below a directory.
     *
     * @param directory the directory to search
     * @return the files in path order
     */
    @NotNull
    private static List<Path> javaSources(@NotNull final Path directory) {
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(path -> path.toString().endsWith(".java")).sorted().toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Extracts the regions of one file, without documentation comments and without common indentation.
     *
     * @param file the source file
     * @return the code lines of every region by name
     */
    @NotNull
    private static Map<String, List<String>> regionsOf(@NotNull final Path file) {
        final Map<String, List<String>> regions = new LinkedHashMap<>();
        String name = null;
        List<String> lines = new ArrayList<>();
        boolean inComment = false;
        for (final String line : read(file)) {
            final Matcher start = REGION_START.matcher(line);
            if (start.matches()) {
                name = start.group(1);
                lines = new ArrayList<>();
            } else if (name != null && REGION_END.matcher(line).matches()) {
                regions.put(name, stripIndent(lines));
                name = null;
            } else if (name != null) {
                final String trimmed = line.strip();
                if (trimmed.startsWith("/**")) {
                    inComment = !trimmed.endsWith("*/");
                } else if (inComment) {
                    inComment = !trimmed.endsWith("*/");
                } else {
                    lines.add(line);
                }
            }
        }
        return regions;
    }

    /**
     * Extracts the inline snippets with an id from the JavaDoc of one file.
     *
     * <p>A snippet ends at the line whose closing brace balances its opening brace, so braces inside the snippet's code
     * are counted rather than mistaken for its end.
     *
     * @param file the source file
     * @return the code lines of every snippet by id, without the comment prefix and common indentation
     */
    @NotNull
    private static Map<String, List<String>> snippetsOf(@NotNull final Path file) {
        final Map<String, List<String>> snippets = new LinkedHashMap<>();
        String id = null;
        List<String> lines = new ArrayList<>();
        int depth = 0;
        for (final String line : read(file)) {
            final Matcher start = SNIPPET_START.matcher(line);
            if (id == null && start.matches()) {
                id = start.group(1);
                lines = new ArrayList<>();
                depth = 0;
                continue;
            }
            if (id == null) {
                continue;
            }
            final String code = line.replaceFirst("^\\s*\\* ?", "");
            depth += count(code, '{') - count(code, '}');
            if (depth < 0) {
                snippets.put(id, stripIndent(lines));
                id = null;
            } else {
                lines.add(code);
            }
        }
        return snippets;
    }

    /**
     * Counts a character in a line.
     *
     * @param line      the line
     * @param character the character to count
     * @return the number of occurrences
     */
    private static int count(@NotNull final String line, final char character) {
        return (int) line.chars().filter(value -> value == character).count();
    }

    /**
     * Removes the indentation all non-blank lines share and trailing blanks.
     *
     * @param lines the lines
     * @return the lines without the common indentation
     */
    @NotNull
    private static List<String> stripIndent(@NotNull final List<String> lines) {
        final int indent = lines.stream().filter(line -> !line.isBlank())
                .mapToInt(line -> line.length() - line.stripLeading().length())
                .min()
                .orElse(0);
        return lines.stream().map(line -> line.isBlank() ? "" : line.substring(indent).stripTrailing()).toList();
    }

    /**
     * Reads a source file as UTF-8 lines.
     *
     * @param file the file
     * @return its lines
     */
    @NotNull
    private static List<String> read(@NotNull final Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
