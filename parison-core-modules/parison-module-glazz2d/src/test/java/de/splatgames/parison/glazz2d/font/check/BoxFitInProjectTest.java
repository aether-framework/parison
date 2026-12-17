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

import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.glazz2d.font.TestFonts;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.CheckRun;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the dialog box check as Parison runs it: contributed by the Glazz2D module to the Characters module, which
 * runs it on its characters with the project's files and the Translation module's strings.
 *
 * @author Erik Pförtner
 * @since 0.3.0
 */
final class BoxFitInProjectTest {

    /**
     * The Characters module's id.
     */
    private static final ModuleId CHARACTERS = ModuleId.of("core.npc");

    /**
     * The stable id of Mira's name.
     */
    private static final String NAME = StableIds.next();

    /**
     * The stable id of Mira's description.
     */
    private static final String ABOUT = StableIds.next();

    /**
     * Mira, whose name and description are strings of the table {@code texts}.
     */
    private static final ProjectDocument<CharacterContent> MIRA = new ProjectDocument<>(NpcApi.CHARACTER, "mira",
            "Mira", new CharacterContent("mira", List.of(), Optional.empty(), new CharacterValues(
            Optional.of(StringRef.of("texts", NAME)), Optional.of(StringRef.of("texts", ABOUT)),
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), Optional.empty()), List.of(), Map.of(), OptionalInt.empty()));

    /**
     * Creates the test.
     */
    BoxFitInProjectTest() {
        // Nothing to set up.
    }

    @Test
    @DisplayName("a Japanese description too long for the box is reported on the character, the English one is not")
    void reportsThroughTheCharactersModule() {
        final List<Problem> problems = run(Map.of("en", "Bakes bread at dawn.", "ja", "あ".repeat(130)), true);

        assertThat(problems).filteredOn(BoxFitInProjectTest::boxFit).containsExactly(
                Problem.warning(BoxFitCheck.OVERFLOW, Place.of(MIRA,
                        DocumentPath.ROOT.property("values").property("description")),
                        "ja: Mira's description needs 4 lines, the box holds 3")
                        .translated("de", "ja: die Beschreibung von Mira braucht 4 Zeilen, die Textbox fasst 3")
                        .translated("ja", "ja：Miraの説明は 4 行必要ですが、テキストボックスには 3 行しか入りません"));
    }

    @Test
    @DisplayName("without the dialog box settings among the files nothing is reported")
    void quietWithoutSettings() {
        final List<Problem> problems = run(Map.of("ja", "あ".repeat(130)), false);

        assertThat(problems).noneMatch(BoxFitInProjectTest::boxFit);
    }

    /**
     * Tells whether a problem is one of the dialog box check's.
     *
     * @param problem the problem
     * @return whether its code is one of the check's
     */
    private static boolean boxFit(@NotNull final Problem problem) {
        return List.of(BoxFitCheck.OVERFLOW, BoxFitCheck.GLYPHS, BoxFitCheck.UNREADABLE).contains(problem.code());
    }

    /**
     * Runs the Characters module's checks on Mira, with the Glazz2D module's contributions.
     *
     * @param description Mira's description by language
     * @param settings    whether the project holds the UI settings
     * @return the problems
     */
    @NotNull
    private static List<Problem> run(@NotNull final Map<String, String> description, final boolean settings) {
        final IntegrationOutcome outcome = ModuleTester.of(Glazz2dModule.class).integrate(new ModulePresence(
                CHARACTERS, SemanticVersion.parse("0.1.0"), "Characters", List.of(NpcApi.ASPECTS, NpcApi.CHECKS)));
        assertThat(outcome.failure()).isEmpty();
        CheckRun run = ModuleTester.of(NpcModule.class).checks().documents(MIRA)
                .extensions(Extensions.from(outcome.contributions()))
                .services(new StringsOnly(Map.of(NAME, Map.of("en", "Mira", "ja", "ミラ"), ABOUT,
                        description)))
                .file("ui/font.fnt", TestFonts.starelyBytes())
                .file("ui/font_ja.fnt", japanese());
        if (settings) {
            run = run.file("UI/ui.json", TestFonts.resource("starely-ui.json"));
        }
        return run.problems();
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
     * Services that offer only the Translation module's strings, holding the texts of the table {@code texts}.
     *
     * @param texts the texts of each entry by language
     */
    private record StringsOnly(@NotNull Map<String, Map<String, String>> texts) implements Services,
            TranslationStrings {

        /**
         * Finds the strings service.
         *
         * @param ref   the service
         * @param range the version range
         * @param <S>   the service's type
         * @return this for the strings service, else empty
         */
        @NotNull
        @Override
        public <S> Optional<S> find(@NotNull final ServiceRef<S> ref, @NotNull final String range) {
            return ref.equals(TranslationApi.STRINGS) ? Optional.of(ref.type().cast(this)) : Optional.empty();
        }

        /**
         * Finds no string by key.
         *
         * @param key the key
         * @return nothing
         */
        @NotNull
        @Override
        public List<StringInfo> find(@NotNull final String key) {
            return List.of();
        }

        /**
         * Finds no string's facts.
         *
         * @param table the table
         * @param entry the entry
         * @return nothing
         */
        @NotNull
        @Override
        public Optional<StringInfo> string(@NotNull final String table, @NotNull final String entry) {
            return Optional.empty();
        }

        /**
         * Finds no payload.
         *
         * @param table the table
         * @param entry the entry
         * @param type  the payload's type
         * @return nothing
         */
        @NotNull
        @Override
        public Optional<ContributedPayload> payload(@NotNull final String table,
                                                    @NotNull final String entry,
                                                    @NotNull final PayloadType type) {
            return Optional.empty();
        }

        /**
         * Returns an entry's texts.
         *
         * @param table the table
         * @param entry the entry
         * @return the texts by language, empty for another table
         */
        @NotNull
        @Override
        public Map<String, String> texts(@NotNull final String table, @NotNull final String entry) {
            return "texts".equals(table) ? this.texts.getOrDefault(entry, Map.of()) : Map.of();
        }
    }
}
