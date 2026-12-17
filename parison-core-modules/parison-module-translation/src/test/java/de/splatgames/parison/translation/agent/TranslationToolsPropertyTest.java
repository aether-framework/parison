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

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRun;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.StringStatus;
import de.splatgames.parison.translation.api.agent.AddStrings;
import de.splatgames.parison.translation.api.agent.AddTranslations;
import de.splatgames.parison.translation.api.agent.ChangeTranslations;
import de.splatgames.parison.translation.api.agent.FindStrings;
import de.splatgames.parison.translation.api.agent.FoundStrings;
import de.splatgames.parison.translation.api.agent.ReviewTranslations;
import de.splatgames.parison.translation.api.agent.ReviewTranslations.Verdict;
import de.splatgames.parison.translation.api.agent.TranslationAgents;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TextState;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Runs random calls of the writing tools on random tables, as random writers narrowed to random languages, and
 * checks each against a model of what the call means.
 *
 * <p>Checked after every call:
 * <ul>
 *   <li>a call with one item built on a value that is no longer stored (a replaced text, a judged text, a text that
 *       arrived meanwhile) stores nothing at all;</li>
 *   <li>otherwise the call is stored, and the server's scope guard refuses it exactly when it touches a language the
 *       writer is not narrowed to, or adds a string;</li>
 *   <li>a stored call changes nothing but the texts of the languages it writes (and of the translations a changed
 *       source outdates), the earlier source texts, and the strings it adds;</li>
 *   <li>every text written holds the new text, is written from the source the item named, and has lost its approval
 *       and reason; every review stands as its verdict says; an earlier source a translation names is kept.</li>
 * </ul>
 * And for reading: paging through every page with a random size returns exactly the strings the filters select, in
 * the table's order, each once, with its texts exactly as stored.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationToolsPropertyTest {

    /**
     * The module under test.
     */
    @NotNull
    private static final ModuleTester TESTER = ModuleTester.of(TranslationModule.class);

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
    void writesMatchTheModel(final long seed) {
        final Random random = new Random(seed);
        final TranslationTable before = RandomTables.table(random);
        final Set<String> narrowed = random.nextInt(3) == 0 ? null
                : randomSubset(random, before.locales());
        final Expectation expectation;
        final ToolRunResult<?> result;
        switch (random.nextInt(4)) {
            case 0 -> {
                final Calls.Translations calls = Calls.translations(random, before, false);
                expectation = calls.expectation();
                result = narrowed(TESTER.tool(TranslationAgents.TRANSLATIONS_ADD), narrowed)
                        .documents(TranslationToolsTest.document(before))
                        .call(new AddTranslations(TranslationToolsTest.TABLE, calls.items().stream()
                                .map(item -> new AddTranslations.Item(item.entry(), item.language(), item.source(),
                                        item.text())).toList(), Optional.of(calls.draft())));
            }
            case 1 -> {
                final Calls.Translations calls = Calls.translations(random, before, true);
                expectation = calls.expectation();
                result = narrowed(TESTER.tool(TranslationAgents.TRANSLATIONS_CHANGE), narrowed)
                        .documents(TranslationToolsTest.document(before))
                        .call(new ChangeTranslations(TranslationToolsTest.TABLE, calls.items().stream()
                                .map(item -> new ChangeTranslations.Item(item.entry(), item.language(),
                                        item.replaces(), item.source(), item.text())).toList(),
                                Optional.of(calls.draft())));
            }
            case 2 -> {
                final Calls.Reviews calls = Calls.reviews(random, before);
                expectation = calls.expectation();
                result = narrowed(TESTER.tool(TranslationAgents.TRANSLATIONS_REVIEW), narrowed)
                        .documents(TranslationToolsTest.document(before))
                        .call(new ReviewTranslations(TranslationToolsTest.TABLE, calls.items()));
            }
            default -> {
                final Calls.Strings calls = Calls.strings(random, before);
                expectation = calls.expectation();
                result = narrowed(TESTER.tool(TranslationAgents.STRINGS_ADD), narrowed)
                        .documents(TranslationToolsTest.document(before))
                        .call(new AddStrings(TranslationToolsTest.TABLE, calls.strings()));
            }
        }
        assertThat(result.failure()).as("seed %d", seed).isNull();
        final TranslationTable after = result.applied().document(TranslationModule.TABLE, TranslationToolsTest.TABLE);
        if (expectation.stale()) {
            assertThat(result.applied().stored()).as("seed %d: a stale call stores nothing", seed).isFalse();
            assertThat(after).as("seed %d", seed).isEqualTo(before);
            return;
        }
        assertThat(result.applied().stored()).as("seed %d: %s", seed, result.applied()).isTrue();
        final boolean allowed = narrowed == null || (!expectation.addsStrings()
                && narrowed.containsAll(expectation.touched()));
        assertThat(result.applied().outOfScope().isEmpty())
                .as("seed %d: narrowed to %s, touching %s", seed, narrowed, expectation.touched()).isEqualTo(allowed);
        for (final DocumentPath leaf : TESTER.scopes(TranslationModule.TABLE).changedLeaves(before, after)) {
            assertThat(expectation.mayChange(leaf)).as("seed %d: %s changed, touching %s", seed, leaf,
                    expectation.touched()).isTrue();
        }
        expectation.check().accept(after);
    }

    /**
     * Narrows a run to some languages, as the server's guard narrows a writer.
     *
     * @param <I>       the input record
     * @param <O>       the output record
     * @param run       the run
     * @param languages the languages the writer may change, or {@code null} for a writer not narrowed by language
     * @return the run, narrowed if languages are given
     */
    @NotNull
    private static <I extends Record, O extends Record> ToolRun<I, O> narrowed(@NotNull final ToolRun<I, O> run,
                                                                               @Nullable final Set<String> languages) {
        return languages == null ? run : run.narrowedTo(TranslationAgents.LANGUAGE, languages.toArray(String[]::new));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void pagesReturnExactlyTheFilteredStrings(final long seed) {
        final Random random = new Random(seed);
        final TranslationTable table = RandomTables.table(random);
        final List<String> languages = random.nextBoolean() ? List.of()
                : List.copyOf(randomSubset(random, table.locales()));
        final List<StringStatus> states = new ArrayList<>();
        for (final StringStatus status : StringStatus.values()) {
            if (random.nextInt(3) == 0) {
                states.add(status);
            }
        }
        final Optional<String> text = random.nextInt(3) == 0 ? Optional.of(new String(Character.toChars(
                RandomTables.text(random).codePointAt(0))).toUpperCase(Locale.ROOT)) : Optional.empty();
        final int limit = 1 + random.nextInt(4);
        final List<String> found = new ArrayList<>();
        Optional<String> after = Optional.empty();
        int pages = 0;
        do {
            final ToolRunResult<FoundStrings> result = TESTER.tool(TranslationAgents.STRINGS_READ)
                    .documents(TranslationToolsTest.document(table))
                    .call(new FindStrings(Optional.empty(), languages, states, text, limit, after));
            assertThat(result.failure()).as("seed %d", seed).isNull();
            final FoundStrings page = result.requireOutput();
            assertThat(page.strings().size()).isLessThanOrEqualTo(limit);
            for (final FoundStrings.FoundString string : page.strings()) {
                found.add(string.entry());
                final TranslationTable.Entry entry = table.entries().stream()
                        .filter(candidate -> candidate.id().equals(string.entry())).findFirst().orElseThrow();
                for (final FoundStrings.Text each : string.texts()) {
                    final TranslationTable.Text stored = entry.texts().get(each.language());
                    assertThat(each.text()).isEqualTo(Optional.ofNullable(stored).map(TranslationTable.Text::text));
                    assertThat(each.state().name()).isEqualTo(table.state(entry, each.language()).name());
                }
            }
            after = page.next();
            pages++;
        } while (after.isPresent() && pages <= table.entries().size() + 1);
        final List<String> asked = asked(table, languages);
        final List<String> expected = new ArrayList<>();
        if (!asked.isEmpty()) {
            for (final TranslationTable.Entry entry : table.entries()) {
                if (matches(table, entry, asked, states, text)) {
                    expected.add(entry.id());
                }
            }
        }
        assertThat(found).as("seed %d", seed).containsExactlyElementsOf(expected);
    }

    /**
     * Returns the languages a read asks for in a table.
     *
     * @param table     the table
     * @param languages the languages of the input
     * @return the asked languages the table has, in the table's order
     */
    @NotNull
    private static List<String> asked(@NotNull final TranslationTable table, @NotNull final List<String> languages) {
        return table.locales().stream().filter(locale -> languages.isEmpty()
                ? !locale.equals(table.sourceLocale()) : languages.contains(locale)).toList();
    }

    /**
     * Tells whether a string matches a read's filters, as the tool's description says.
     *
     * @param table  the table
     * @param entry  the string
     * @param asked  the asked languages
     * @param states the states, empty for any
     * @param text   the text filter
     * @return {@code true} if the read returns the string
     */
    private static boolean matches(@NotNull final TranslationTable table,
                                   @NotNull final TranslationTable.Entry entry,
                                   @NotNull final List<String> asked,
                                   @NotNull final List<StringStatus> states,
                                   @NotNull final Optional<String> text) {
        if (!states.isEmpty() && asked.stream().noneMatch(locale -> states.contains(
                StringStatus.valueOf(table.state(entry, locale).name())))) {
            return false;
        }
        if (text.isEmpty()) {
            return true;
        }
        final String needle = text.get().toLowerCase(Locale.ROOT);
        final List<String> haystack = new ArrayList<>();
        haystack.add(entry.key());
        entry.note().ifPresent(haystack::add);
        Optional.ofNullable(entry.texts().get(table.sourceLocale())).ifPresent(source -> haystack.add(source.text()));
        for (final String locale : asked) {
            Optional.ofNullable(entry.texts().get(locale)).ifPresent(each -> haystack.add(each.text()));
        }
        return haystack.stream().anyMatch(each -> each.toLowerCase(Locale.ROOT).contains(needle));
    }

    /**
     * Picks a random non-empty subset of languages.
     *
     * @param random    the source of randomness
     * @param languages the languages
     * @return the subset
     */
    @NotNull
    private static Set<String> randomSubset(@NotNull final Random random, @NotNull final List<String> languages) {
        final Set<String> subset = new TreeSet<>();
        for (final String language : languages) {
            if (random.nextBoolean()) {
                subset.add(language);
            }
        }
        if (subset.isEmpty()) {
            subset.add(languages.get(random.nextInt(languages.size())));
        }
        return subset;
    }

    /**
     * What the model expects of one call.
     *
     * @param stale       whether an item builds on a value that is no longer stored
     * @param touched     the languages whose texts the call changes
     * @param addsStrings whether the call adds a string
     * @param entries     the strings whose texts or earlier sources the call may change
     * @param check       checks the stored table
     */
    private record Expectation(boolean stale,
                               @NotNull Set<String> touched,
                               boolean addsStrings,
                               @NotNull Set<String> entries,
                               @NotNull java.util.function.Consumer<TranslationTable> check) {

        /**
         * Tells whether the call may change a leaf.
         *
         * @param leaf the leaf
         * @return {@code true} if the leaf is one the call may change
         */
        boolean mayChange(@NotNull final DocumentPath leaf) {
            final List<DocumentPath.Segment> segments = leaf.segments();
            if (segments.size() < 3 || !segments.getFirst().name().equals("entries")) {
                return false;
            }
            final String entry = segments.get(1).name();
            if (this.addsStrings) {
                return !this.entries.contains(entry);
            }
            if (!this.entries.contains(entry)) {
                return false;
            }
            if (segments.get(2).name().equals("earlierSources")) {
                return true;
            }
            return segments.size() >= 4 && segments.get(2).name().equals("texts")
                    && this.touched.contains(segments.get(3).name());
        }
    }

    /**
     * Builds random calls and what the model expects of them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Calls {

        /**
         * Prevents instantiation; the class only has static methods.
         */
        private Calls() {
        }

        /**
         * One random text item.
         *
         * @param entry    the string
         * @param language the language
         * @param replaces the text the item says it replaces
         * @param source   the source it was written from
         * @param text     the new text
         */
        private record Item(@NotNull String entry,
                            @NotNull String language,
                            @NotNull Optional<String> replaces,
                            @NotNull Optional<String> source,
                            @NotNull String text) {
        }

        /**
         * A random call of a text tool.
         *
         * @param items       the items
         * @param draft       whether the texts are drafts
         * @param expectation what the model expects
         */
        private record Translations(@NotNull List<Item> items, boolean draft, @NotNull Expectation expectation) {
        }

        /**
         * A random review call.
         *
         * @param items       the verdicts
         * @param expectation what the model expects
         */
        private record Reviews(@NotNull List<ReviewTranslations.Item> items, @NotNull Expectation expectation) {
        }

        /**
         * A random call that adds strings.
         *
         * @param strings     the strings
         * @param expectation what the model expects
         */
        private record Strings(@NotNull List<AddStrings.NewString> strings, @NotNull Expectation expectation) {
        }

        /**
         * Builds a random call of translations_add or translations_change.
         *
         * @param random   the source of randomness
         * @param table    the table
         * @param replaces whether items name what they replace (translations_change)
         * @return the call and its expectation
         */
        @NotNull
        static Translations translations(@NotNull final Random random,
                                         @NotNull final TranslationTable table,
                                         final boolean replaces) {
            final boolean draft = random.nextInt(4) == 0;
            final List<Item> items = new ArrayList<>();
            final Set<String> pairs = new HashSet<>();
            final Set<String> touched = new TreeSet<>();
            final Set<String> entries = new HashSet<>();
            final Set<String> sourceChanged = new HashSet<>();
            boolean stale = false;
            final int count = 1 + random.nextInt(5);
            for (int index = 0; index < count; index++) {
                final TranslationTable.Entry entry = table.entries().get(random.nextInt(table.entries().size()));
                final String language = table.locales().get(random.nextInt(table.locales().size()));
                final boolean isSource = language.equals(table.sourceLocale());
                if ((!replaces && isSource) || !pairs.add(entry.id() + " " + language)) {
                    continue;
                }
                final TranslationTable.Text current = entry.texts().get(language);
                final TranslationTable.Text currentSource = entry.texts().get(table.sourceLocale());
                final Optional<String> source = isSource ? Optional.empty()
                        : Optional.of(currentSource != null && random.nextInt(5) > 0 ? currentSource.text()
                        : "earlier " + RandomTables.text(random));
                Optional<String> replaced = Optional.empty();
                if (replaces) {
                    final int which = random.nextInt(10);
                    if (which < 7) {
                        replaced = Optional.ofNullable(current).map(TranslationTable.Text::text);
                    } else if (which < 9) {
                        replaced = Optional.of("stale " + RandomTables.text(random));
                    }
                }
                final String text = current != null && random.nextInt(7) == 0 ? current.text()
                        : replaced.isPresent() && random.nextInt(10) == 0 ? replaced.get()
                        : "new " + RandomTables.text(random);
                final boolean unchanged = current != null && current.text().equals(text);
                if (!unchanged) {
                    stale |= replaced.isPresent()
                            ? current == null || !current.text().equals(replaced.get())
                            : current != null;
                    touched.add(language);
                    entries.add(entry.id());
                    if (isSource) {
                        sourceChanged.add(entry.id());
                    }
                }
                items.add(new Item(entry.id(), language, replaced, source, text));
            }
            for (final TranslationTable.Entry entry : table.entries()) {
                if (!sourceChanged.contains(entry.id()) || entry.texts().get(table.sourceLocale()) == null) {
                    continue;
                }
                entry.texts().forEach((language, value) -> {
                    if (!language.equals(table.sourceLocale()) && value.basis().isEmpty()) {
                        touched.add(language);
                    }
                });
            }
            final List<Item> written = List.copyOf(items);
            return new Translations(written, draft, new Expectation(stale, touched, false, entries, after -> {
                for (final Item item : written) {
                    final TranslationTable.Entry entry = find(after, item.entry());
                    final TranslationTable.Text text = entry.texts().get(item.language());
                    assertThat(text.text()).isEqualTo(item.text());
                    final TranslationTable.Entry was = find(table, item.entry());
                    if (Objects.equals(Optional.ofNullable(was.texts().get(item.language()))
                            .map(TranslationTable.Text::text).orElse(null), item.text())) {
                        continue;
                    }
                    assertThat(text.approved()).isEmpty();
                    assertThat(text.returned()).isEmpty();
                    assertThat(text.draft()).isEqualTo(draft);
                    if (item.source().isPresent()) {
                        final String basis = TextHash.of(item.source().get());
                        assertThat(text.basis()).contains(basis);
                        if (!sourceChanged.contains(item.entry())) {
                            assertThat(after.sourceHash(entry).equals(Optional.of(basis))
                                    || entry.earlierSources().get(basis) != null).isTrue();
                            if (after.sourceHash(entry).equals(Optional.of(basis))) {
                                assertThat(after.state(entry, item.language())).isNotEqualTo(TextState.OUTDATED);
                            }
                        }
                    } else {
                        assertThat(text.basis()).isEmpty();
                    }
                }
            }));
        }

        /**
         * Builds a random review call.
         *
         * @param random the source of randomness
         * @param table  the table
         * @return the call and its expectation
         */
        @NotNull
        static Reviews reviews(@NotNull final Random random, @NotNull final TranslationTable table) {
            final List<ReviewTranslations.Item> items = new ArrayList<>();
            final Set<String> pairs = new HashSet<>();
            final Set<String> touched = new TreeSet<>();
            final Set<String> entries = new HashSet<>();
            boolean stale = false;
            final int count = 1 + random.nextInt(5);
            for (int index = 0; index < count; index++) {
                final TranslationTable.Entry entry = table.entries().get(random.nextInt(table.entries().size()));
                final String language = table.locales().get(random.nextInt(table.locales().size()));
                if (language.equals(table.sourceLocale()) || !pairs.add(entry.id() + " " + language)) {
                    continue;
                }
                final TranslationTable.Text current = entry.texts().get(language);
                final TranslationTable.Text source = entry.texts().get(table.sourceLocale());
                final String text = current != null && random.nextInt(4) > 0 ? current.text()
                        : "stale " + RandomTables.text(random);
                final Verdict verdict = source != null && random.nextBoolean() ? Verdict.APPROVE : Verdict.SEND_BACK;
                final Optional<String> reason = verdict == Verdict.SEND_BACK && random.nextBoolean()
                        ? Optional.of("Too formal") : Optional.empty();
                final ReviewTranslations.Item item = new ReviewTranslations.Item(entry.id(), language, text, verdict,
                        verdict == Verdict.APPROVE ? Optional.of(source.text()) : Optional.empty(), reason);
                items.add(item);
                if (current == null || !current.text().equals(text)) {
                    stale = true;
                    touched.add(language);
                    entries.add(entry.id());
                    continue;
                }
                final boolean unchanged = verdict == Verdict.APPROVE
                        ? current.isApproved() && !current.draft() && current.returned().isEmpty()
                        && current.basis().equals(Optional.of(TextHash.of(source.text())))
                        : current.draft() && current.approved().isEmpty() && current.returned().equals(reason);
                if (!unchanged) {
                    touched.add(language);
                    entries.add(entry.id());
                }
            }
            return new Reviews(List.copyOf(items), new Expectation(stale, touched, false, entries, after -> {
                for (final ReviewTranslations.Item item : items) {
                    final TranslationTable.Text text = find(after, item.entry()).texts().get(item.language());
                    assertThat(text.text()).isEqualTo(item.text());
                    if (item.verdict() == Verdict.APPROVE) {
                        assertThat(text.isApproved()).isTrue();
                        assertThat(text.draft()).isFalse();
                        assertThat(text.returned()).isEmpty();
                        assertThat(text.basis()).contains(TextHash.of(item.source().orElseThrow()));
                    } else {
                        assertThat(text.draft()).isTrue();
                        assertThat(text.approved()).isEmpty();
                        assertThat(text.returned()).isEqualTo(item.reason());
                    }
                }
            }));
        }

        /**
         * Builds a random call that adds strings.
         *
         * @param random the source of randomness
         * @param table  the table
         * @return the call and its expectation
         */
        @NotNull
        static Strings strings(@NotNull final Random random, @NotNull final TranslationTable table) {
            final List<AddStrings.NewString> strings = new ArrayList<>();
            final Set<String> keys = new HashSet<>();
            final Set<String> existing = new HashSet<>();
            table.entries().forEach(entry -> existing.add(entry.id()));
            boolean adds = false;
            final int count = 1 + random.nextInt(3);
            for (int index = 0; index < count; index++) {
                final String key = random.nextInt(4) == 0
                        ? table.entries().get(random.nextInt(table.entries().size())).key() : "new." + index;
                if (!keys.add(key)) {
                    continue;
                }
                adds |= key.startsWith("new.");
                final Map<String, String> translations = new LinkedHashMap<>();
                for (final String locale : table.locales()) {
                    if (!locale.equals(table.sourceLocale()) && random.nextBoolean()) {
                        translations.put(locale, RandomTables.text(random));
                    }
                }
                strings.add(new AddStrings.NewString(key, RandomTables.text(random),
                        random.nextBoolean() ? Optional.of("A note") : Optional.empty(), Optional.empty(),
                        random.nextBoolean() ? Optional.of(40) : Optional.empty(), translations));
            }
            return new Strings(List.copyOf(strings), new Expectation(false, Set.of(), adds, existing, after -> {
                for (final AddStrings.NewString string : strings) {
                    final TranslationTable.Entry entry = after.entry(string.key()).orElseThrow();
                    if (existing.contains(entry.id())) {
                        continue;
                    }
                    assertThat(entry.texts().get(after.sourceLocale()).text()).isEqualTo(string.source());
                    string.translations().forEach((language, text) -> {
                        assertThat(entry.texts().get(language).text()).isEqualTo(text);
                        assertThat(after.state(entry, language)).isNotEqualTo(TextState.OUTDATED);
                    });
                }
            }));
        }

        /**
         * Finds a string by id.
         *
         * @param table the table
         * @param id    the id
         * @return the string
         */
        @NotNull
        private static TranslationTable.Entry find(@NotNull final TranslationTable table, @Nullable final String id) {
            return table.entries().stream().filter(entry -> entry.id().equals(id)).findFirst().orElseThrow();
        }
    }
}
