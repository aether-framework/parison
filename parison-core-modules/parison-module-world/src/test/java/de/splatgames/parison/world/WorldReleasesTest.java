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
package de.splatgames.parison.world;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ReleaseCheck;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the World module's release notes as the server loads them, strictly and translated.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("The World module's release notes")
final class WorldReleasesTest {

    /**
     * Creates the test.
     */
    WorldReleasesTest() {
    }

    /**
     * The first release is the module's current version: one highlight about the calendar and its conditions, the
     * features around it, every text in German and Japanese, nothing for administrators alone.
     */
    @Test
    @DisplayName("tell the first release as a story, translated")
    void firstRelease() {
        final ReleaseCheck releases = ModuleTester.of(WorldModule.class).releases().assertTranslated("de", "ja");
        final ReleaseDefinition first = releases.releases().getFirst();

        assertThat(releases.releases()).hasSize(1);
        assertThat(first.version()).isEqualTo(ModuleTester.of(WorldModule.class).definition().version());
        assertThat(releases.warnings()).isEmpty();
        assertThat(first.headline()).isPresent();
        assertThat(first.lead()).isPresent();
        assertThat(first.highlights()).extracting(ReleaseEntry::id).containsExactly("calendar");
        assertThat(first.features()).extracting(ReleaseEntry::id).containsExactly("conditions", "game-clock",
                "flags-and-variables", "variants-follow");
        assertThat(first.entries()).extracting(ReleaseEntry::id).contains("calendar-presets", "agent-tools");
        assertThat(first.all()).noneMatch(entry -> entry.audience().administrators());
    }
}
