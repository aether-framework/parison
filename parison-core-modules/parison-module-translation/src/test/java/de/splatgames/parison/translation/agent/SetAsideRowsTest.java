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

package de.splatgames.parison.translation.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.translation.AsideRows;
import de.splatgames.parison.translation.Fixtures;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.StringStatus;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import de.splatgames.parison.translation.api.agent.AddStrings;
import de.splatgames.parison.translation.api.agent.AddTranslations;
import de.splatgames.parison.translation.api.agent.ChangeTranslations;
import de.splatgames.parison.translation.api.agent.FindStrings;
import de.splatgames.parison.translation.api.agent.FoundStrings;
import de.splatgames.parison.translation.api.agent.LanguageArguments;
import de.splatgames.parison.translation.api.agent.ReviewTranslations;
import de.splatgames.parison.translation.api.agent.TranslationAgents;
import de.splatgames.parison.translation.format.CsvFormat;
import de.splatgames.parison.translation.format.YamlFormat;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests that a row set aside, because its document is in the trash, reaches no game, count, list or agent, and that no
 * way of bringing a file in loses it.
 *
 * <p>The seeded tests compare every reader on a random table with the same reader on that table after its rows set
 * aside were taken out: a reader that leaves them out cannot tell the two apart.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SetAsideRowsTest {

    /**
     * The module under test.
     */
    @NotNull
    private static final ModuleTester TESTER = ModuleTester.of(TranslationModule.class);

    /**
     * The fixture with its row {@code dialog.fire}, which waits for work in Japanese, set aside.
     */
    @NotNull
    private static final TranslationTable FIRE_ASIDE = AsideRows.aside(Fixtures.stateful(), Fixtures.FIRE_ID);

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(60, LongStream.range(1, 801).toArray());
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("exports, counts, the service for modules and the agents' reads cannot tell rows aside from no rows")
    void leavesRowsOut(final long seed) throws ToolFailure {
        final Random random = new Random(seed);
        final TranslationTable table = AsideRows.scattered(random, RandomTables.table(random));
        final TranslationTable without = without(table);
        final DocumentDefinition<TranslationTable> type = TESTER.definition().document(TranslationModule.TABLE)
                .orElseThrow();

        assertThat(new CsvFormat().write(table)).as("csv").isEqualTo(new CsvFormat().write(without));
        assertThat(new YamlFormat().write(table)).as("yaml").isEqualTo(new YamlFormat().write(without));
        assertThat(type.progressOf(table)).as("progress").isEqualTo(type.progressOf(without));
        assertThat(type.workOf(table)).as("work").isEqualTo(type.workOf(without));
        final TranslationStrings strings = strings(table);
        final TranslationStrings expected = strings(without);
        for (final TranslationTable.Entry entry : table.entries()) {
            assertThat(strings.find(entry.key())).isEqualTo(expected.find(entry.key()));
            assertThat(strings.string(TranslationToolsTest.TABLE, entry.id()))
                    .isEqualTo(expected.string(TranslationToolsTest.TABLE, entry.id()));
            assertThat(strings.texts(TranslationToolsTest.TABLE, entry.id()))
                    .isEqualTo(expected.texts(TranslationToolsTest.TABLE, entry.id()));
        }
        final String language = table.locales().getLast();
        assertThat(TESTER.prompt(TranslationAgents.REVIEW_UNTRANSLATED)
                .documents(TranslationToolsTest.document(table))
                .render(new LanguageArguments(language, Optional.empty())))
                .isEqualTo(TESTER.prompt(TranslationAgents.REVIEW_UNTRANSLATED)
                        .documents(TranslationToolsTest.document(without))
                        .render(new LanguageArguments(language, Optional.empty())));
        assertThat(TESTER.resource(TranslationAgents.TABLE_CSV).documents(TranslationToolsTest.document(table))
                .read(Map.of("table", TranslationToolsTest.TABLE)))
                .isEqualTo(TESTER.resource(TranslationAgents.TABLE_CSV)
                        .documents(TranslationToolsTest.document(without))
                        .read(Map.of("table", TranslationToolsTest.TABLE)));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("paging returns every row in use once, also when the row a page ended at goes aside in between")
    void pagesOverRowsAside(final long seed) {
        final Random random = new Random(seed);
        TranslationTable table = AsideRows.scattered(random, RandomTables.table(random));
        final List<String> expected = new ArrayList<>(without(table).entries().stream()
                .map(TranslationTable.Entry::key).toList());
        final List<String> read = new ArrayList<>();
        Optional<String> next = Optional.empty();
        do {
            final FoundStrings page = find(table, List.of(), 1 + random.nextInt(3), next);
            page.strings().forEach(string -> read.add(string.key()));
            next = page.next();
            if (next.isPresent() && random.nextBoolean()) {
                table = AsideRows.aside(table, page.strings().getLast().entry());
            }
        } while (next.isPresent());

        assertThat(read).isEqualTo(expected);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("bringing an export back in changes nothing, so no row aside is lost with its translations")
    void importKeepsRowsAside(final long seed) {
        final Random random = new Random(seed);
        final TranslationTable table = AsideRows.scattered(random, RandomTables.table(random));

        final CsvFormat csv = new CsvFormat();
        assertThat(csv.read(csv.write(table), table).getOrThrow(AssertionError::new).entries())
                .as("csv").containsExactlyElementsOf(table.entries());
        final YamlFormat yaml = new YamlFormat();
        assertThat(yaml.read(yaml.write(table), table).getOrThrow(AssertionError::new).entries())
                .as("yaml").containsExactlyElementsOf(table.entries());
    }

    @Test
    @DisplayName("a file that names the key of a row aside changes that row's text, and the row stays aside")
    void importWritesIntoRowAside() {
        final TranslationTable after = new YamlFormat().read(new YamlFormat().write(Fixtures.stateful()
                .withEntries(Fixtures.stateful().entries().stream().map(entry -> entry.id().equals(Fixtures.FIRE_ID)
                        ? entry.withTexts(Fixtures.texts("en", "Fire!", "de", "Feuer frei", "ja", "火を灯せ")) : entry)
                        .toList())), FIRE_ASIDE).getOrThrow(AssertionError::new);

        final TranslationTable.Entry fire = after.entry("dialog.fire").orElseThrow();
        assertThat(fire.id()).isEqualTo(Fixtures.FIRE_ID);
        assertThat(fire.texts().get("de").text()).isEqualTo("Feuer frei");
        assertThat(fire.owner()).isEqualTo(FIRE_ASIDE.entry("dialog.fire").orElseThrow().owner());
    }

    @Test
    @DisplayName("strings_read finds no row aside, by its state or by its text")
    void readsNoRowAside() {
        assertThat(find(FIRE_ASIDE, List.of(StringStatus.OUTDATED), 50, Optional.empty()).strings()).isEmpty();
        assertThat(TESTER.tool(TranslationAgents.STRINGS_READ).documents(TranslationToolsTest.document(FIRE_ASIDE))
                .call(new FindStrings(Optional.empty(), List.of(), List.of(), Optional.of("fire"), 50,
                        Optional.empty())).requireOutput().strings()).isEmpty();
    }

    @Test
    @DisplayName("the tools write and review no row aside, change nothing, and say that its document is in the trash")
    void refusesWritesToRowsAside() {
        final List<ToolRunResult<?>> refused = List.of(
                TESTER.tool(TranslationAgents.TRANSLATIONS_ADD).documents(TranslationToolsTest.document(FIRE_ASIDE))
                        .call(new AddTranslations(TranslationToolsTest.TABLE, List.of(new AddTranslations.Item(
                                Fixtures.FIRE_ID, "ja", Optional.of("Fire!"), "撃て")), Optional.empty())),
                TESTER.tool(TranslationAgents.TRANSLATIONS_CHANGE).documents(TranslationToolsTest.document(FIRE_ASIDE))
                        .call(new ChangeTranslations(TranslationToolsTest.TABLE, List.of(new ChangeTranslations.Item(
                                Fixtures.FIRE_ID, "ja", Optional.of("火を灯せ"), Optional.of("Fire!"), "撃て")),
                                Optional.empty())),
                TESTER.tool(TranslationAgents.TRANSLATIONS_REVIEW).documents(TranslationToolsTest.document(FIRE_ASIDE))
                        .call(new ReviewTranslations(TranslationToolsTest.TABLE, List.of(new ReviewTranslations.Item(
                                Fixtures.FIRE_ID, "de", "Feuer", ReviewTranslations.Verdict.APPROVE,
                                Optional.of("Fire!"), Optional.empty())))));

        assertThat(refused).allSatisfy(result -> {
            assertThat(result.failure()).contains("dialog.fire").contains("in the trash");
            assertThat(TranslationToolsTest.after(result)).isEqualTo(FIRE_ASIDE);
        });
    }

    @Test
    @DisplayName("strings_add takes no key a row aside keeps, and says why, since strings_read does not show that row")
    void refusesKeysOfRowsAside() {
        final ToolRunResult<?> result = TESTER.tool(TranslationAgents.STRINGS_ADD)
                .documents(TranslationToolsTest.document(FIRE_ASIDE))
                .call(new AddStrings(TranslationToolsTest.TABLE, List.of(new AddStrings.NewString("dialog.fire",
                        "Light it", Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                        Map.of()))));

        assertThat(result.failure()).contains("dialog.fire").contains("in the trash");
        assertThat(TranslationToolsTest.after(result)).isEqualTo(FIRE_ASIDE);
    }

    @Test
    @DisplayName("a row taken back from the trash is read, counted and exported again with its translations")
    void bringsRowsBack() {
        final TranslationTable back = AsideRows.owned(FIRE_ASIDE, Fixtures.FIRE_ID, false);
        final DocumentDefinition<TranslationTable> type = TESTER.definition().document(TranslationModule.TABLE)
                .orElseThrow();

        assertThat(new CsvFormat().write(back)).isEqualTo(new CsvFormat().write(Fixtures.stateful()));
        assertThat(type.workOf(back)).isEqualTo(type.workOf(Fixtures.stateful()))
                .isNotEqualTo(type.workOf(FIRE_ASIDE));
        assertThat(type.progressOf(back)).isEqualTo(type.progressOf(Fixtures.stateful()))
                .isNotEqualTo(type.progressOf(FIRE_ASIDE));
        assertThatThrownBy(() -> strings(FIRE_ASIDE).string(TranslationToolsTest.TABLE, Fixtures.FIRE_ID)
                .orElseThrow()).isInstanceOf(NoSuchElementException.class);
        assertThat(strings(back).texts(TranslationToolsTest.TABLE, Fixtures.FIRE_ID)).containsEntry("ja", "火を灯せ");
    }

    /**
     * Returns a table without its rows set aside, told apart here by the mark itself and not by the code under test.
     *
     * @param table the table
     * @return the table with every other row
     */
    @NotNull
    private static TranslationTable without(@NotNull final TranslationTable table) {
        return table.withEntries(table.entries().stream()
                .filter(entry -> entry.owner().isEmpty() || !entry.owner().get().retired()).toList());
    }

    /**
     * Reads one page of strings of the fixture document.
     *
     * @param table  the table
     * @param states the states asked for
     * @param limit  the page's size
     * @param after  where the page starts
     * @return the page
     */
    @NotNull
    private static FoundStrings find(@NotNull final TranslationTable table,
                                     @NotNull final List<StringStatus> states,
                                     final int limit,
                                     @NotNull final Optional<String> after) {
        return TESTER.tool(TranslationAgents.STRINGS_READ).documents(TranslationToolsTest.document(table))
                .call(new FindStrings(Optional.empty(), List.of(), states, Optional.empty(), limit, after))
                .requireOutput();
    }

    /**
     * Opens Translation's service for other modules on the fixture document.
     *
     * @param table the table
     * @return the service
     */
    @NotNull
    private static TranslationStrings strings(@NotNull final TranslationTable table) {
        final ServiceCall call = ServiceCall.of("project-1", new ServiceCaller("person-1", ModuleId.of("acme.cast")),
                ProjectDocuments.of(List.of(TranslationToolsTest.document(table))));
        return Services.of(call, TESTER.definition().services(), failure -> {
            throw new AssertionError(failure.toString());
        }).find(TranslationApi.STRINGS, "^1.0").orElseThrow();
    }
}
