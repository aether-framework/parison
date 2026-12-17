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

package de.splatgames.parison.translation.format;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.ContributionFailure;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.translation.AsideRows;
import de.splatgames.parison.translation.Fixtures;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.EntryView;
import de.splatgames.parison.translation.api.ExportColumn;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.contributor.BrokenModule;
import de.splatgames.parison.translation.contributor.VoicesModule;
import de.splatgames.parison.translation.table.TranslationTable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the extension point {@link TranslationApi#EXPORT_COLUMNS}: its declaration, the contributed columns of the CSV
 * export, and contributors written against it, with fake contributing modules that are not real modules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportColumnsTest {

    /**
     * The format under test.
     */
    private static final CsvFormat FORMAT = new CsvFormat();

    /**
     * Translation as a contributor sees it when it loaded.
     */
    private static final ModulePresence TRANSLATION = ModulePresence.of(ModuleDefinition.of(new TranslationModule()));

    /**
     * The header of the CSV of {@link #spoken()} without contributed columns.
     */
    private static final String HEADER = "key,en,de,ja,note,speaker,max_length";

    /**
     * An import, capturing the package of the imported type.
     */
    private static final Pattern IMPORT = Pattern.compile("(?m)^import (?:static )?([\\w.]+)\\.\\w+;");

    /**
     * A module id named in code.
     */
    private static final Pattern MODULE_ID = Pattern.compile("ModuleId\\.of\\(\"([^\"]*)\"\\)");

    @Test
    @DisplayName("Translation declares its three extension points and lists its API package in the manifest")
    void declaresThePoint() {
        final ModuleDefinition definition = ModuleDefinition.of(new TranslationModule());

        assertThat(definition.extensionPoints())
                .containsExactly(TranslationApi.EXPORT_COLUMNS, TranslationApi.SPEAKERS,
                        TranslationApi.TEXT_OWNERS);
        assertThat(definition.apiPackages()).containsExactly("de.splatgames.parison.translation.api");
        assertThat(TranslationModule.ID).isEqualTo(TranslationApi.ID);
        assertThat(TRANSLATION.offers(TranslationApi.EXPORT_COLUMNS)).isTrue();
    }

    @Test
    @DisplayName("a contributed column follows the own columns, named by its module, with a cell per entry")
    void writesContributedColumn() {
        final FileSet files = FORMAT.write(spoken(), context(contributions(VoicesModule.class)));

        assertThat(files.text(CsvFormat.FILE)).isEqualTo(csv(HEADER + ",acme.voices:voice-file",
                "menu.start,\"Start, now\",\"Los \"\"jetzt\"\"\",スタート,Main menu button,Bram,,vo/bram/menu.start.ogg",
                "menu.quit,Quit,,,,,,"));
    }

    @Test
    @DisplayName("a row whose document is in the trash is not exported, and each cell stays beside its own row")
    void leavesRowsAsideOut() {
        final TranslationTable table = AsideRows.aside(spoken(), Fixtures.START_ID);
        final List<Contributed<?>> keys = List.of(Contributed.of(TranslationApi.EXPORT_COLUMNS,
                ModuleId.of("acme.columns"), column("key", entry -> Optional.of(entry.key()))));

        assertThat(FORMAT.write(table, context(keys)).text(CsvFormat.FILE)).isEqualTo(
                csv(HEADER + ",acme.columns:key", "menu.quit,Quit,,,,,,menu.quit"));
    }

    @Test
    @DisplayName("without a context, or with the contributor turned off in the project, there is no column")
    void noColumnWithoutContributor() {
        final String plain = FORMAT.write(spoken()).text(CsvFormat.FILE);

        assertThat(plain).startsWith(HEADER + "\r\n");
        assertThat(FORMAT.write(spoken(), FormatContext.empty()).text(CsvFormat.FILE)).isEqualTo(plain);
        // A module turned off in the project is left out of the project's extensions, as the server does.
        final List<Contributed<?>> enabled = new ArrayList<>(contributions(VoicesModule.class));
        enabled.removeIf(contribution -> contribution.contributor().equals(VoicesModule.ID));
        assertThat(FORMAT.write(spoken(), context(enabled)).text(CsvFormat.FILE)).isEqualTo(plain);
    }

    @Test
    @DisplayName("a throwing column is left out whole and reported against its module; the others are written")
    void skipsAndReportsThrowingColumn() {
        final List<ContributionFailure> failures = new ArrayList<>();
        final List<Contributed<?>> contributions = new ArrayList<>();
        contributions.addAll(contributions(BrokenModule.class));
        contributions.addAll(contributions(VoicesModule.class));

        final FileSet files = FORMAT.write(spoken(), context(reporting(contributions, failures)));

        assertThat(files.text(CsvFormat.FILE)).isEqualTo(FORMAT.write(spoken(),
                context(contributions(VoicesModule.class))).text(CsvFormat.FILE));
        assertThat(failures).singleElement().satisfies(failure -> {
            assertThat(failure.contributor()).isEqualTo(BrokenModule.ID);
            assertThat(failure.point()).isEqualTo("core.translation/export-columns@1");
            assertThat(failure.cause()).isInstanceOf(IllegalStateException.class).hasMessage(BrokenModule.FAILURE);
        });
    }

    @Test
    @DisplayName("an invalid, repeated or null header and a null value each leave the column out and are reported")
    void skipsAndReportsBadColumns() {
        final ModuleId acme = ModuleId.of("acme.columns");
        final List<ContributionFailure> failures = new ArrayList<>();
        final List<Contributed<?>> contributions = List.of(
                Contributed.of(TranslationApi.EXPORT_COLUMNS, acme, column("Voice File", entry -> Optional.of("x"))),
                Contributed.of(TranslationApi.EXPORT_COLUMNS, acme, column("tag", entry -> Optional.of("a"))),
                Contributed.of(TranslationApi.EXPORT_COLUMNS, acme, column("tag", entry -> Optional.of("b"))),
                Contributed.of(TranslationApi.EXPORT_COLUMNS, acme, column(null, entry -> Optional.of("c"))),
                Contributed.of(TranslationApi.EXPORT_COLUMNS, acme, column("empty", entry -> null)));

        final String csv = FORMAT.write(spoken(), context(reporting(contributions, failures))).text(CsvFormat.FILE);

        assertThat(csv).startsWith(HEADER + ",acme.columns:tag\r\n").contains("Bram,,a\r\n");
        assertThat(failures).extracting(failure -> failure.cause().getMessage()).containsExactly(
                "The column header \"Voice File\" is invalid; use 1 to 48 lower-case letters a-z, digits and single "
                        + "inner hyphens, starting with a letter",
                "The column acme.columns:tag is already written by an earlier contribution of acme.columns; give "
                        + "each column its own header",
                "The column's header is null",
                "The value of the column acme.columns:empty for the entry menu.start is null");
    }

    @Test
    @DisplayName("the column sees each entry's id, key and speaker, in the table's order")
    void passesEntryViewsAndContext() {
        final List<EntryView> seen = new ArrayList<>();
        final Contributed<ExportColumn> spy = Contributed.of(TranslationApi.EXPORT_COLUMNS, ModuleId.of("acme.spy"),
                column("spy", entry -> {
                    seen.add(entry);
                    return Optional.empty();
                }));

        FORMAT.write(spoken(), context(List.of(spy)));

        assertThat(seen).containsExactly(new EntryView(Fixtures.START_ID, "menu.start", Optional.of("Bram")),
                new EntryView(Fixtures.QUIT_ID, "menu.quit", Optional.empty()));
    }

    @Test
    @DisplayName("reading back ignores contributed columns, also of modules that are not installed")
    void readingIgnoresContributedColumns() {
        final FileSet written = FORMAT.write(spoken(), context(contributions(VoicesModule.class)));

        assertThat(FORMAT.read(written, spoken()).result()).hasValue(spoken());
        final FileSet edited = FileSet.builder().text(CsvFormat.FILE, csv("key,acme.gone:x,de,acme.voices:voice-file",
                "menu.quit,whatever,Beenden,vo/changed.ogg")).build();
        final TranslationTable read = FORMAT.read(edited, spoken()).result().orElseThrow();
        assertThat(read.entry("menu.quit").orElseThrow().texts()).containsOnlyKeys("en", "de");
        assertThat(read.entry("menu.quit").orElseThrow().texts().get("de").text()).isEqualTo("Beenden");
        assertThat(FORMAT.read(FileSet.builder().text(CsvFormat.FILE, csv("key,Acme:x")).build(), spoken()).error())
                .hasValueSatisfying(error -> assertThat(error).contains("the column \"Acme:x\" is not a locale"));
    }

    @Test
    @DisplayName("the contributors integrate with Translation and load without it")
    void contributorsLoadWithoutTranslation() {
        for (final Class<? extends ParisonModule> module : List.of(VoicesModule.class, BrokenModule.class)) {
            final ModuleTester tester = ModuleTester.of(module);

            final IntegrationOutcome outcome = tester.integrate(TRANSLATION);
            final ModuleDefinition alone = tester.withoutModule(ModuleId.of("core.translation"));

            assertThat(outcome.failed()).as("%s failed", module).isFalse();
            assertThat(outcome.contributions()).singleElement()
                    .satisfies(contribution -> assertThat(contribution.point()).isEqualTo(
                            TranslationApi.EXPORT_COLUMNS));
            assertThat(ModuleManifest.of(alone, module).formatVersion()).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("Translation's own sources and its API name no other module")
    void sourcesNameNoOtherModule() {
        for (final Path root : List.of(Path.of("src/main/java"),
                Path.of("../parison-module-translation-api/src/main/java"))) {
            for (final Path file : javaSources(root)) {
                final String code = withoutComments(read(file));
                final Matcher imports = IMPORT.matcher(code);
                while (imports.find()) {
                    if (imports.group(1).startsWith("de.splatgames.parison.")) {
                        assertThat(imports.group(1)).as("an import of %s", file).matches(
                                "de\\.splatgames\\.parison\\.module\\.api(\\..*)?"
                                        + "|de\\.splatgames\\.parison\\.translation(\\..*)?");
                    }
                }
                final Matcher ids = MODULE_ID.matcher(code);
                while (ids.find()) {
                    assertThat(ids.group(1)).as("a module id in %s", file).isEqualTo("core.translation");
                }
                assertThat(code.toLowerCase(Locale.ROOT)).as("the code of %s", file)
                        .doesNotContain("acme").doesNotContain("npc");
            }
        }
    }

    /**
     * Returns the fixture table with a speaker on its first entry.
     *
     * @return the table
     */
    @NotNull
    private static TranslationTable spoken() {
        final TranslationTable table = Fixtures.table();
        return table.withEntries(List.of(table.entries().getFirst().withSpeaker(Optional.of("Bram")),
                table.entries().getLast()));
    }

    /**
     * Returns the contributions of a fake module's integration with Translation.
     *
     * @param module the module class
     * @return the contributions
     */
    @NotNull
    private static List<Contributed<?>> contributions(@NotNull final Class<? extends ParisonModule> module) {
        return ModuleTester.of(module).integrate(TRANSLATION).contributions();
    }

    /**
     * Returns contributions that report their failures to a list.
     *
     * @param contributions the contributions
     * @param failures      receives the failures
     * @return the reporting contributions
     */
    @NotNull
    private static List<Contributed<?>> reporting(@NotNull final Collection<? extends Contributed<?>> contributions,
                                                  @NotNull final List<ContributionFailure> failures) {
        return contributions.stream().<Contributed<?>>map(contribution -> contribution.reportingTo(failures::add))
                .toList();
    }

    /**
     * Returns a context with contributions and without documents.
     *
     * @param contributions the contributions
     * @return the context
     */
    @NotNull
    private static FormatContext context(@NotNull final Collection<? extends Contributed<?>> contributions) {
        return FormatContext.of(Extensions.from(contributions), ProjectDocuments.none());
    }

    /**
     * Returns a column with a fixed header and a value function.
     *
     * @param header the header, {@code null} for a broken column
     * @param value  the cell of an entry
     * @return the column
     */
    @NotNull
    private static ExportColumn column(@Nullable final String header,
                                       @NotNull final Function<EntryView, Optional<String>> value) {
        return new FixedColumn(header, value);
    }

    /**
     * A column with a fixed header and a value function, so a test can break the rules of a column.
     *
     * @param header the header, possibly {@code null} against the contract
     * @param cells  the cell of an entry, possibly {@code null} against the contract
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FixedColumn(@Nullable String header, @NotNull Function<EntryView, Optional<String>> cells)
            implements ExportColumn {

        /**
         * Applies the cell function.
         *
         * @param entry   the entry
         * @param context the context, unused
         * @return the cell
         */
        @NotNull
        @Override
        public Optional<String> value(@NotNull final EntryView entry, @NotNull final FormatContext context) {
            return this.cells.apply(entry);
        }
    }

    /**
     * Joins CSV rows with CRLF and ends the last one.
     *
     * @param rows the rows
     * @return the CSV text
     */
    @NotNull
    private static String csv(@NotNull final String... rows) {
        return String.join("\r\n", rows) + "\r\n";
    }

    /**
     * Returns the Java files below a directory.
     *
     * @param root the directory
     * @return the files, sorted
     */
    @NotNull
    private static List<Path> javaSources(@NotNull final Path root) {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(path -> path.toString().endsWith(".java")).sorted().toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Reads a file as UTF-8.
     *
     * @param file the file
     * @return its text
     */
    @NotNull
    private static String read(@NotNull final Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Removes block and line comments from Java code; enough for these sources, whose strings hold no comment
     * markers.
     *
     * @param code the code
     * @return the code without comments
     */
    @NotNull
    private static String withoutComments(@NotNull final String code) {
        return code.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }
}
