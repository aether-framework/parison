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

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileHead;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.text.CsvTable;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.translation.api.EntryView;
import de.splatgames.parison.translation.api.ExportColumn;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.ActiveRows;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.IntFunction;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Exports a translation table as one CSV table, and reads such a table back, for translators and spreadsheet tools.
 *
 * <h2>Layout</h2>
 * One file, {@value #FILE}, as {@link CsvTable} writes it. The first row is the header: {@code key}, then one column
 * per locale in the table's order, then {@code note}, {@code speaker} and {@code max_length}. Every further row is one
 * entry in the table's order; a missing text, note, speaker or maximum length is an empty cell. Only the texts are
 * written, not their state: a spreadsheet would let people edit a state that has no effect. An entry whose document is
 * in the trash is not written; reading the file back keeps it as it is, like every entry the file does not name.
 *
 * <h2>Contributed columns</h2>
 * Written with a {@link FormatContext}, the file has one more column for each {@link ExportColumn} contributed to
 * {@link TranslationApi#EXPORT_COLUMNS} by a module enabled in the project, after the own columns, in the order of
 * {@link de.splatgames.parison.module.api.extension.Extensions#of(ExtensionPoint)}. Its header is the contributor's
 * id, a colon and the column's {@linkplain ExportColumn#header() header}, for example {@code acme.voices:voice-file};
 * no locale and no own column contains a colon, so the names cannot clash. Each column is computed whole through
 * {@link Contributed#call(java.util.function.Function)}: a column whose header is invalid or already written, or
 * whose contribution throws or returns {@code null} for any entry, is left out and reported to the contribution's
 * listener, and the export goes on.
 *
 * <h2>Reading back</h2>
 * Reading starts from the current table and applies the file to it, so a translator's file can be read back safely:
 * <ul>
 *   <li>the header must start with {@code key}; the columns {@code note}, {@code speaker} and {@code max_length} are
 *       optional and may stand anywhere after it; a contributed column, named {@code <module id>:<header>}, is
 *       ignored, whether or not its module is installed; every other column must be a locale of the table, each at
 *       most once. Locales and columns the file leaves out keep their values, so a file written before the speaker and
 *       maximum length columns existed reads back as it did;</li>
 *   <li>a row whose key exists updates that entry: its id stays, and every cell that differs from the entry's value
 *       replaces it, an empty cell removing the text, note, speaker or maximum length;</li>
 *   <li>a text cell equal to the current text changes nothing, so drafts, approvals, dismissed warnings and outdated
 *       translations survive a round trip. A target text that differs is an edit: it is written against the row's
 *       source text, so its basis becomes that text's {@linkplain TextHash hash}, and it is confirmed, no longer
 *       approved and no longer sent back. A source text that differs outdates the translations of the entry, as an
 *       edit in Parison does: a translation whose basis is unknown is taken as written against the old source text,
 *       and the old source text is kept for the translations still written against it;</li>
 *   <li>a row with a new key adds an entry with a new id at the end, its translations written against its source
 *       text;</li>
 *   <li>entries the file does not mention stay unchanged, so a file never deletes anything;</li>
 *   <li>a row needs exactly as many cells as the header, keys must be valid and appear once, a speaker valid by
 *       {@link TranslationTable#isValidSpeaker(String)}, a maximum length a whole number from 1 to
 *       {@value TranslationTable#MAX_LENGTH_LIMIT} in ASCII digits, and blank rows are skipped.</li>
 * </ul>
 * Every problem is an error naming the row, and nothing is applied when there is one.
 *
 * <h2>Bringing files in</h2>
 * The format always writes one file, so a table becomes {@code <name>.csv} in an archive. It recognizes a CSV file
 * whose first cell is {@code key} as a table, whatever the file is called, and reads it into a new table that takes
 * its languages from the header, the first language column as its source ({@link #readNew(FileSet,
 * TranslationTable)}).
 *
 * <p>The format is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CsvFormat implements DocumentFormat<TranslationTable> {

    /**
     * The name of the format.
     */
    public static final String NAME = "csv";

    /**
     * The file the format writes and reads.
     */
    public static final String FILE = "translations.csv";

    /**
     * The header of the key column.
     */
    private static final String KEY = "key";

    /**
     * The header of the note column.
     */
    private static final String NOTE = "note";

    /**
     * The header of the speaker column.
     */
    private static final String SPEAKER = "speaker";

    /**
     * The header of the maximum length column.
     */
    private static final String MAX_LENGTH = "max_length";

    /**
     * Creates the format.
     */
    public CsvFormat() {
        // Stateless.
    }

    /**
     * Returns the name of the format.
     *
     * @return {@value #NAME}
     */
    @NotNull
    @Override
    public String name() {
        return NAME;
    }

    /**
     * Returns the name users see.
     *
     * @return {@code CSV (one table)}
     */
    @NotNull
    @Override
    public String displayName() {
        return "CSV (one table)";
    }

    /**
     * Returns the name users see in German and Japanese.
     *
     * @return the names by language tag
     */
    @NotNull
    @Unmodifiable
    @Override
    public Map<String, String> displayNameTranslations() {
        return Map.of("de", "CSV (eine Tabelle)", "ja", "CSV（1つの表）");
    }

    /**
     * Returns what the format is for.
     *
     * @return the description in English
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("One file with a column per language, for spreadsheets and translators; it can be read "
                + "back");
    }

    /**
     * Returns what the format is for, in German and Japanese.
     *
     * @return the descriptions by language tag
     */
    @NotNull
    @Unmodifiable
    @Override
    public Map<String, String> descriptionTranslations() {
        return Map.of("de", "Eine Datei mit einer Spalte je Sprache, für Tabellenkalkulationen und Übersetzer; "
                        + "sie lässt sich wieder einlesen",
                "ja", "言語ごとに列を持つ1つのファイル。表計算ソフトや翻訳者向けで、読み込み直すこともできます");
    }

    /**
     * Writes the table into {@value #FILE} without contributed columns.
     *
     * @param content the table
     * @return one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final TranslationTable content) {
        return this.write(content, FormatContext.empty());
    }

    /**
     * Writes the table into {@value #FILE}, with the columns contributed to {@link TranslationApi#EXPORT_COLUMNS}
     * after the own ones, as described on {@link CsvFormat}.
     *
     * @param content the table
     * @param context the contributions of the modules enabled in the project, and its documents
     * @return one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final TranslationTable content, @NotNull final FormatContext context) {
        final List<List<String>> rows = new ArrayList<>();
        final List<String> header = new ArrayList<>();
        header.add(KEY);
        header.addAll(content.locales());
        header.add(NOTE);
        header.add(SPEAKER);
        header.add(MAX_LENGTH);
        rows.add(header);
        final List<TranslationTable.Entry> entries = ActiveRows.of(content);
        for (final TranslationTable.Entry entry : entries) {
            final List<String> row = new ArrayList<>();
            row.add(entry.key());
            for (final String locale : content.locales()) {
                final TranslationTable.Text text = entry.texts().get(locale);
                row.add(text == null ? "" : text.text());
            }
            row.add(entry.note().orElse(""));
            row.add(entry.speaker().orElse(""));
            row.add(entry.maxLength().isPresent() ? Integer.toString(entry.maxLength().getAsInt()) : "");
            rows.add(row);
        }
        final List<EntryView> views = entries.stream()
                .map(entry -> new EntryView(entry.id(), entry.key(), entry.speaker(), entry.speakerRef())).toList();
        final Set<String> written = new HashSet<>();
        for (final Contributed<ExportColumn> contribution : context.extensions().of(TranslationApi.EXPORT_COLUMNS)) {
            final Optional<Column> column = contribution.call(extension -> column(contribution.contributor(),
                    extension, views, context, written));
            if (column.isPresent()) {
                written.add(column.get().name());
                header.add(column.get().name());
                for (int index = 0; index < views.size(); index++) {
                    rows.get(index + 1).add(column.get().values().get(index));
                }
            }
        }
        return FileSet.builder().text(FILE, CsvTable.write(rows)).build();
    }

    /**
     * Computes one contributed column whole, so that a failure on any entry leaves out the whole column rather than
     * some of its cells.
     *
     * <p>It runs inside {@link Contributed#call(java.util.function.Function)}: every exception it throws, its own
     * for a bad header included, is reported against the contributor and leaves the column out.
     *
     * @param contributor the module that contributed the column
     * @param extension   the column
     * @param entries     the entries of the table, in its order
     * @param context     the context of the export, passed on to the column
     * @param written     the names of the contributed columns written so far
     * @return the column's name in the file and its cells, one per entry
     * @throws IllegalStateException if the header is invalid or already written
     * @throws NullPointerException  if the header or a value is {@code null}
     */
    @NotNull
    private static Column column(@NotNull final ModuleId contributor,
                                 @NotNull final ExportColumn extension,
                                 @NotNull final List<EntryView> entries,
                                 @NotNull final FormatContext context,
                                 @NotNull final Set<String> written) {
        final String header = Objects.requireNonNull(extension.header(), "The column's header is null");
        if (!ExtensionPoint.isValidName(header)) {
            throw new IllegalStateException("The column header \"" + header + "\" is invalid; use 1 to "
                    + ExtensionPoint.MAX_NAME_LENGTH + " lower-case letters a-z, digits and single inner hyphens, "
                    + "starting with a letter");
        }
        final String name = contributor.value() + ":" + header;
        if (written.contains(name)) {
            throw new IllegalStateException("The column " + name + " is already written by an earlier "
                    + "contribution of " + contributor + "; give each column its own header");
        }
        final List<String> values = new ArrayList<>(entries.size());
        for (final EntryView entry : entries) {
            final Optional<String> value = Objects.requireNonNull(extension.value(entry, context),
                    () -> "The value of the column " + name + " for the entry " + entry.key() + " is null");
            values.add(value.orElse(""));
        }
        return new Column(name, values);
    }

    /**
     * Tells whether a column header names a contributed column: a module id, a colon and a column header.
     *
     * @param name the column header
     * @return {@code true} for a header such as {@code acme.voices:voice-file}
     */
    private static boolean isContributed(@NotNull final String name) {
        final int colon = name.indexOf(':');
        return colon > 0 && ModuleId.isValid(name.substring(0, colon))
                && ExtensionPoint.isValidName(name.substring(colon + 1));
    }

    /**
     * Declares that the format always writes the one file {@value #FILE}.
     *
     * @return the shape of {@value #FILE}
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.file(FILE);
    }

    /**
     * Recognizes CSV files whose header starts with {@code key}, as this format writes them.
     *
     * @return files ending in {@code .csv} whose first cell is {@code key}
     */
    @NotNull
    @Override
    public Optional<FileRecognition> recognition() {
        return Optional.of(FileRecognition.extensions("csv").sniff(CsvFormat::looksLikeHeader));
    }

    /**
     * Tells that the format can be read back.
     *
     * @return {@code true}
     */
    @Override
    public boolean canRead() {
        return true;
    }

    /**
     * Applies {@value #FILE} to the current table as described on {@link CsvFormat}.
     *
     * @param files   the files
     * @param current the current table
     * @return the updated table, or an error naming the file, row and problem
     */
    @NotNull
    @Override
    public DataResult<TranslationTable> read(@NotNull final FileSet files, @NotNull final TranslationTable current) {
        final String text = files.text(FILE);
        if (text == null) {
            return DataResult.error("The file " + FILE + " is missing");
        }
        final DataResult<List<List<String>>> parsed = CsvTable.parse(text);
        if (parsed.isError()) {
            return DataResult.error(FILE + ": " + parsed.error().orElse(""));
        }
        final List<List<String>> rows = parsed.result().orElseThrow();
        if (rows.isEmpty()) {
            return DataResult.error(FILE + " is empty; the first row must be the header");
        }
        return apply(rows, current, row -> row < 0 ? FILE + ": " : FILE + ", row " + (row + 1) + ": ");
    }

    /**
     * Reads a CSV file someone brings into a project into a new table, which takes its languages from the file.
     *
     * <p>Every column of the header that is not {@code key}, {@code note}, {@code speaker}, {@code max_length} or a
     * contributed column and is a valid locale becomes a language of the table, the first of them its source, in the
     * order of the header; the rows are then read as {@link #read(FileSet, TranslationTable)} reads them. A header
     * without such a column is an error.
     *
     * @param files   the files, {@value #FILE} among them
     * @param initial the initial content of a new table, whose languages the file replaces
     * @return the new table, or an error naming the file, row and problem
     */
    @NotNull
    @Override
    public DataResult<TranslationTable> readNew(@NotNull final FileSet files, @NotNull final TranslationTable initial) {
        final String text = files.text(FILE);
        if (text == null) {
            return DataResult.error("The file " + FILE + " is missing");
        }
        final DataResult<List<List<String>>> parsed = CsvTable.parse(text);
        if (parsed.isError() || parsed.result().orElseThrow().isEmpty()) {
            return this.read(files, initial);
        }
        final List<String> locales = new ArrayList<>();
        for (final String name : parsed.result().orElseThrow().getFirst()) {
            if (!name.equals(KEY) && !name.equals(NOTE) && !name.equals(SPEAKER) && !name.equals(MAX_LENGTH)
                    && !isContributed(name) && TranslationTable.isValidLocale(name)
                    && ProgressFacet.isLanguageTag(name) && !locales.contains(name)) {
                locales.add(name);
            }
        }
        if (locales.isEmpty()) {
            return DataResult.error(FILE + ", row 1: the header has no language column, such as en or de, after "
                    + "\"key\"");
        }
        return this.read(files, startingWith(locales));
    }

    /**
     * Returns the table a new table starts from when it takes its languages from a file.
     *
     * @param locales the languages, the source first, each a valid locale and language tag
     * @return an empty table in these languages
     */
    @NotNull
    static TranslationTable startingWith(@NotNull final List<String> locales) {
        return TranslationTable.initial(ProjectLanguages.of(locales.getFirst(),
                locales.subList(1, locales.size()).toArray(String[]::new)));
    }

    /**
     * Tells whether the first line of a file looks like the header this format writes.
     *
     * @param head the head of the file
     * @return {@code true} if the first cell is {@code key}, quoted or not
     */
    static boolean looksLikeHeader(@NotNull final FileHead head) {
        final String line = head.firstLine();
        return line.equals(KEY) || line.startsWith(KEY + ",") || line.equals("\"" + KEY + "\"")
                || line.startsWith("\"" + KEY + "\",");
    }

    /**
     * Applies table rows, the first of them the header, to the current table as described on {@link CsvFormat}.
     *
     * @param rows    the rows, at least the header
     * @param current the current table
     * @param where   returns the beginning of a message about the row of an index, such as
     *                {@code translations.csv, row 2: }, and about the whole table for -1
     * @return the updated table, or an error naming the row and the problem
     */
    @NotNull
    static DataResult<TranslationTable> apply(@NotNull final List<List<String>> rows,
                                              @NotNull final TranslationTable current,
                                              @NotNull final IntFunction<String> where) {
        final List<String> header = rows.getFirst();
        final DataResult<Columns> checked = checkHeader(header, current);
        if (checked.isError()) {
            return DataResult.error(where.apply(0) + checked.error().orElse(""));
        }
        final Columns columns = checked.result().orElseThrow();
        final Map<String, TranslationTable.Entry> entries = new LinkedHashMap<>();
        for (final TranslationTable.Entry entry : current.entries()) {
            entries.put(entry.key(), entry);
        }
        final Set<String> seen = new HashSet<>();
        for (int rowIndex = 1; rowIndex < rows.size(); rowIndex++) {
            final List<String> row = rows.get(rowIndex);
            final String at = where.apply(rowIndex);
            if (row.stream().allMatch(String::isEmpty)) {
                continue;
            }
            if (row.size() != header.size()) {
                return DataResult.error(at + "the row has " + row.size() + " cells, the header has "
                        + header.size());
            }
            final String key = row.getFirst();
            if (!TranslationTable.isValidKey(key)) {
                return DataResult.error(at + "invalid key \"" + key + "\"; use 1 to "
                        + TranslationTable.MAX_KEY_LENGTH + " ASCII letters, digits and . _ - : /");
            }
            if (!seen.add(key)) {
                return DataResult.error(at + "the key " + key + " appears twice");
            }
            final DataResult<TranslationTable.Entry> applied = applyRow(entries.get(key), key, header, row, columns,
                    current.sourceLocale());
            if (applied.isError()) {
                return DataResult.error(at + applied.error().orElse(""));
            }
            entries.put(key, applied.result().orElseThrow());
        }
        try {
            return DataResult.success(current.withEntries(List.copyOf(entries.values())));
        } catch (final IllegalArgumentException exception) {
            return DataResult.error(where.apply(-1) + exception.getMessage());
        }
    }

    /**
     * Checks the header against the current table.
     *
     * @param header  the header row
     * @param current the current table
     * @return the positions of the optional columns, or an error naming the problem
     */
    @NotNull
    private static DataResult<Columns> checkHeader(@NotNull final List<String> header,
                                                   @NotNull final TranslationTable current) {
        if (!header.getFirst().equals(KEY)) {
            return DataResult.error("the first column must be \"key\", not \"" + header.getFirst() + "\"");
        }
        int note = -1;
        int speaker = -1;
        int maxLength = -1;
        final Set<Integer> contributed = new HashSet<>();
        final Set<String> columns = new HashSet<>();
        for (int column = 1; column < header.size(); column++) {
            final String name = header.get(column);
            if (!columns.add(name)) {
                return DataResult.error("the column \"" + name + "\" appears twice");
            }
            switch (name) {
                case NOTE -> note = column;
                case SPEAKER -> speaker = column;
                case MAX_LENGTH -> maxLength = column;
                default -> {
                    if (isContributed(name)) {
                        contributed.add(column);
                    } else if (!current.locales().contains(name)) {
                        return DataResult.error("the column \"" + name + "\" is not a locale of the table "
                                + current.locales() + "; add the locale in Parison first");
                    }
                }
            }
        }
        return DataResult.success(new Columns(note, speaker, maxLength, Set.copyOf(contributed)));
    }

    /**
     * Applies one row to an entry, or creates the entry.
     *
     * @param existing     the entry with the row's key, or {@code null} if there is none
     * @param key          the key of the row
     * @param header       the header row
     * @param row          the row
     * @param columns      the positions of the optional columns
     * @param sourceLocale the source locale of the table
     * @return the updated entry, with the id and the unknown fields of {@code existing}, or a new entry; or an error
     *         naming a cell that cannot be read
     */
    @NotNull
    private static DataResult<TranslationTable.Entry> applyRow(@Nullable final TranslationTable.Entry existing,
                                                               @NotNull final String key,
                                                               @NotNull final List<String> header,
                                                               @NotNull final List<String> row,
                                                               @NotNull final Columns columns,
                                                               @NotNull final String sourceLocale) {
        TranslationTable.Entry entry = existing == null
                ? TranslationTable.Entry.create(key, Map.of(), Optional.empty())
                : existing;
        if (columns.note() >= 0) {
            entry = entry.withNote(Optional.of(row.get(columns.note())));
        }
        if (columns.speaker() >= 0) {
            final String speaker = row.get(columns.speaker());
            if (!speaker.isEmpty() && !TranslationTable.isValidSpeaker(speaker)) {
                return DataResult.error("invalid speaker \"" + speaker + "\"; use 1 to "
                        + TranslationTable.MAX_SPEAKER_LENGTH + " characters without line breaks or tabs");
            }
            entry = entry.withSpeaker(Optional.of(speaker));
        }
        if (columns.maxLength() >= 0) {
            final DataResult<OptionalInt> maxLength = maxLength(row.get(columns.maxLength()));
            if (maxLength.isError()) {
                return DataResult.error(maxLength.error().orElse(""));
            }
            entry = entry.withMaxLength(maxLength.result().orElseThrow());
        }
        return DataResult.success(applyTexts(entry, header, row, columns, sourceLocale));
    }

    /**
     * Applies the text cells of a row to an entry, as described on {@link CsvFormat}.
     *
     * @param entry        the entry
     * @param header       the header row
     * @param row          the row
     * @param columns      the positions of the optional columns
     * @param sourceLocale the source locale of the table
     * @return the entry with the row's texts
     */
    @NotNull
    private static TranslationTable.Entry applyTexts(@NotNull final TranslationTable.Entry entry,
                                                     @NotNull final List<String> header,
                                                     @NotNull final List<String> row,
                                                     @NotNull final Columns columns,
                                                     @NotNull final String sourceLocale) {
        final Map<String, String> cells = new LinkedHashMap<>();
        for (int column = 1; column < header.size(); column++) {
            if (columns.isLocale(column)) {
                cells.put(header.get(column), row.get(column));
            }
        }
        final TranslationTable.Text oldSource = entry.texts().get(sourceLocale);
        final String newSourceText = cells.containsKey(sourceLocale) ? cells.get(sourceLocale)
                : oldSource == null ? "" : oldSource.text();
        final Optional<String> newBasis = newSourceText.isEmpty() ? Optional.empty()
                : Optional.of(TextHash.of(newSourceText));
        final boolean sourceChanged = oldSource != null && !oldSource.text().equals(newSourceText);
        final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>();
        for (final Map.Entry<String, TranslationTable.Text> text : entry.texts().entrySet()) {
            final TranslationTable.Text old = text.getValue();
            // A translation of unknown basis counted as written against the old source; after a change it is not.
            texts.put(text.getKey(), sourceChanged && !text.getKey().equals(sourceLocale) && old.basis().isEmpty()
                    ? withBasis(old, TextHash.of(oldSource.text())) : old);
        }
        for (final Map.Entry<String, String> cell : cells.entrySet()) {
            final String locale = cell.getKey();
            final String value = cell.getValue();
            final TranslationTable.Text old = texts.get(locale);
            final Optional<String> basis = locale.equals(sourceLocale) ? Optional.empty() : newBasis;
            if (value.isEmpty()) {
                texts.remove(locale);
            } else if (old == null) {
                texts.put(locale, TranslationTable.Text.of(value).edited(value, basis, false));
            } else if (!old.text().equals(value)) {
                texts.put(locale, old.edited(value, basis, false));
            }
        }
        final Map<String, String> earlierSources = new LinkedHashMap<>(entry.earlierSources());
        if (sourceChanged) {
            earlierSources.putIfAbsent(TextHash.of(oldSource.text()), oldSource.text());
        }
        return entry.withTexts(texts).withEarlierSources(earlierSources);
    }

    /**
     * Returns a copy of a text with another basis and everything else kept.
     *
     * @param text  the text
     * @param basis the new basis
     * @return the copy
     */
    @NotNull
    private static TranslationTable.Text withBasis(@NotNull final TranslationTable.Text text,
                                                   @NotNull final String basis) {
        return new TranslationTable.Text(text.text(), Optional.of(basis), text.draft(), text.approved(),
                text.dismissed(), text.returned(), text.unknownFields());
    }

    /**
     * Reads the cell of the maximum length column.
     *
     * @param cell the cell
     * @return the maximum length, empty for an empty cell, or an error naming the problem
     */
    @NotNull
    private static DataResult<OptionalInt> maxLength(@NotNull final String cell) {
        if (cell.isEmpty()) {
            return DataResult.success(OptionalInt.empty());
        }
        final String limit = Integer.toString(TranslationTable.MAX_LENGTH_LIMIT);
        if (cell.length() > limit.length() || !cell.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return DataResult.error("invalid max_length \"" + cell + "\"; use a whole number from 1 to " + limit);
        }
        final int value = Integer.parseInt(cell);
        if (value < 1 || value > TranslationTable.MAX_LENGTH_LIMIT) {
            return DataResult.error("invalid max_length \"" + cell + "\"; use a whole number from 1 to " + limit);
        }
        return DataResult.success(OptionalInt.of(value));
    }

    /**
     * The positions of the columns of a file that are not locales.
     *
     * @param note        the index of the note column, or -1 if there is none
     * @param speaker     the index of the speaker column, or -1 if there is none
     * @param maxLength   the index of the maximum length column, or -1 if there is none
     * @param contributed the indexes of the contributed columns, which reading ignores
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Columns(int note, int speaker, int maxLength, @NotNull Set<Integer> contributed) {

        /**
         * Tells whether a column after the key column is a locale.
         *
         * @param column the index of the column
         * @return {@code false} for the note, speaker, maximum length and contributed columns
         */
        boolean isLocale(final int column) {
            return column != this.note && column != this.speaker && column != this.maxLength
                    && !this.contributed.contains(column);
        }
    }

    /**
     * A contributed column as the file writes it.
     *
     * @param name   the header in the file, {@code <module id>:<header>}
     * @param values the cells, one per entry in the table's order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Column(@NotNull String name, @NotNull List<String> values) {
    }
}
