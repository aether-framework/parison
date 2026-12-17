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

package de.splatgames.parison.module.api.release;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Level;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.media.FramesDefinition;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the declaration of a release told as a story: headline and lead, features, titled entries, areas, clips,
 * frames and the one layout hint, and the checks that leave a broken part out with a warning.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReleaseStoryTest {

    /**
     * The id of the modules declared in the tests.
     */
    private static final ModuleId ID = ModuleId.of("acme.maps");

    /**
     * The document type of the modules declared in the tests.
     */
    private static final DocumentType<Level> MAP = DocumentType.of(ID, "map", Level.class);

    @Test
    @DisplayName("a release with headline, lead, features, titled entries, areas, a clip and frames is kept whole")
    void keepsTheStory() {
        final ReleaseNotes notes = definition(module -> {
            module.illustration("paint");
            module.area("painting").name("Painting").name("de", "Malen");
            module.area("objects").name("Objects").name("de", "Objekte");
            module.screenshot("step-one").alt("The object layer chosen").alt("de", "Die Objektebene gewählt");
            module.screenshot("step-two").alt("A rectangle drawn").alt("de", "Ein Rechteck gezogen");
            module.frames("place").frame("step-one").caption("Choose the layer").caption("de", "Wähle die Ebene")
                    .and().frame("step-two").caption("Draw").caption("de", "Ziehe").and();
            module.clip("water").alt("Water that moves").alt("de", "Wasser, das sich bewegt")
                    .transcript("Two frames are added and play.").transcript("de", "Zwei Bilder spielen.").dark();
            module.release("1.2.0").on("2026-12-12")
                    .headline("Maps you paint together").headline("de", "Karten, die ihr zusammen malt")
                    .lead("Every tool works on the map.").lead("de", "Jedes Werkzeug arbeitet auf der Karte.")
                    .highlight("paint").title("Paint").title("de", "Malen").text("Paint.").text("de", "Male.")
                    .illustration("paint").demo("paint-path").in("painting").and()
                    .feature(ChangeKind.CHANGED, "objects").title("Objects").title("de", "Objekte")
                    .text("Objects move as one.").text("de", "Objekte bewegen sich zusammen.").frames("place")
                    .wide().in("objects").and()
                    .feature(ChangeKind.NEW, "water").title("Water").title("de", "Wasser").text("Water moves.")
                    .text("de", "Wasser bewegt sich.").clip("water").and()
                    .entry(ChangeKind.NEW, "random").title("Random mode").title("de", "Zufallsmodus")
                    .text("The stamp picks by probability.").text("de", "Der Stempel wählt nach Wahrscheinlichkeit.")
                    .in("painting").and()
                    .entry(ChangeKind.FIXED, "undo").text("Undo works.").text("de", "Rückgängig geht.");
            module.release("1.1.1").feature(ChangeKind.IMPROVED, "faster").title("Faster").title("de", "Schneller")
                    .text("Maps open faster.").text("de", "Karten öffnen schneller.");
        }).releaseNotes();

        assertThat(notes.warnings()).isEmpty();
        assertThat(notes.untranslated()).isEmpty();
        assertThat(notes.areas()).extracting(ReleaseArea::id).containsExactly("painting", "objects");
        assertThat(notes.clip("water")).hasValueSatisfying(clip -> {
            assertThat(clip.transcript().text()).isEqualTo("Two frames are added and play.");
            assertThat(clip.variants()).hasSize(2);
        });
        assertThat(notes.frames("place")).hasValueSatisfying(frames -> assertThat(frames.frames())
                .extracting(FramesDefinition.Frame::screenshot).containsExactly("step-one", "step-two"));
        final ReleaseDefinition story = notes.release("1.2.0").orElseThrow();
        assertThat(story.headline()).hasValueSatisfying(text -> assertThat(text.text())
                .isEqualTo("Maps you paint together"));
        assertThat(story.lead()).isPresent();
        assertThat(story.highlights()).singleElement().satisfies(highlight -> {
            assertThat(highlight.tier()).isEqualTo(ReleaseEntry.Tier.HIGHLIGHT);
            assertThat(highlight.area()).contains("painting");
            assertThat(highlight.wide()).isFalse();
        });
        assertThat(story.features()).extracting(ReleaseEntry::id).containsExactly("objects", "water");
        assertThat(story.entries()).extracting(ReleaseEntry::id).containsExactly("objects", "water", "random",
                "undo");
        final ReleaseEntry objects = story.entry("objects").orElseThrow();
        assertThat(objects.feature()).isTrue();
        assertThat(objects.frames()).contains("place");
        assertThat(objects.wide()).isTrue();
        assertThat(objects).hasToString("ReleaseEntry[CHANGED objects, feature]");
        assertThat(story.entry("water").orElseThrow().clip()).contains("water");
        assertThat(story.entry("random").orElseThrow().title()).isPresent();
        assertThat(story.entry("undo").orElseThrow().title()).isEmpty();
        assertThat(notes.release("1.1.1").orElseThrow().features()).hasSize(1);
    }

    @Test
    @DisplayName("features are at most six, of the kinds NEW, IMPROVED and CHANGED, with a title")
    void checksFeatures() {
        assertThat(warnings(module -> {
            final ReleaseSpec release = module.release("1.0.0");
            for (int index = 0; index < 7; index++) {
                release.feature(ChangeKind.NEW, "f" + index).title("F").text("F.");
            }
        })).containsExactly("The release 1.0.0 is left out: it has 7 features; the maximum is 6, so make the "
                + "others entries");
        assertThat(warnings(module -> module.release("1.0.0").feature(ChangeKind.FIXED, "a").title("A").text("A.")
                .and().feature(ChangeKind.NEW, "b").text("B."))).containsExactly("The release 1.0.0 is left out: "
                + "feature a: a feature is NEW, IMPROVED or CHANGED, not FIXED; declare it with entry(...); feature b: "
                + "the title is missing; declare it with .title(\"What changed, in a few words\")");
    }

    @Test
    @DisplayName("headline and lead are optional, once each, within their lengths")
    void checksHeadlineAndLead() {
        assertThat(warnings(module -> module.release("1.0.0").headline("A").headline("B").lead("x".repeat(201))
                .entry(ChangeKind.FIXED, "a").text("A."))).containsExactly("The release 1.0.0 is left out: its "
                + "headline is declared 2 times; declare it once; its lead is 201 characters long, the maximum is 200");
        assertThat(warnings(module -> module.release("1.0.0").headline("x".repeat(81)).headline("de", "Titel")
                .entry(ChangeKind.FIXED, "a").text("A."))).containsExactly("The release 1.0.0 is left out: its "
                + "headline is 81 characters long, the maximum is 80");
        assertThat(warnings(module -> module.release("1.0.0").lead("de", "Nur Deutsch").entry(ChangeKind.FIXED, "a")
                .text("A."))).containsExactly("The release 1.0.0 is left out: its lead has translations but no text "
                + "of its own; declare it with .lead(\"What changes for the people who use it\")");
    }

    @Test
    @DisplayName("an area is declared once with a name, and a change names one declared area")
    void checksAreas() {
        assertThat(warnings(module -> {
            module.area("painting").name("Painting");
            module.area("painting").name("Again");
            module.area("Bad").name("Bad");
            assertThat(module.area("unnamed")).isNotNull();
            module.area("long").name("x".repeat(41));
            module.release("1.0.0").entry(ChangeKind.FIXED, "a").text("A.").in("objects").and()
                    .entry(ChangeKind.FIXED, "b").text("B.").in("painting").in("painting");
        })).containsExactly(
                "The area painting is left out: it is declared more than once",
                "The area Bad is left out: the name is invalid; use 1 to 64 lower-case letters, digits and single "
                        + "inner hyphens, starting with a letter",
                "The area unnamed is left out: the name is missing; declare it with .name(\"Painting\")",
                "The area long is left out: the name is 41 characters long, the maximum is 40",
                "The release 1.0.0 is left out: entry a: it names the area \"objects\", which is not declared or is "
                        + "left out; declare it with area(\"objects\"); entry b: it names 2 areas; name one");
    }

    @Test
    @DisplayName("a clip needs an alternative text and a transcript that say different things")
    void checksClips() {
        assertThat(warnings(module -> {
            assertThat(module.clip("bare")).isNotNull();
            module.clip("named").alt("water.webm").transcript("It plays.");
            module.clip("echo").alt("Water moves").transcript("Water moves.");
            module.clip("tongues").alt("Water").transcript("It plays.").languages("de", "DE", "not a tag");
        })).containsExactly(
                "The clip bare is left out: the alternative text is missing; declare it with .alt(\"What the clip "
                        + "shows\"); the transcript is missing; declare it with .transcript(\"What happens in the "
                        + "clip, step by step\")",
                "The clip named is left out: the alternative text is a file name; say in a sentence what the clip "
                        + "shows",
                "The clip echo is left out: the transcript repeats the alternative text; say what happens in the "
                        + "clip, step by step",
                "The clip tongues is left out: the language DE is named more than once; the language \"not a tag\" "
                        + "is not a well-formed BCP 47 language tag");
    }

    @Test
    @DisplayName("frames are two to six different screenshots with captions")
    void checksFrames() {
        assertThat(warnings(module -> {
            module.screenshot("one").alt("One");
            module.screenshot("two").alt("Two");
            module.frames("single").frame("one").caption("One").and();
            module.frames("twice").frame("one").caption("One").and().frame("one").caption("Again").and();
            module.frames("unknown").frame("one").caption("One").and().frame("ghost").caption("Ghost").and();
            module.frames("silent").frame("one").and().frame("two").caption("x".repeat(61)).and();
        })).containsExactly(
                "The frames single are left out: it has 1 frames; frames are 2 to 6 screenshots",
                "The frames twice are left out: the screenshot one is a frame more than once",
                "The frames unknown are left out: a frame names the screenshot \"ghost\", which is not declared or "
                        + "is left out; declare it with screenshot(\"ghost\")",
                "The frames silent are left out: the caption of frame one is missing; declare it with "
                        + ".caption(\"The step the frame shows\"); the caption of frame two is 61 characters long, "
                        + "the maximum is 60");
    }

    @Test
    @DisplayName("an entry shows no clip, frames or wide picture; a section shows a clip or frames, not both")
    void checksMediaOfEachTier() {
        assertThat(warnings(module -> {
            module.screenshot("one").alt("One");
            module.screenshot("two").alt("Two");
            module.frames("steps").frame("one").caption("One").and().frame("two").caption("Two").and();
            module.clip("water").alt("Water").transcript("It plays.");
            module.release("1.0.0")
                    .entry(ChangeKind.NEW, "a").text("A.").clip("water").frames("steps").wide().and()
                    .feature(ChangeKind.NEW, "b").title("B").text("B.").clip("water").frames("steps").and()
                    .feature(ChangeKind.NEW, "c").title("C").text("C.").clip("ghost");
        })).containsExactly("The release 1.0.0 is left out: entry a: an entry has no clip; only a highlight or a "
                + "feature shows a picture; entry a: an entry has no frames; only a highlight or a feature shows a "
                + "picture; entry a: it names a clip and frames; name one of them; entry a: an entry has no picture "
                + "to make wide; only a highlight or a feature is wide(); feature b: it names a clip and frames; name "
                + "one of them; feature c: it names the clip \"ghost\", which is not declared or is left out; declare "
                + "it with clip(\"ghost\")");
    }

    @Test
    @DisplayName("the new texts are noted when they lack a language of the module's name")
    void notesUntranslatedTexts() {
        final ReleaseNotes notes = definition(module -> {
            module.displayName("de", "Karten");
            module.area("painting").name("Painting");
            module.screenshot("one").alt("One").alt("de", "Eins");
            module.screenshot("two").alt("Two").alt("de", "Zwei");
            module.frames("steps").frame("one").caption("One").and().frame("two").caption("Two").caption("de", "Zwei")
                    .and();
            module.clip("water").alt("Water").transcript("It plays.");
            module.release("1.0.0").headline("Head").lead("Lead.").feature(ChangeKind.NEW, "a").title("A")
                    .title("de", "A").text("A.").text("de", "A.");
        }).releaseNotes();

        assertThat(notes.untranslated()).containsExactly(
                "The alternative text of clip water has no translation for de; people in these languages read the "
                        + "owner's own text",
                "The transcript of clip water has no translation for de; people in these languages read the owner's "
                        + "own text",
                "The caption of frame one of steps has no translation for de; people in these languages read the "
                        + "owner's own text",
                "The name of area painting has no translation for de; people in these languages read the owner's "
                        + "own text",
                "The release 1.0.0: the headline has no translation for de; people in these languages read the "
                        + "owner's own text",
                "The release 1.0.0: the lead has no translation for de; people in these languages read the owner's "
                        + "own text");
        assertThat(notes.untranslatedTexts()).hasSize(6);
    }

    /**
     * Defines a module with the identity and the map, plus a declaration.
     *
     * @param declaration the rest of the declaration
     * @return the definition
     */
    @NotNull
    private static ModuleDefinition definition(@NotNull final Consumer<ModuleSpec> declaration) {
        return ModuleDefinition.of(module -> {
            module.id(ID).version("1.2.0").requiresHost("^0.1").displayName("Maps");
            module.document(MAP).data(new DataVersion(1), TestBootstraps.schemas(MAP.typeReference(), 1))
                    .initial(Level::empty);
            declaration.accept(module);
        });
    }

    /**
     * Returns the warnings of a declaration whose module loads.
     *
     * @param declaration the rest of the declaration
     * @return the warnings of its release notes
     */
    @NotNull
    private static List<String> warnings(@NotNull final Consumer<ModuleSpec> declaration) {
        return definition(declaration).releaseNotes().warnings();
    }
}
