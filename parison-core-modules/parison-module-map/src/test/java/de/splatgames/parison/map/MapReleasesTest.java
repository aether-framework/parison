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

package de.splatgames.parison.map;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.media.Clip;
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
 * Checks the Map module's release notes as the server loads them, strictly, so no release is left out at start-up.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("The Map module's release notes")
final class MapReleasesTest {

    /**
     * Creates the test.
     */
    MapReleasesTest() {
    }

    /**
     * Checks the releases strictly, every text in German and Japanese.
     *
     * @return the checked releases
     */
    @NotNull
    private static ReleaseCheck releases() {
        return ModuleTester.of(MapModule.class).releases().assertTranslated("de", "ja");
    }

    /**
     * The module tells one release, its first public one, dated with the platform's release and never above the
     * module's own version.
     */
    @Test
    @DisplayName("tell exactly one release, the first public one")
    void onlyRelease() {
        final ReleaseCheck releases = releases();

        assertThat(releases.warnings()).isEmpty();
        assertThat(releases.releases()).extracting(release -> release.version().toString()).containsExactly("0.1.0");
        final ReleaseDefinition first = releases.releases().getFirst();
        assertThat(first.date()).hasValue(LocalDate.of(2026, 12, 18));
        assertThat(first.version()).isLessThanOrEqualTo(ModuleTester.of(MapModule.class).definition().version());
        assertThat(first.all()).noneMatch(entry -> entry.kind() == ChangeKind.FIXED);
        assertThat(first.all()).noneMatch(entry -> entry.audience().administrators());
    }

    /**
     * Whoever places objects reads about the object tools.
     */
    @Test
    @DisplayName("tell those who place objects about the object tools")
    void placers() {
        assertThat(releases().concerning(MapWork.PLACE_OBJECTS)).extracting(ReleaseEntry::id).contains("object-tools");
    }

    /**
     * The release tells its story: a headline, three highlights, features with their screenshots, the clip of a tile's
     * animation in every variant, the frames of placing an object, and the agents' tools.
     */
    @Test
    @DisplayName("tell the release as a story with its clip, frames and areas")
    void story() {
        final ReleaseCheck releases = releases();
        final ReleaseDefinition story = releases.release("0.1.0");

        assertThat(story.headline()).isPresent();
        assertThat(story.lead()).isPresent();
        assertThat(story.highlights()).extracting(ReleaseEntry::id).containsExactly("paint-tiles",
                "objects-together", "animate-tiles");
        assertThat(story.features()).extracting(ReleaseEntry::id).containsExactly("stroke-history", "layer-groups",
                "collision-shapes", "tileset-from-image", "map-problems", "variant-routes");
        assertThat(releases.clips().get("animate-tiles")).hasSize(6).allSatisfy(clip -> {
            assertThat(clip.width()).isBetween(Clip.MIN_WIDTH, Clip.MAX_WIDTH);
            assertThat(clip.durationMillis()).isLessThanOrEqualTo(20_000);
        });
        assertThat(story.entry("objects-together").orElseThrow().frames()).contains("place-object");
        assertThat(story.entries()).extracting(ReleaseEntry::id).contains("tiled-files", "agent-tools",
                "agent-layers");
    }
}
