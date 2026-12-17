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

package de.splatgames.parison.glazz2d;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.release.ChangeKind;
import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ReleaseCheck;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the Glazz2D module's release notes as the server loads them, strictly and translated, with their screenshot
 * files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("The Glazz2D module's release notes")
final class Glazz2dReleasesTest {

    /**
     * Creates the test.
     */
    Glazz2dReleasesTest() {
    }

    /**
     * The module tells one release, its first public one, dated with the platform's release and never above the
     * module's own version, every text in German and Japanese, every screenshot in both themes and three languages.
     */
    @Test
    @DisplayName("tell exactly one release as a story, translated, with its screenshots")
    void firstRelease() {
        final ReleaseCheck releases = ModuleTester.of(Glazz2dModule.class).releases().assertTranslated("de", "ja");

        assertThat(releases.warnings()).isEmpty();
        assertThat(releases.releases()).extracting(release -> release.version().toString()).containsExactly("0.1.0");
        final ReleaseDefinition first = releases.release("0.1.0");
        assertThat(first.date()).hasValue(LocalDate.of(2026, 12, 18));
        assertThat(first.version())
                .isLessThanOrEqualTo(ModuleTester.of(Glazz2dModule.class).definition().version());
        assertThat(first.headline()).isPresent();
        assertThat(first.lead()).isPresent();
        assertThat(first.highlights()).extracting(ReleaseEntry::id).containsExactly("tile-masks", "world-export");
        assertThat(first.features()).extracting(ReleaseEntry::id).containsExactly("collision-pixels",
                "light-weather", "scene-export", "engine-values", "character-export", "calendar");
        assertThat(first.all()).noneMatch(entry -> entry.kind() == ChangeKind.FIXED);
        assertThat(first.all()).noneMatch(entry -> entry.audience().administrators());
        assertThat(releases.screenshots()).containsOnlyKeys("mask-panel", "light-preview", "export-profile")
                .allSatisfy((name, variants) -> assertThat(variants).hasSize(6));
    }

    /**
     * Scenes, characters and the world each have their part in the one release: the scene's picture size, the
     * light that follows the clock, the weather in conditions and the checks of rigs and dialog boxes.
     */
    @Test
    @DisplayName("tell about scenes, characters, the calendar and the agents in the same release")
    void scenesCharactersAndCalendar() {
        final ReleaseDefinition first = ModuleTester.of(Glazz2dModule.class).releases()
                .assertTranslated("de", "ja").release("0.1.0");

        assertThat(first.entries()).extracting(ReleaseEntry::id).contains("scene-picture-size",
                "light-follows-clock", "weather-condition", "rig-size", "rig-check", "box-fit-check", "agent-tools");
    }
}
