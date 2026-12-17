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

package de.splatgames.parison.cutscene.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Rules for the module as a whole.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CutsceneApiTest {

    @Test
    @DisplayName("no source knows an engine or a game")
    void knowsNoEngine() throws IOException {
        final List<Path> files = new ArrayList<>(List.of(Path.of("pom.xml")));
        try (Stream<Path> sources = Files.walk(Path.of("src/main"))) {
            sources.filter(Files::isRegularFile).forEach(files::add);
        }
        assertThat(files).hasSizeGreaterThan(30);
        for (final Path file : files) {
            assertThat(Files.readString(file).toLowerCase(Locale.ROOT)).as("%s", file)
                    .doesNotContain("glazz2d", "starely");
        }
    }

    @Test
    @DisplayName("the ids of the extension points stay as they are")
    void idsStay() {
        assertThat(CutsceneApi.ID.value()).isEqualTo("core.cutscene");
        assertThat(CutsceneApi.STEP_KINDS.id()).startsWith("core.cutscene");
        assertThat(CutsceneApi.FORMATS.id()).startsWith("core.cutscene").isNotEqualTo(CutsceneApi.STEP_KINDS.id());
    }
}
