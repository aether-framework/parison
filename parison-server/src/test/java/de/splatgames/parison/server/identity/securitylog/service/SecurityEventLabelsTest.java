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

package de.splatgames.parison.server.identity.securitylog.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Checks that the browser's security log can name every kind of entry the server writes: each
 * {@link SecurityEventKind} has a sentence in the English, German and Japanese catalogs of the shell, and a group in
 * the log's filter.
 *
 * <p>The enum itself is the list of kinds, read here where it is compiled, so adding a kind without its sentences
 * fails this test in the same build. The shell's sources sit beside the server in the repository; the test reads
 * them as text and looks for the kind's name as a key of the catalog's {@code kinds} object.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecurityEventLabelsTest {

    /**
     * The shell's sources, from the server module's directory, where the build runs its tests.
     */
    private static final Path WEB = Path.of("..", "parison-web", "src");

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"en", "de", "ja"})
    @DisplayName("every kind of security event has a sentence in each language")
    void everyKindHasASentence(@NotNull final String language) throws IOException {
        final String catalog = read(WEB.resolve("i18n/locales/" + language + "/securityLog.ts"));
        final int start = catalog.indexOf("    kinds: {");
        assertThat(start).as("the kinds of the %s catalog", language).isNotNegative();
        final String kinds = catalog.substring(start);
        final List<String> missing = new ArrayList<>();
        for (final SecurityEventKind kind : SecurityEventKind.values()) {
            if (!Pattern.compile("(?m)^\\s+" + kind.name() + ":").matcher(kinds).find()) {
                missing.add(kind.name());
            }
        }
        assertThat(missing).as("kinds without a sentence in %s/securityLog.ts", language).isEmpty();
    }

    @Test
    @DisplayName("every kind of security event belongs to a group of the log's filter")
    void everyKindHasAGroup() throws IOException {
        final String groups = read(WEB.resolve("routes/server/securityLog/kinds.ts"));
        final List<String> missing = new ArrayList<>();
        for (final SecurityEventKind kind : SecurityEventKind.values()) {
            if (!groups.contains("\"" + kind.name() + "\"")) {
                missing.add(kind.name());
            }
        }
        assertThat(missing).as("kinds without a group in kinds.ts").isEmpty();
    }

    /**
     * Reads a source file of the shell.
     *
     * @param file the file
     * @return its text
     * @throws IOException if it cannot be read
     */
    @NotNull
    private static String read(@NotNull final Path file) throws IOException {
        assertThat(file).as("the shell's sources beside the server").exists();
        return Files.readString(file, StandardCharsets.UTF_8);
    }
}
