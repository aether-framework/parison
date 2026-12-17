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
package de.splatgames.parison.translation.action;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRun;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.OwnedRows;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests texts a module keeps in more than one language: the source comes from the table's source language, the others
 * become translations in the languages the table has, an existing row is never lost to such a request, and only who
 * may change the table writes the translations of a row that is already there.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedTextLanguagesTest {

    /**
     * The module that owns the texts.
     */
    @NotNull
    private static final ModuleId OWNER = ModuleId.of("test.stage");

    /**
     * The document that owns the texts.
     */
    @NotNull
    private static final DocumentRef SCENE = DocumentRef.of("019a0000-0000-7000-8000-0000000000aa");

    /**
     * The id of the table in the fixtures.
     */
    @NotNull
    private static final String TABLE = "019a0000-0000-7000-8000-0000000000bb";

    /**
     * The slot of the text.
     */
    @NotNull
    private static final String SLOT = "step.s1.text";

    /**
     * Another slot of the same document, whose row makes a table the module's own.
     */
    @NotNull
    private static final String OTHER = "step.s0.text";

    /**
     * The text in three languages.
     */
    @NotNull
    private static final Map<String, String> HELLO = Map.of("en", "Hello", "de", "Hallo", "ja", "こんにちは");

    /**
     * Creates the test class.
     */
    OwnedTextLanguagesTest() {
        // Nothing to initialize.
    }

    /**
     * The first text of a module makes its table with the languages the text is in, the English one as the source.
     */
    @Test
    @DisplayName("a table the request makes starts with the languages of its texts")
    void newTable() {
        final ActionRunResult<OwnedTextResult> result = run(ensure(HELLO));

        result.applied().assertStored();
        final TranslationTable table = result.applied().document(TranslationModule.TABLE,
                result.applied().created().getFirst());
        assertThat(table.locales()).containsExactlyInAnyOrder("en", "de", "ja");
        final TranslationTable.Entry row = table.entries().getFirst();
        assertThat(row.texts().get("en").text()).isEqualTo("Hello");
        assertThat(row.texts().get("de").text()).isEqualTo("Hallo");
        assertThat(row.texts().get("ja").text()).isEqualTo("こんにちは");
        assertThat(row.texts().get("de").basis()).contains(TextHash.of("Hello"));
        assertThat(row.texts().get("de").draft()).isFalse();
        assertThat(result.requireOutput().string(SLOT).orElseThrow().text()).isEqualTo("Hello");
    }

    /**
     * A table in German takes the German text as the source, matches its regional English, and leaves Japanese out,
     * since it has no column for it.
     */
    @Test
    @DisplayName("an existing table takes its source language as source and only the languages it has")
    void existingTable() {
        final TranslationTable table = withRow(new TranslationTable("de-DE", List.of("de-DE", "en"), List.of()),
                OTHER, Map.of("de-DE", "Da"));

        final ActionRunResult<OwnedTextResult> result = run(ensure(HELLO), table);

        result.applied().assertStored();
        final TranslationTable stored = result.applied().document(TranslationModule.TABLE, TABLE);
        assertThat(stored.locales()).containsExactly("de-DE", "en");
        final TranslationTable.Entry row = stored.entries().getLast();
        assertThat(row.texts()).containsOnlyKeys("de-DE", "en");
        assertThat(row.texts().get("de-DE").text()).isEqualTo("Hallo");
        assertThat(row.texts().get("en").text()).isEqualTo("Hello");
        assertThat(row.texts().get("en").basis()).contains(TextHash.of("Hallo"));
    }

    /**
     * Ensuring a row that is there changes none of its texts, whatever languages the request brings.
     */
    @Test
    @DisplayName("ensuring an existing row keeps every text it has")
    void ensureKeeps() {
        final TranslationTable table = withRow(Map.of("en", "Hi", "de", "Servus"));

        final ActionRunResult<OwnedTextResult> result = run(ensure(HELLO), table);

        assertThat(result.edits()).isEmpty();
        assertThat(result.requireOutput().string(SLOT).orElseThrow().text()).isEqualTo("Hi");
    }

    /**
     * A write in more languages over an existing row writes the source and the translations for who may change the
     * table.
     */
    @Test
    @DisplayName("a write in more languages writes the translations for who may change the table")
    void writeTranslates() {
        final TranslationTable table = withRow(Map.of("en", "Hi", "de", "Servus", "ja", "やあ"));

        final ActionRunResult<OwnedTextResult> result = run(write(HELLO), table);

        result.applied().assertStored();
        final TranslationTable.Entry row = result.applied().document(TranslationModule.TABLE, TABLE).entries()
                .getFirst();
        assertThat(row.texts().get("en").text()).isEqualTo("Hello");
        assertThat(row.texts().get("de").text()).isEqualTo("Hallo");
        assertThat(row.texts().get("ja").basis()).contains(TextHash.of("Hello"));
    }

    /**
     * Who may change the scene but not the table stores nothing of a write in more languages, and is told the text.
     */
    @Test
    @DisplayName("a write in more languages without the right to translate stores nothing")
    void writeRefused() {
        final TranslationTable table = withRow(Map.of("en", "Hi", "de", "Servus"));

        final ActionRunResult<OwnedTextResult> result = tester(table)
                .rights(DocumentRef.of(TABLE), DocumentRights.read(TranslationModule.ID))
                .run(write(HELLO));

        assertThat(result.failed()).isTrue();
        assertThat(result.edits()).isEmpty();
        assertThat(result.failure()).contains("\"Hello\"").doesNotContain(SLOT);
    }

    /**
     * A row a write adds is the owner's with all it holds, so it needs no right to translate.
     */
    @Test
    @DisplayName("a row a write adds carries its translations without the right to translate")
    void writeAdds() {
        final TranslationTable table = withRow(new TranslationTable("en", List.of("en", "de"), List.of()), OTHER,
                Map.of("en", "There"));

        final ActionRunResult<OwnedTextResult> result = tester(table)
                .rights(DocumentRef.of(TABLE), DocumentRights.read(TranslationModule.ID))
                .run(OwnedText.write(SCENE, OWNER, "scene.pier", List.of(slot(HELLO))));

        result.applied().assertStored();
        final TranslationTable.Entry row = result.applied().document(TranslationModule.TABLE, TABLE).entries()
                .getLast();
        assertThat(row.texts().get("de").text()).isEqualTo("Hallo");
    }

    /**
     * Seeds for {@link #neverLoses(long)}.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 401).toArray());
    }

    /**
     * Whatever a row holds and whatever languages a write brings, a text in a language the request does not bring is
     * kept, and a language the table has gets exactly the request's text.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @MethodSource("seeds")
    @DisplayName("a write in more languages never loses a text in a language it does not bring")
    void neverLoses(final long seed) {
        final Random random = new Random(seed);
        final List<String> all = List.of("en", "de", "ja", "fr", "es");
        final List<String> locales = new ArrayList<>(all.subList(0, 1 + random.nextInt(all.size())));
        final Map<String, String> held = new LinkedHashMap<>();
        locales.forEach(locale -> {
            if (locale.equals("en") || random.nextBoolean()) {
                held.put(locale, "old " + locale + " " + random.nextInt(3));
            }
        });
        final Map<String, String> brought = new LinkedHashMap<>();
        all.forEach(locale -> {
            if (random.nextInt(3) == 0) {
                brought.put(locale, "new " + locale + " " + random.nextInt(3));
            }
        });
        final TranslationTable table = new TranslationTable("en", locales, List.of());
        final TranslationTable before = withRow(table, SLOT, held);

        final ActionRunResult<OwnedTextResult> result = run(new OwnedText(OwnedText.Operation.WRITE, SCENE.id(),
                OWNER.value(), List.of(new OwnedText.Slot(SLOT, Optional.of("typed"), Optional.empty())
                .inLanguages(brought)), Optional.empty(), Optional.empty()), before);

        result.applied().assertStored();
        final TranslationTable.Entry row = result.applied().document(TranslationModule.TABLE, TABLE).entries()
                .getFirst();
        assertThat(row.texts().get("en").text()).as("seed %d", seed).isEqualTo(brought.getOrDefault("en", "typed"));
        for (final String locale : locales) {
            if (locale.equals("en")) {
                continue;
            }
            final String expected = brought.containsKey(locale) ? brought.get(locale) : held.get(locale);
            final TranslationTable.Text text = row.texts().get(locale);
            assertThat(text == null ? null : text.text()).as("seed %d, %s", seed, locale).isEqualTo(expected);
        }
        assertThat(row.texts().keySet()).as("seed %d", seed).isSubsetOf(locales);
    }

    /**
     * Makes a slot in languages.
     *
     * @param texts the texts by language
     * @return the slot
     */
    @NotNull
    private static OwnedText.Slot slot(@NotNull final Map<String, String> texts) {
        return new OwnedText.Slot(SLOT, Optional.of(texts.getOrDefault("en", "")), Optional.empty())
                .inLanguages(texts);
    }

    /**
     * Makes an ensure request in languages.
     *
     * @param texts the texts by language
     * @return the request
     */
    @NotNull
    private static OwnedText ensure(@NotNull final Map<String, String> texts) {
        return OwnedText.ensure(SCENE, OWNER, "scene.pier", null, List.of(slot(texts)));
    }

    /**
     * Makes a write request in languages for a row that is there.
     *
     * @param texts the texts by language
     * @return the request
     */
    @NotNull
    private static OwnedText write(@NotNull final Map<String, String> texts) {
        return new OwnedText(OwnedText.Operation.WRITE, SCENE.id(), OWNER.value(), List.of(slot(texts)),
                Optional.empty(), Optional.empty());
    }

    /**
     * Makes a table in English, German and Japanese with the slot's row.
     *
     * @param texts the row's texts by locale
     * @return the table
     */
    @NotNull
    private static TranslationTable withRow(@NotNull final Map<String, String> texts) {
        return withRow(new TranslationTable("en", List.of("en", "de", "ja"), List.of()), SLOT, texts);
    }

    /**
     * Adds the row of a slot to a table.
     *
     * @param table the table
     * @param slot  the slot
     * @param texts the row's texts by locale, the source among them
     * @return the table
     */
    @NotNull
    private static TranslationTable withRow(@NotNull final TranslationTable table,
                                            @NotNull final String slot,
                                            @NotNull final Map<String, String> texts) {
        final TranslationTable.Entry row = OwnedRows.newRow(table, OwnerRef.of(SCENE.id(), slot, OWNER),
                "scene." + slot,
                Optional.of(texts.get(table.sourceLocale())));
        final Map<String, TranslationTable.Text> all = new LinkedHashMap<>(row.texts());
        texts.forEach((locale, text) -> {
            if (!locale.equals(table.sourceLocale())) {
                all.put(locale, TranslationTable.Text.of(text));
            }
        });
        return table.withEntries(List.of(row.withTexts(all)));
    }

    /**
     * Starts a run over a table.
     *
     * @param table the table
     * @return the run
     */
    @NotNull
    private static ActionRun<OwnedText, OwnedTextResult> tester(
            @NotNull final TranslationTable table) {
        return ModuleTester.of(TranslationModule.class).action(OwnedText.ACTION).calledBy(OWNER)
                .documents(new ProjectDocument<>(TranslationModule.TABLE, TABLE, "Stage", table));
    }

    /**
     * Runs a request in a project without a table.
     *
     * @param request the request
     * @return the result
     */
    @NotNull
    private static ActionRunResult<OwnedTextResult> run(@NotNull final OwnedText request) {
        return ModuleTester.of(TranslationModule.class).action(OwnedText.ACTION).calledBy(OWNER).run(request);
    }

    /**
     * Runs a request over a table.
     *
     * @param request the request
     * @param table   the table
     * @return the result
     */
    @NotNull
    private static ActionRunResult<OwnedTextResult> run(@NotNull final OwnedText request,
                                                        @NotNull final TranslationTable table) {
        return tester(table).run(request);
    }
}
