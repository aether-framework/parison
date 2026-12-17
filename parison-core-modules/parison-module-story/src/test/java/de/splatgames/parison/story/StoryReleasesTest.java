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
package de.splatgames.parison.story;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ReleaseCheck;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the Story module's release notes as the server loads them, strictly and translated.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("The Story module's release notes")
final class StoryReleasesTest {

    /**
     * Creates the test.
     */
    StoryReleasesTest() {
    }

    /**
     * The first release is told as a story in English, German and Japanese, for the version the module has, and none
     * of its entries is meant only for administrators.
     */
    @Test
    @DisplayName("tell the first release as a story, translated")
    void firstRelease() {
        final ReleaseCheck releases = ModuleTester.of(StoryModule.class).releases().assertTranslated("de", "ja");
        final ReleaseDefinition first = releases.releases().getFirst();

        assertThat(releases.releases()).hasSize(1);
        assertThat(first.version()).isEqualTo(ModuleTester.of(StoryModule.class).definition().version());
        assertThat(releases.warnings()).isEmpty();
        assertThat(first.headline()).isPresent();
        assertThat(first.lead()).isPresent();
        assertThat(first.highlights()).extracting(ReleaseEntry::id).containsExactly("questions");
        assertThat(first.features()).extracting(ReleaseEntry::id).containsExactly("shape", "moments", "cast",
                "graph", "status", "files");
        assertThat(first.entries()).extracting(ReleaseEntry::id).contains("example", "agent-tools");
        assertThat(first.all()).noneMatch(entry -> entry.audience().administrators());
    }
}
