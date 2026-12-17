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

package de.splatgames.parison.examples.release;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.examples.dialogue.DialogueModule;
import de.splatgames.parison.examples.tilemap.TilemapModule;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.media.Screenshot;
import de.splatgames.parison.module.api.release.ChangeKind;
import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import de.splatgames.parison.module.api.release.ReleaseNotes;
import de.splatgames.parison.module.api.release.ReleaseTarget;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ReleaseCheck;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the examples for release notes on the map and dialogue editors.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReleaseExamplesTest {

    @Test
    @DisplayName("the map editor's releases pass the strict check, screenshot files included")
    void checksTheMapEditor() {
        final ReleaseCheck releases = ModuleTester.of(TilemapModule.class).releases().assertTranslated("de", "ja");

        assertThat(releases.releases()).extracting(release -> release.version().toString())
                .containsExactly("1.0.0", "0.9.1");
        assertThat(releases.screenshots().get("place-many")).extracting(Screenshot::entry).containsExactly(
                "META-INF/parison/screenshots/place-many.png", "META-INF/parison/screenshots/place-many.dark.png",
                "META-INF/parison/screenshots/place-many.de.png",
                "META-INF/parison/screenshots/place-many.de.dark.png");
        final ReleaseEntry highlight = releases.release("1.0.0").highlights().getFirst();
        assertThat(highlight.opens()).contains(new ReleaseTarget(ReleaseTarget.Kind.DOCUMENT_TYPE, "map"));
        assertThat(highlight.screenshot()).contains("place-many");
        assertThat(highlight.illustration()).contains("place-objects");
    }

    @Test
    @DisplayName("a painter reads the fix on maps, and the highlight goes to the people who place objects")
    void filtersByActivity() {
        final List<ReleaseEntry> forPainters = ReleaseExamples.testReleases();

        assertThat(forPainters).extracting(ReleaseEntry::id).containsExactly("undo-after-resize");
        assertThat(ModuleTester.of(TilemapModule.class).releases().concerning("place-objects"))
                .extracting(ReleaseEntry::id).containsExactly("place-many", "undo-after-resize",
                        "spawn-on-hidden-layer");
    }

    @Test
    @DisplayName("a release told as a story keeps its headline, lead, areas, feature with a clip and frames")
    void declaresTheStory() {
        final ReleaseNotes notes = ModuleDefinition.of(module -> {
            module.id(ModuleId.of("acme.story")).version("1.2.0").requiresHost("^0.1").displayName("Story")
                    .displayName("de", "Geschichte");
            module.illustration("paint-maps");
            ReleaseExamples.declareArea(module);
            module.area("tilesets").name("Tilesets").name("de", "Tilesets");
            ReleaseExamples.declareClip(module);
            ReleaseExamples.declareReleaseStory(module);
        }).releaseNotes();
        final ReleaseNotes frames = ModuleDefinition.of(module -> {
            module.id(ModuleId.of("acme.frames")).version("1.2.0").requiresHost("^0.1").displayName("Frames");
            ReleaseExamples.declareFrames(module);
        }).releaseNotes();

        assertThat(notes.warnings()).isEmpty();
        final ReleaseDefinition story = notes.releases().getFirst();
        assertThat(story.headline()).isPresent();
        assertThat(story.lead()).isPresent();
        assertThat(story.features()).singleElement().satisfies(feature -> {
            assertThat(feature.clip()).contains("animate-tiles");
            assertThat(feature.area()).contains("tilesets");
        });
        assertThat(story.entry("random-mode").orElseThrow().title()).isPresent();
        assertThat(notes.clip("animate-tiles").orElseThrow().variants()).hasSize(4);
        assertThat(frames.warnings()).isEmpty();
        assertThat(frames.releases().getFirst().features().getFirst().wide()).isTrue();
        assertThat(frames.frames("place-object").orElseThrow().frames()).hasSize(2);
    }

    @Test
    @DisplayName("the dialogue editor's export change needs action and links to its documentation")
    void declaresActionNeeded() {
        final ReleaseDefinition release = ModuleDefinition.of(new DialogueModule()).releases().getFirst();
        final ReleaseEntry action = release.entry("yaml-choices").orElseThrow();

        assertThat(action.kind()).isEqualTo(ChangeKind.ACTION_NEEDED);
        assertThat(action.audience().administrators()).isTrue();
        assertThat(action.audience().activities()).containsExactly("write-dialogue");
        assertThat(action.documentation()).contains(URI.create("https://docs.example.com/dialogue/yaml-choices"));
        assertThat(release.entry("unchecked-lines").orElseThrow().audience().everyone()).isTrue();
        assertThat(release.highlights()).isEmpty();
    }
}
