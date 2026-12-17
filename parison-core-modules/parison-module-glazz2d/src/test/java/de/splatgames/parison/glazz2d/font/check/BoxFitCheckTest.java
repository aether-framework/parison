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

package de.splatgames.parison.glazz2d.font.check;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.glazz2d.font.TestFonts;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.Severity;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link BoxFitCheck}: a text that overflows the dialog box is reported once per language, on the text, in
 * the words a person reads; texts that fit and projects without UI settings stay quiet; and a font file that cannot
 * be read gives one readable problem while the other languages are still checked.
 *
 * @author Erik Pförtner
 */
final class BoxFitCheckTest {

    /**
     * Mira.
     */
    private static final ProjectDocument<CharacterContent> MIRA = new ProjectDocument<>(NpcApi.CHARACTER, "mira",
            "Mira", new CharacterContent("mira", List.of(), Optional.empty(), CharacterValues.INHERIT_ALL, List.of(),
            Map.of(), OptionalInt.empty()));

    /**
     * Creates the test.
     */
    BoxFitCheckTest() {
        // Nothing to set up.
    }

    /**
     * The Japanese description needs 4 lines of a box that shows 3: one problem, on the description, in the words
     * of the scenario; the English texts fit and say nothing.
     */
    @Test
    void reportsAnOverflowOncePerLanguage() {
        final Sources sources = starely();
        sources.files.put("ui/font_ja.fnt", japanese());
        sources.texts.put("name", Map.of("en", "Mira", "ja", "ミラ"));
        sources.texts.put("description", Map.of("en", "Bakes bread at dawn.", "ja", "あ".repeat(130)));

        final List<Problem> problems = check(sources);

        assertThat(problems).containsExactly(Problem.warning(BoxFitCheck.OVERFLOW,
                Place.of(MIRA, DocumentPath.ROOT.property("values").property("description")),
                "ja: Mira's description needs 4 lines, the box holds 3")
                .translated("de", "ja: die Beschreibung von Mira braucht 4 Zeilen, die Textbox fasst 3")
                .translated("ja", "ja：Miraの説明は 4 行必要ですが、テキストボックスには 3 行しか入りません"));
        assertThat(problems.getFirst().severity()).isEqualTo(Severity.WARNING);
    }

    /**
     * Two languages overflowing give two problems, one each; the same text checked again gives the same problems.
     */
    @Test
    void reportsEachLanguageOnce() {
        final Sources sources = starely();
        sources.files.put("ui/font_ja.fnt", japanese());
        final String longEnglish = "Mira bakes bread at dawn and sells it at the market. ".repeat(6);
        sources.texts.put("description", Map.of("en", longEnglish, "ja", "あ".repeat(200)));

        final List<Problem> first = check(sources);
        final List<Problem> second = check(sources);

        assertThat(first).hasSize(2).allSatisfy(problem -> assertThat(problem.code())
                .isEqualTo(BoxFitCheck.OVERFLOW));
        assertThat(first).extracting(Problem::message).anySatisfy(message -> assertThat(message)
                .startsWith("en: Mira's description needs")).anySatisfy(message -> assertThat(message)
                .isEqualTo("ja: Mira's description needs 5 lines, the box holds 3"));
        assertThat(first).extracting(problem -> problem.text("de")).contains(
                "ja: die Beschreibung von Mira braucht 5 Zeilen, die Textbox fasst 3");
        assertThat(first).extracting(problem -> problem.text("ja")).contains(
                "ja：Miraの説明は 5 行必要ですが、テキストボックスには 3 行しか入りません");
        assertThat(second).isEqualTo(first);
    }

    /**
     * A project without UI settings is no Glazz2D game yet: nothing is reported.
     */
    @Test
    void staysQuietWithoutSettings() {
        final Sources sources = new Sources();
        sources.texts.put("description", Map.of("en", "x".repeat(2000)));

        assertThat(check(sources)).isEmpty();
    }

    /**
     * A garbled Japanese font gives one readable problem, and the English text is still checked.
     */
    @Test
    void reportsAnUnreadableFontOnce() {
        final Sources sources = starely();
        sources.files.put("ui/font_ja.fnt", "char id=12354 xadvance=oops\n".getBytes(StandardCharsets.UTF_8));
        sources.texts.put("name", Map.of("en", "Mira", "ja", "ミラ"));
        sources.texts.put("description", Map.of("en", "Bakes bread. ".repeat(60), "ja", "あ"));

        final List<Problem> problems = check(sources);

        assertThat(problems).extracting(Problem::code).containsExactlyInAnyOrder(BoxFitCheck.UNREADABLE,
                BoxFitCheck.OVERFLOW);
        assertThat(problems).extracting(Problem::message).anySatisfy(message -> assertThat(message)
                .startsWith("ja: ui/font_ja.fnt, line 1: xadvance").doesNotContain("Exception"));
        assertThat(problems).extracting(problem -> problem.text("de")).anySatisfy(message -> assertThat(message)
                .startsWith("ja: Die Schrift ist nicht lesbar: ui/font_ja.fnt, line 1: xadvance"));
    }

