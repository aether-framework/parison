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

package de.splatgames.parison.translation;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.release.ChangeKind;
import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ReleaseCheck;
import java.time.LocalDate;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the Translation module's release notes as the server loads them, strictly, and what each activity reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Translation's release notes")
final class TranslationReleasesTest {

    /**
     * Creates the test.
     */
    TranslationReleasesTest() {
    }

    /**
     * Checks the releases strictly, every text in German and Japanese.
     *
     * @return the checked releases
     */
    @NotNull
    private static ReleaseCheck releases() {
        return ModuleTester.of(TranslationModule.class).releases().assertTranslated("de", "ja");
    }

    /**
     * The module tells one release, its first public one, dated with the platform's release and never above the
     * module's own version, with three highlights and nothing fixed against builds nobody saw.
     */
    @Test
    @DisplayName("tell exactly one release, the first public one")
    void onlyRelease() {
        final ReleaseCheck releases = releases();

        assertThat(releases.warnings()).isEmpty();
        assertThat(releases.releases()).extracting(release -> release.version().toString()).containsExactly("0.1.0");
        final ReleaseDefinition first = releases.releases().getFirst();
        assertThat(first.date()).hasValue(LocalDate.of(2026, 12, 18));
        assertThat(first.version())
                .isLessThanOrEqualTo(ModuleTester.of(TranslationModule.class).definition().version());
        assertThat(first.headline()).isPresent();
        assertThat(first.lead()).isPresent();
        assertThat(first.highlights()).extracting(ReleaseEntry::id).containsExactly("tables", "work-queues",
                "review");
        assertThat(first.all()).noneMatch(entry -> entry.kind() == ChangeKind.FIXED);
    }

    /**
     * Translators and reviewers read about texts other modules own and about speakers that are characters.
     */
    @Test
    @DisplayName("tell translators and reviewers about owned texts and speakers")
    void ownedTexts() {
        assertThat(releases().concerning(TranslationWork.TRANSLATE)).extracting(ReleaseEntry::id)
                .contains("owned-texts", "speakers", "owner-visibility");
        assertThat(releases().concerning(TranslationWork.REVIEW)).extracting(ReleaseEntry::id)
                .contains("owned-texts", "speakers", "review");
    }

    /**
     * A translator reads the Work view and the bulk keys, but not what only source writers do.
     */
    @Test
    @DisplayName("tell a translator about the queues, not about writing the source")
    void translator() {
        assertThat(releases().concerning(TranslationWork.TRANSLATE)).extracting(ReleaseEntry::id)
                .contains("tables", "work-queues", "bulk-keys", "only-my-changes", "history-filter")
                .doesNotContain("write-source", "outdated-by-change");
    }

    /**
     * A source writer reads their own queues and the choice an outdating change offers, but not the bulk keys.
     */
    @Test
    @DisplayName("tell a source writer about their queues, not about the bulk keys")
    void sourceWriter() {
        assertThat(releases().concerning(TranslationWork.WRITE_SOURCE)).extracting(ReleaseEntry::id)
                .contains("tables", "write-source", "outdated-by-change", "only-my-changes")
                .doesNotContain("bulk-keys", "work-queues");
    }

    /**
     * Nothing in the notes is for administrators only, so every entry reaches people in a project.
     */
    @Test
    @DisplayName("address people in a project, not administrators")
    void noAdministratorEntries() {
        assertThat(releases().release("0.1.0").all())
                .noneMatch(entry -> entry.audience().administrators());
    }
}
