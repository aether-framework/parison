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

package de.splatgames.parison.cutscene.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The cutscene modules and the dialog API know no engine and no game: the open format is written for every engine,
 * and an engine's own format comes from its own module, without a change here.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NeutralityTest {

    /**
     * No source, resource, message or build file of the three modules names an engine or a game.
     *
     * @throws IOException if a file cannot be read
     */
    @Test
    @DisplayName("the cutscene modules and the dialog API name no engine")
    void namesNoEngine() throws IOException {
        final List<Path> files = new ArrayList<>();
        for (final String module : List.of("parison-module-cutscene", "parison-module-cutscene-api",
                "parison-module-dialog-api")) {
            final Path root = Path.of("..", module);
            files.add(root.resolve("pom.xml"));
            try (Stream<Path> sources = Files.walk(root.resolve("src/main"))) {
                sources.filter(Files::isRegularFile)
                        .filter(file -> !file.toString().contains("node_modules"))
                        .forEach(files::add);
            }
        }
        assertThat(files).hasSizeGreaterThan(100);
        for (final Path file : files) {
            final String text = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1)
                    .toLowerCase(Locale.ROOT);
            assertThat(text).as("%s", file).doesNotContain("glazz2d", "starely");
        }
    }
}
