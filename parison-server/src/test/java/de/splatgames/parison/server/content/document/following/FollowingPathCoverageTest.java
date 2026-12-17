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
package de.splatgames.parison.server.content.document.following;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Finds every method of the server that writes the content of a document and shows that each one announces it, so
 * what follows the document is never forgotten by a new way of writing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FollowingPathCoverageTest {

    /**
     * The server's sources, seen from a module that runs its tests.
     */
    @NotNull
    private static final Path SOURCES = Path.of("..").resolve("parison-server/src/main/java");

    /**
     * What writes content: the entity's methods and statements on the tables.
     */
    @NotNull
    private static final Pattern WRITES = Pattern.compile("\\.replaceContent\\(|\\.migrateContent\\("
            + "|new DocumentEntity\\(|insert into document \\(|update document set content\\b"
            + "|new DocumentStored\\(");

    /**
     * What announces a write, at once or through the method that does.
     */
    @NotNull
    private static final Pattern ANNOUNCES = Pattern.compile("new DocumentWritten\\(|this\\.stored\\("
            + "|this\\.parted\\.(?:create|write)\\(|this\\.applyParts\\(");

    /**
     * The start of a method: its name, not a call, at the indentation of a member.
     */
    @NotNull
    private static final Pattern METHOD = Pattern.compile("(?m)^ {4}(?! )(?!return|@)[^;=*/\\n]*?(\\w+)\\([^;]*?\\{$");

    /**
     * The methods that write content and announce nothing, with the reason.
     */
    @NotNull
    private static final Map<String, String> SILENT = Map.of(
            "DocumentService.measured", "stores the progress of the content as it is",
            "DocumentService.readOnce", "brings the same content into the current data version",
            "DocumentService.requireChangeable", "brings the same content into the current data version",
            "FolderTrash.restoreDocuments", "OwnerFollowing announces the documents of a deletion taken back",
            "FollowingPass.announce", "what followed is announced to people, and nothing follows it in turn",
            "FollowingStore.store", "what followed is stored, and nothing follows it in turn");

    /**
     * Creates the test.
     */
    FollowingPathCoverageTest() {
        // Nothing to initialize.
    }

    @Test
    @DisplayName("every method that writes the content of a document announces it")
    void everyWriteAnnounces() throws IOException {
        final Map<String, String> silent = new TreeMap<>();
        final TreeSet<String> writers = new TreeSet<>();
        for (final Path file : sources()) {
            final String source = Files.readString(file);
            final Matcher write = WRITES.matcher(source);
            final List<int[]> methods = METHOD.matcher(source).results()
                    .map(found -> new int[] {found.start(), found.start(1), found.end(1)}).toList();
            while (write.find()) {
                int own = -1;
                for (int index = 0; index < methods.size() && methods.get(index)[0] < write.start(); index++) {
                    own = index;
                }
                final String simple = file.getFileName().toString().replace(".java", "");
                final String name = simple + "." + (own < 0 ? "?" : source.substring(methods.get(own)[1],
                        methods.get(own)[2]));
                final String body = own < 0 ? "" : source.substring(methods.get(own)[0],
                        own + 1 < methods.size() ? methods.get(own + 1)[0] : source.length());
                writers.add(name);
                if (!ANNOUNCES.matcher(body).find()) {
                    silent.put(name, write.group());
                }
            }
        }
        assertThat(writers).as("the scan finds the writers").contains("DocumentService.replace",
                "DocumentService.create", "DocumentRewriter.store", "LanguageAdoption.adopt", "FollowingStore.store",
                "PartedStorage.write");
        assertThat(silent.keySet()).as("methods that write content without announcing it: publish DocumentWritten, or "
                + "list the method here with the reason why nothing has to follow").isEqualTo(SILENT.keySet());
    }

    /**
     * Lists the server's sources.
     *
     * @return the files
     * @throws IOException if they cannot be listed
     */
    @NotNull
    private static List<Path> sources() throws IOException {
        try (Stream<Path> files = Files.walk(Files.isDirectory(SOURCES) ? SOURCES
                : Path.of("../..").resolve("parison-server/src/main/java"))) {
            return files.filter(file -> file.toString().endsWith(".java")).sorted().toList();
        }
    }
}
