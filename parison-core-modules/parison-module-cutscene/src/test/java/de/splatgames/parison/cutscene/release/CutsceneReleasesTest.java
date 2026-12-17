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


package de.splatgames.parison.cutscene.release;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.CutsceneModule;
import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ReleaseCheck;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the Cutscenes module's release notes as the server loads them, strictly and translated.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("The Cutscenes module's release notes")
final class CutsceneReleasesTest {

    /**
     * Creates the test.
     */
    CutsceneReleasesTest() {
    }

    /**
     * The first release is the module's current version, translated, with nothing only administrators read.
     */
    @Test
    @DisplayName("tell the first release, translated")
    void firstRelease() {
        final ReleaseCheck releases = ModuleTester.of(CutsceneModule.class).releases().assertTranslated("de", "ja");
        final ReleaseDefinition first = releases.releases().getFirst();

        assertThat(releases.releases()).hasSize(1);
        assertThat(first.version()).isEqualTo(ModuleTester.of(CutsceneModule.class).definition().version());
        assertThat(releases.warnings()).isEmpty();
        assertThat(first.all()).noneMatch(entry -> entry.audience().administrators());
    }
}
