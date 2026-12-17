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

package de.splatgames.parison.module.api.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.media.Clip;
import de.splatgames.parison.module.api.media.Screenshot;
import de.splatgames.parison.module.api.release.ChangeKind;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link ModuleTester#releases()} and {@link ReleaseCheck} against screenshot files on the test class path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class ModuleTesterReleasesTest {

    @Test
    @DisplayName("checks the releases and every screenshot variant, and answers what a person would read")
    void checksTheReleases() {
        final ReleaseCheck check = ModuleTester.of(Fine.class).releases();

        assertThat(check.releases()).extracting(release -> release.version().toString())
                .containsExactly("1.0.0", "0.9.1");
        assertThat(check.release("0.9.1").patch()).isTrue();
        assertThat(check.screenshots().get("tester-fine")).extracting(Screenshot::entry).containsExactly(
                "META-INF/parison/screenshots/tester-fine.png", "META-INF/parison/screenshots/tester-fine.dark.png");
        assertThat(check.untranslated()).containsExactly("The release 0.9.1: entry quiet has no translation for "
                + "de; people in these languages read the owner's own text");
        assertThat(check.concerning("write")).extracting(ReleaseEntry::id).containsExactly("lines", "everyone",
                "quiet");
        assertThat(check.concerning("check")).extracting(ReleaseEntry::id).containsExactly("everyone", "quiet");
        assertThat(check.concerning()).extracting(ReleaseEntry::id).containsExactly("everyone");
        assertThat(check).hasToString("ReleaseCheck[" + Fine.class.getName() + ", 2 releases]");
    }

    @Test
    @DisplayName("names an unknown release and an unknown activity")
    void namesWhatIsMissing() {
        final ReleaseCheck check = ModuleTester.of(Fine.class).releases();

        assertThatThrownBy(() -> check.release("2.0.0")).isInstanceOf(AssertionError.class)
                .hasMessage("The module " + Fine.class.getName() + " declares no release 2.0.0; it declares [1.0.0, "
                        + "0.9.1]");
        assertThatThrownBy(() -> check.concerning("fly")).isInstanceOf(AssertionError.class)
                .hasMessage("The module " + Fine.class.getName() + " declares no activity fly");
    }

    @Test
    @DisplayName("the strict translation check lists every text that lacks a language")
    void checksTranslationsStrictly() {
        final ReleaseCheck check = ModuleTester.of(Fine.class).releases();

        assertThat(check.assertTranslated()).isSameAs(check);
        assertThatThrownBy(() -> check.assertTranslated("de", "ja")).isInstanceOf(AssertionError.class)
                .hasMessage("The release notes of " + Fine.class.getName() + " are not translated completely:\n"
                        + "- release 1.0.0, highlight lines, title has no ja\n"
                        + "- release 1.0.0, highlight lines, text has no ja\n"
                        + "- release 1.0.0, entry everyone, text has no ja\n"
                        + "- release 0.9.1, entry quiet, text has no de, ja\n"
                        + "- screenshot tester-fine, alternative text has no ja");
    }

    @Test
    @DisplayName("fails on a release the server would leave out and on a screenshot file it would refuse")
    void failsWhereTheServerWarns() {
        assertThatThrownBy(() -> ModuleTester.of(Broken.class).releases()).isInstanceOf(AssertionError.class)
                .hasMessage("The releases of " + Broken.class.getName() + " have problems:\n"
                        + "- The release 2.0.0 is left out: it is above the version 1.0.0 of its owner; a release is "
                        + "declared in the version it comes out in\n"
                        + "- The screenshot META-INF/parison/screenshots/tester-broken.png is neither a PNG nor a "
                        + "WebP file; save it in one of these formats\n"
                        + "- The screenshot tester-missing has no file for its variant light; put "
                        + "META-INF/parison/screenshots/tester-missing.png or "
                        + "META-INF/parison/screenshots/tester-missing.webp into the jar");
    }

    @Test
    @DisplayName("checks clips and frames like screenshots, and names a release with highlights but no headline")
    void checksTheStory() {
        final ReleaseCheck check = ModuleTester.of(Storied.class).releases();

        assertThat(check.clips().get("tester-clip")).extracting(Clip::entry)
                .containsExactly("META-INF/parison/clips/tester-clip.webm");
        assertThat(check.clips().get("tester-clip").getFirst().durationMillis()).isEqualTo(4000);
        assertThat(check.release("1.0.0").features()).extracting(ReleaseEntry::id).containsExactly("steps", "water");
        assertThat(check.warnings()).containsExactly("The release 2.0.0 has highlights but no headline; declare one "
                + "with headline(...) so the changelog says what it is about");
        assertThatThrownBy(() -> check.assertTranslated("de")).isInstanceOf(AssertionError.class)
                .hasMessage("The release notes of " + Storied.class.getName() + " are not translated completely:\n"
                        + "- release 2.0.0, highlight big, title has no de\n"
                        + "- release 2.0.0, highlight big, text has no de\n"
                        + "- release 1.0.0, headline has no de\n"
                        + "- release 1.0.0, lead has no de\n"
                        + "- release 1.0.0, feature steps, title has no de\n"
                        + "- release 1.0.0, feature steps, text has no de\n"
                        + "- release 1.0.0, feature water, title has no de\n"
                        + "- release 1.0.0, feature water, text has no de\n"
                        + "- screenshot tester-fine, alternative text has no de\n"
                        + "- screenshot tester-step, alternative text has no de\n"
                        + "- clip tester-clip, alternative text has no de\n"
                        + "- clip tester-clip, transcript has no de\n"
                        + "- frames steps, caption of tester-fine has no de\n"
                        + "- frames steps, caption of tester-step has no de\n"
                        + "- area painting, name has no de");
    }

    @Test
    @DisplayName("fails on a clip without files and on frames whose screenshot the server refuses")
    void failsOnBrokenMedia() {
        assertThatThrownBy(() -> ModuleTester.of(BrokenStory.class).releases()).isInstanceOf(AssertionError.class)
                .hasMessage("The releases of " + BrokenStory.class.getName() + " have problems:\n"
                        + "- The screenshot META-INF/parison/screenshots/tester-broken.png is neither a PNG nor a "
                        + "WebP file; save it in one of these formats\n"
                        + "- The clip tester-gone has no file for its variant light; put "
                        + "META-INF/parison/clips/tester-gone.webm or META-INF/parison/clips/tester-gone.mp4 into the "
                        + "jar\n"
                        + "- The frames steps show the screenshot tester-broken, whose files fail their check; the "
                        + "server leaves the frames out");
    }

    /**
     * A module whose releases and screenshot pass.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Fine implements ParisonModule {

        /**
         * Creates the module.
         */
        public Fine() {
        }

        /**
         * Declares the module with two activities, a screenshot and two releases.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ModuleId.of("acme.tester")).version("1.0.0").requiresHost("^0.1").displayName("Tester")
                    .displayName("de", "Prüfer");
            module.activity("write").displayName("Write");
            module.activity("check").displayName("Check");
            module.screenshot("tester-fine").alt("Three lines of text").alt("de", "Drei Zeilen Text").dark();
            module.release("1.0.0")
                    .highlight("lines").title("Lines").title("de", "Zeilen").text("Write lines.")
                    .text("de", "Schreibe Zeilen.").screenshot("tester-fine").forActivities("write").and()
                    .entry(ChangeKind.CHANGED, "everyone").text("Renamed.").text("de", "Umbenannt.").forEveryone();
            module.release("0.9.1").entry(ChangeKind.FIXED, "quiet").text("Fixed.").forActivities("write", "check");
        }
    }

    /**
     * A module that tells a release as a story, with a clip and frames whose files pass.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Storied implements ParisonModule {

        /**
         * Creates the module.
         */
        public Storied() {
        }

        /**
         * Declares the module with an area, two screenshots, frames, a clip and two releases.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ModuleId.of("acme.storied")).version("2.0.0").requiresHost("^0.1").displayName("Storied")
                    .displayName("de", "Erzählt");
            module.area("painting").name("Painting");
            module.screenshot("tester-fine").alt("Three lines of text");
            module.screenshot("tester-step").alt("The same lines, one marked");
            module.frames("steps").frame("tester-fine").caption("Write the lines").and()
                    .frame("tester-step").caption("Mark one").and();
            module.clip("tester-clip").alt("Water that moves").transcript("The pointer adds frames and presses Play.");
            module.release("2.0.0").highlight("big").title("Big").text("Something big.");
            module.release("1.0.0").headline("Lines, told as a story").lead("Lines can be written and marked.")
                    .feature(ChangeKind.NEW, "steps").title("Mark a line").text("Write lines and mark one.")
                    .frames("steps").in("painting").and()
                    .feature(ChangeKind.IMPROVED, "water").title("Water").text("Water moves.").clip("tester-clip")
                    .wide();
        }
    }

    /**
     * A module whose clip has no files and whose frames show a screenshot the server refuses.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class BrokenStory implements ParisonModule {

        /**
         * Creates the module.
         */
        public BrokenStory() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ModuleId.of("acme.storied")).version("1.0.0").requiresHost("^0.1").displayName("Storied");
            module.screenshot("tester-fine").alt("Three lines of text");
            module.screenshot("tester-broken").alt("Nothing to see");
            module.frames("steps").frame("tester-fine").caption("Write").and().frame("tester-broken").caption("Mark")
                    .and();
            module.clip("tester-gone").alt("A clip without files").transcript("Nothing happens.");
            module.release("1.0.0").feature(ChangeKind.NEW, "steps").title("Steps").text("Steps.").frames("steps");
        }
    }

    /**
     * A module with a release from the future, a screenshot file that is no picture and one without a file.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Broken implements ParisonModule {

        /**
         * Creates the module.
         */
        public Broken() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ModuleId.of("acme.broken")).version("1.0.0").requiresHost("^0.1").displayName("Broken");
            module.screenshot("tester-broken").alt("Nothing");
            module.screenshot("tester-missing").alt("Nothing");
            module.release("2.0.0").entry(ChangeKind.FIXED, "a").text("A.");
        }
    }
}
