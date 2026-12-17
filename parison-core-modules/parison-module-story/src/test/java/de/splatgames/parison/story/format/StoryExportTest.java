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

package de.splatgames.parison.story.format;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.story.StoryModule;
import de.splatgames.parison.story.StoryProject;
import de.splatgames.parison.world.WorldModule;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests {@link StoryExport}: the file a person asks for.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StoryExportTest {

    /**
     * Created by the test engine.
     */
    StoryExportTest() {
    }

    /**
     * Checks that the action writes what the approved files hold, in the language asked for.
     */
    @Test
    @DisplayName("a person gets each file in the language asked for")
    void writesEachFile() {
        for (final String language : List.of("en", "de", "ja")) {
            for (final StoryFile file : StoryFile.values()) {
                final StoryExport.Exported exported = run(file.name().toLowerCase(Locale.ROOT), language,
                        List.of()).requireOutput();

                assertThat(exported.name()).isEqualTo(file.path());
                assertThat(exported.text()).isEqualTo(file.write(StoryCases.source("written"),
                        FileLanguage.of(language)).text());
                assertThat(exported.complete()).isTrue();
            }
        }
        assertThat(run("pitch", "fr", List.of()).requireOutput()).isEqualTo(run("pitch", "en", List.of())
                .requireOutput());
    }

    /**
     * Checks that the days a browser names stand beside the moments.
     */
    @Test
    @DisplayName("the days moments were changed stand in the overview")
    void writesTheDays() {
        final String text = run("status", "en", List.of(new StoryExport.Changed("p2", "2026-01-31"),
                new StoryExport.Changed("gone", "2025-12-24"))).requireOutput().text();

        assertThat(text).containsPattern("The lamp goes out \\|[^\\n]*2026-01-31 \\|").doesNotContain("2025-12-24");
    }

    /**
     * Checks that a day that is none is refused.
     *
     * @param day what the request says
     */
    @ParameterizedTest
    @DisplayName("a day that is none is refused, and nothing of it is repeated")
    @ValueSource(strings = {"", "yesterday", "2026-02-30", "2026-1-1", "2026-01-31 | x", "2026-01-31T10:00"})
    void refusesOtherDays(@NotNull final String day) {
        assertThat(run("status", "en", List.of(new StoryExport.Changed("p2", day))).failure())
                .isEqualTo("A day is written like 2026-01-31.");
    }

    /**
     * Checks that an unknown file and too many days are refused.
     */
    @Test
    @DisplayName("a file that does not exist and more days than a project has moments are refused")
    void refusesOtherRequests() {
        assertThat(run("novel", "en", List.of()).failed()).isTrue();
        assertThat(run("PITCH", "en", List.of()).failed()).isTrue();
        assertThat(run("status", "en", Collections.nCopies(10_001, new StoryExport.Changed("p2", "2026-01-31")))
                .failed()).isTrue();
    }

    /**
     * Asks for a file of the written story.
     *
     * @param file     the file
     * @param language the language
     * @param changed  the days
     * @return what the action answered
     */
    @NotNull
    private static ActionRunResult<StoryExport.Exported> run(@NotNull final String file,
                                                             @NotNull final String language,
                                                             @NotNull final List<StoryExport.Changed> changed) {
        final StoryProject project = StoryCases.written();
        return ModuleTester.of(StoryModule.class).reading(NpcModule.class).reading(WorldModule.class)
                .action(StoryExport.EXPORT).services(project.services())
                .documents(project.documents().toArray(ProjectDocument<?>[]::new))
                .run(new StoryExport.Request(file, language, changed));
    }
}