    /**
     * Characters the font cannot draw are named once per language.
     */
    @Test
    void namesMissingGlyphs() {
        final Sources sources = starely();
        sources.texts.put("name", Map.of("en", "Mira ★", "de", "Mira ★★"));

        final List<Problem> problems = check(sources);

        assertThat(problems).extracting(Problem::message).containsExactly(
                "de: the font has no glyph for ★ in Mira's name", "en: the font has no glyph for ★ in Mira's name");
        assertThat(problems).extracting(problem -> problem.text("de-CH")).containsExactly(
                "de: Der Schrift fehlen Zeichen für ★ im Namen von Mira",
                "en: Der Schrift fehlen Zeichen für ★ im Namen von Mira");
        assertThat(problems).extracting(problem -> problem.text("ja")).containsExactly(
                "de：Miraの名前にある ★ のグリフがフォントにありません",
                "en：Miraの名前にある ★ のグリフがフォントにありません");
    }

    /**
     * Runs the check on Mira.
     *
     * @param sources the sources
     * @return the problems
     */
    @NotNull
    private static List<Problem> check(@NotNull final Sources sources) {
        final List<Problem> problems = new ArrayList<>();
        new BoxFitCheck(sources).check(MIRA, new Context(problems));
        return problems;
    }

    /**
     * Makes sources with the pixel font and its UI settings.
     *
     * @return the sources
     */
    @NotNull
    private static Sources starely() {
        final Sources sources = new Sources();
        sources.files.put("ui/ui.json", TestFonts.resource("starely-ui.json"));
        sources.files.put("ui/font.fnt", TestFonts.starelyBytes());
        return sources;
    }

    /**
     * Makes a Japanese font whose glyphs are 11 pixels wide, so 40 fit the 444 pixel box.
     *
     * @return the font file
     */
    @NotNull
    private static byte[] japanese() {
        final StringBuilder file = new StringBuilder("""
                info face="Test JA" size=11 spacing=0,0
                common lineHeight=13 base=10
                """);
        "あミラ。".codePoints().forEach(code -> file.append("char id=").append(code).append(" xadvance=11\n"));
        return file.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Sources held in maps.
     */
    private static final class Sources implements BoxFitSources {

        /**
         * The files by path.
         */
        @NotNull
        private final Map<String, byte[]> files = new HashMap<>();

        /**
         * The texts by text, by language.
         */
        @NotNull
        private final Map<String, Map<String, String>> texts = new HashMap<>();

        /**
         * Creates empty sources.
         */
        Sources() {
        }

        /**
         * Reads a file.
         *
         * @param path the path
         * @return its bytes, if held
         */
        @NotNull
        @Override
        public Optional<byte[]> file(@NotNull final String path) {
            return Optional.ofNullable(this.files.get(path));
        }

        /**
         * Returns a text by language.
         *
         * @param character the character
         * @param text      the text
         * @return the text by language
         */
        @NotNull
        @Override
        public Map<String, String> texts(@NotNull final ProjectDocument<CharacterContent> character,
                                         @NotNull final String text) {
            return this.texts.getOrDefault(text, Map.of());
        }
    }

    /**
     * A check context that collects the problems.
     *
     * @param problems receives the problems
     */
    private record Context(@NotNull List<Problem> problems) implements CheckContext {

        /**
         * Names the project.
         *
         * @return {@code project}
         */
        @NotNull
        @Override
        public String project() {
            return "project";
        }

        /**
         * Returns the project's documents.
         *
         * @return Mira alone
         */
        @NotNull
        @Override
        public ProjectDocuments documents() {
            return ProjectDocuments.of(List.of(MIRA));
        }

        /**
         * Returns no services.
         *
         * @return none
         */
        @NotNull
        @Override
        public Services services() {
            return Services.none();
        }

        /**
         * Collects a problem.
         *
         * @param problem the problem
         */
        @Override
        public void report(@NotNull final Problem problem) {
            this.problems.add(problem);
        }
    }
}
