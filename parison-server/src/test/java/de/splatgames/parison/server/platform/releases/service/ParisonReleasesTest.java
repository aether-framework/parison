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

package de.splatgames.parison.server.platform.releases.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleApi;
import de.splatgames.parison.module.api.ParisonPlace;
import de.splatgames.parison.module.api.media.IllustrationDefinition;
import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import de.splatgames.parison.module.api.release.ReleaseNotes;
import de.splatgames.parison.module.api.release.ReleaseTarget;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks Parison's own release notes as strictly as {@code ModuleTester.releases()} checks a module's: nothing left
 * out with a warning, every text in German and Japanese, every picture's file present and within the illustration
 * rules, every "Show me" one of the shell's places, and the audiences the shell may use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Parison's own release notes")
final class ParisonReleasesTest {

    /**
     * Creates the test.
     */
    ParisonReleasesTest() {
    }

    /**
     * Declares the notes against Parison's version without its {@code -SNAPSHOT} marker.
     *
     * @return the checked notes
     */
    @NotNull
    private static ReleaseNotes notes() {
        return ReleaseNotes.declare(ModuleApi.version().toString(), ReleaseOwners.SHELL_LANGUAGES,
                new ParisonReleases()::declare);
    }

    /**
     * Nothing is left out, and nothing is missing a translation.
     */
    @Test
    @DisplayName("are complete in every language and leave nothing out")
    void complete() {
        final ReleaseNotes notes = notes();

        assertThat(notes.warnings()).isEmpty();
        assertThat(notes.untranslated()).isEmpty();
        assertThat(notes.releases()).isNotEmpty();
    }

    /**
     * The newest release is Parison's current version, so a person hears about what the running server can do.
     */
    @Test
    @DisplayName("describe the current version")
    void currentVersion() {
        final SemanticVersion current = ModuleApi.version();
        final String bare = current.major() + "." + current.minor() + "." + current.patch();

        assertThat(notes().releases().getFirst().version()).hasToString(bare);
    }

    /**
     * The first release is dated with the release of the whole platform and tells what everybody meets in a project:
     * the folders and the trash, working together, the words that are kept, and AI agents.
     */
    @Test
    @DisplayName("date the first release and tell about projects worked on together and AI agents")
    void firstRelease() {
        final ReleaseDefinition first = notes().releases().getLast();

        assertThat(first.version()).hasToString("0.1.0");
        assertThat(first.date()).hasValue(LocalDate.of(2026, 12, 18));
        assertThat(first.all()).extracting(ReleaseEntry::id).contains("folders", "together", "every-word",
                "agents", "agent-named", "archives");
    }

    /**
     * Each picture has its file, which passes the same check a module's illustration does.
     */
    @Test
    @DisplayName("ship every picture they show")
    void pictures() {
        final ReleaseNotes notes = notes();
        final ReleaseOwner owner = ReleaseOwners.shell(new ParisonReleases(), ModuleApi.version(),
                ParisonReleasesTest.class.getClassLoader());

        assertThat(owner.illustrations().keySet())
                .containsExactlyInAnyOrderElementsOf(notes.illustrations().stream()
                        .map(IllustrationDefinition::name).toList());
        for (final ReleaseDefinition release : notes.releases()) {
            for (final ReleaseEntry highlight : release.highlights()) {
                assertThat(highlight.illustration()).as(highlight.id()).isPresent();
                assertThat(owner.illustrations()).as(highlight.id())
                        .containsKey(highlight.illustration().orElseThrow());
                assertThat(highlight.demo()).as(highlight.id()).isPresent();
            }
        }
    }

    /**
     * "Show me" leads only to Parison's own places, and the audiences are the ones the shell can tell apart.
     */
    @Test
    @DisplayName("lead to the shell's own places, for the shell's audiences")
    void placesAndAudiences() {
        final List<String> problems = new ArrayList<>();
        for (final ReleaseDefinition release : notes().releases()) {
            for (final ReleaseEntry entry : release.all()) {
                entry.opens().ifPresent(target -> {
                    if (target.kind() != ReleaseTarget.Kind.PARISON_PLACE
                            || ParisonPlace.byName(target.name()).isEmpty()) {
                        problems.add(entry.id() + " opens " + target);
                    }
                });
                if (!entry.audience().activities().isEmpty() || !entry.audience().documentTypes().isEmpty()) {
                    problems.add(entry.id() + " names activities or document types");
                }
                if (entry.highlight() && entry.audience().administrators()) {
                    problems.add(entry.id() + " is a highlight for administrators");
                }
            }
        }

        assertThat(problems).isEmpty();
    }

    /**
     * The words follow the voice of the rest of Parison: no exclamation marks, and no module named.
     */
    @Test
    @DisplayName("speak plainly and name no module")
    void words() {
        final List<String> problems = new ArrayList<>();
        for (final ReleaseDefinition release : notes().releases()) {
            for (final ReleaseEntry entry : release.all()) {
                final List<String> texts = new ArrayList<>();
                texts.add(entry.text().text());
                texts.addAll(entry.text().translations().values());
                entry.title().ifPresent(title -> {
                    texts.add(title.text());
                    texts.addAll(title.translations().values());
                });
                for (final String text : texts) {
                    final String lower = text.toLowerCase(Locale.ROOT);
                    if (text.contains("!") || text.contains("！") || lower.contains("translation module")
                            || lower.contains("exciting")) {
                        problems.add(entry.id() + ": " + text);
                    }
                }
            }
        }

        assertThat(problems).isEmpty();
    }
}
