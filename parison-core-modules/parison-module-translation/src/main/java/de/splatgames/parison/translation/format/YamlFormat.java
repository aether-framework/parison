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
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.text.TreeText;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.ActiveRows;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Exports a translation table as one YAML file per locale, the layout game engines and i18n libraries read.
 *
 * <h2>Layout</h2>
 * One file per locale, named {@code <locale>.yaml}, in the table's locale order. Each file is a flat mapping from key
 * to text, in the table's entry order, with only the entries that have a text in that locale; a locale without texts
 * is an empty mapping. Keys stay flat: {@code menu.start} is one key, not {@code start} nested in {@code menu}. Notes
 * are not exported. The text follows {@link TreeText#yaml(tools.jackson.databind.JsonNode)}: every string is quoted.
 *
 * <p>Every text is exported whatever its state, drafts and outdated translations included: a game that shows an older
 * line is better than one that shows a key. Only a text whose document is in the trash is left out: the game no longer
 * has what would show it. Reading the files back keeps such an entry as it is.
 *
 * <p>The format writes a directory, also for a table with one locale, so a table keeps its place in an archive when a
 * language is added.
 *
 * <h2>Reading back</h2>
 * Each file {@code <locale>.yaml} or {@code <locale>.yml} is a mapping from key to text; a nested mapping stands for
 * keys joined by dots, so {@code menu: {start: Start}} is the key {@code menu.start}, as many i18n libraries write it.
 * Texts are strings, numbers or booleans, taken as written; a {@code null} value is no text. Every file's locale must
 * be a locale of the table. The files are then applied as {@link CsvFormat} applies a table with one column per file:
 * a key the table has keeps its id and everything the files do not carry, a text equal to the current one changes
 * nothing, a key that one file of the set leaves out loses its text in that file's locale, a key no file mentions
 * stays unchanged, and a new key adds an entry. Every problem is an error naming the file or the key.
 *
 * <h2>Bringing files in</h2>
 * The format recognizes a directory whose files are all {@code <locale>.yaml} or {@code <locale>.yml}, such as
 * {@code Dialogue/en.yaml} and {@code Dialogue/de.yaml}, as one table named after the directory. A new table takes its
 * languages from the files; its source is the locale with the most keys, the alphabetically first of them on a tie,
 * and the others follow in alphabetical order.
 *
 * <p>The format is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class YamlFormat implements DocumentFormat<TranslationTable> {

    /**
     * The name of the format.
     */
    public static final String NAME = "yaml-per-locale";

    /**
     * Creates the format.
     */
    public YamlFormat() {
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
     * @return {@code YAML (one file per language)}
     */
    @NotNull
    @Override
    public String displayName() {
        return "YAML (one file per language)";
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
        return Map.of("de", "YAML (eine Datei je Sprache)", "ja", "YAML（言語ごとに1ファイル）");
    }

    /**
     * Returns what the format is for.
     *
     * @return the description in English
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("One file per language with each key and its text, as game engines read them");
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
        return Map.of("de", "Eine Datei je Sprache mit jedem Schlüssel und seinem Text, so wie Spiel-Engines sie lesen",
                "ja", "言語ごとに、キーとテキストを並べたファイル。ゲームエンジンが読み込む形式です");
    }

    /**
     * Writes one file per locale.
     *
     * @param content the table
     * @return the files, in the table's locale order
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final TranslationTable content) {
        final FileSet.Builder files = FileSet.builder();
        final List<TranslationTable.Entry> entries = ActiveRows.of(content);
        for (final String locale : content.locales()) {
            final ObjectNode mapping = (ObjectNode) JsonNodeOps.INSTANCE.emptyMap();
            for (final TranslationTable.Entry entry : entries) {
                final TranslationTable.Text text = entry.texts().get(locale);
                if (text != null) {
                    mapping.put(entry.key(), text.text());
                }
            }
            files.text(locale + ".yaml", TreeText.yaml(mapping));
        }
        return files.build();
    }

    /**
     * Declares that the format writes a directory, one file per locale.
     *
     * @return {@link ExportShape#directory()}
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.directory();
    }

    /**
     * Recognizes a directory of locale files.
     *
     * @return directories whose files are all {@code <locale>.yaml} or {@code <locale>.yml}
     */
    @NotNull
    @Override
    public Optional<FileRecognition> recognition() {
        return Optional.of(FileRecognition.directoryOf(path -> localeOf(path) != null));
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
     * Applies the locale files to the current table as described on {@link YamlFormat}.
     *
     * @param files   the files
     * @param current the current table
     * @return the updated table, or an error naming the file or key and the problem
     */
    @NotNull
    @Override
    public DataResult<TranslationTable> read(@NotNull final FileSet files, @NotNull final TranslationTable current) {
        final DataResult<Map<String, Map<String, String>>> parsed = parse(files);
        if (parsed.isError()) {
            return DataResult.error(parsed.error().orElse(""));
        }
        final Map<String, Map<String, String>> byLocale = parsed.result().orElseThrow();
        for (final String locale : byLocale.keySet()) {
            if (!current.locales().contains(locale)) {
                return DataResult.error(locale + ".yaml: " + locale + " is not a locale of the table "
                        + current.locales() + "; add the locale in Parison first");
            }
        }
        final List<String> locales = new ArrayList<>(byLocale.keySet());
        locales.sort(Comparator.comparingInt(current.locales()::indexOf));
        final List<String> keys = new ArrayList<>();
        for (final String locale : locales) {
            for (final String key : byLocale.get(locale).keySet()) {
                if (!keys.contains(key)) {
                    keys.add(key);
                }
            }
        }
        final List<List<String>> rows = new ArrayList<>();
        final List<String> header = new ArrayList<>();
        header.add("key");
        header.addAll(locales);
        rows.add(header);
        for (final String key : keys) {
            final List<String> row = new ArrayList<>();
            row.add(key);
            for (final String locale : locales) {
                row.add(byLocale.get(locale).getOrDefault(key, ""));
            }
            rows.add(row);
        }
        return CsvFormat.apply(rows, current, row -> row <= 0 ? "" : "key " + keys.get(row - 1) + ": ");
    }

    /**
     * Reads locale files someone brings into a project into a new table, which takes its languages from the files.
     *
     * @param files   the locale files
     * @param initial the initial content of a new table, whose languages the files replace
     * @return the new table, or an error naming the file or key and the problem
     */
    @NotNull
    @Override
    public DataResult<TranslationTable> readNew(@NotNull final FileSet files, @NotNull final TranslationTable initial) {
        final DataResult<Map<String, Map<String, String>>> parsed = parse(files);
        if (parsed.isError()) {
            return DataResult.error(parsed.error().orElse(""));
        }
        final Map<String, Map<String, String>> byLocale = parsed.result().orElseThrow();
        if (byLocale.isEmpty()) {
            return DataResult.error("There is no file <locale>.yaml, such as en.yaml");
        }
        final List<String> locales = new ArrayList<>(byLocale.keySet());
        locales.sort(Comparator.naturalOrder());
        final String source = locales.stream().max(Comparator.comparingInt((String locale) -> byLocale.get(locale)
                .size()).thenComparing(Comparator.<String>reverseOrder())).orElseThrow();
        locales.remove(source);
        locales.addFirst(source);
        return this.read(files, CsvFormat.startingWith(locales));
    }

    /**
     * Returns the locale a file of the format stands for.
     *
     * @param path the file's path
     * @return the locale, or {@code null} if the path is not {@code <locale>.yaml} or {@code <locale>.yml} for a
     *         valid locale that is a language tag
     */
    @Nullable
    private static String localeOf(@NotNull final String path) {
        final String stem;
        if (path.endsWith(".yaml")) {
            stem = path.substring(0, path.length() - ".yaml".length());
        } else if (path.endsWith(".yml")) {
            stem = path.substring(0, path.length() - ".yml".length());
        } else {
            return null;
        }
        return TranslationTable.isValidLocale(stem) && ProgressFacet.isLanguageTag(stem) ? stem : null;
    }

    /**
     * Parses the locale files into texts by key, per locale.
     *
     * @param files the files
     * @return the texts by key per locale, in file order; or an error naming the file and the problem
     */
    @NotNull
    private static DataResult<Map<String, Map<String, String>>> parse(@NotNull final FileSet files) {
        final Map<String, Map<String, String>> byLocale = new LinkedHashMap<>();
        for (final String path : files.paths()) {
            final String locale = localeOf(path);
            if (locale == null) {
                return DataResult.error(path + " is not a file <locale>.yaml, such as en.yaml");
            }
            if (byLocale.containsKey(locale)) {
                return DataResult.error(path + ": the locale " + locale + " has two files");
            }
            final DataResult<JsonNode> tree = TreeText.parseYaml(Objects.requireNonNull(files.text(path)));
            if (tree.isError()) {
                return DataResult.error(path + " is not valid YAML: " + tree.error().orElse(""));
            }
            final JsonNode root = tree.result().orElseThrow();
            final Map<String, String> texts = new LinkedHashMap<>();
            if (!root.isNull()) {
                if (!root.isObject()) {
                    return DataResult.error(path + " is not a mapping from keys to texts");
                }
                final String problem = flatten("", root, texts);
                if (problem != null) {
                    return DataResult.error(path + ": " + problem);
                }
            }
            byLocale.put(locale, texts);
        }
        return DataResult.success(byLocale);
    }

    /**
     * Collects the texts of a mapping, joining the keys of nested mappings with dots.
     *
     * @param prefix the keys above, joined and followed by a dot, or empty at the top
     * @param node   the mapping
     * @param texts  receives the texts by key
     * @return a problem, or {@code null} if the mapping is fine
     */
    @Nullable
    private static String flatten(@NotNull final String prefix,
                                  @NotNull final JsonNode node,
                                  @NotNull final Map<String, String> texts) {
        for (final Map.Entry<String, JsonNode> property : node.properties()) {
            final String key = prefix + property.getKey();
            final JsonNode value = property.getValue();
            if (value.isObject()) {
                final String problem = flatten(key + ".", value, texts);
                if (problem != null) {
                    return problem;
                }
            } else if (value.isString() || value.isNumber() || value.isBoolean()) {
                if (texts.put(key, value.asString()) != null) {
                    return "the key " + key + " appears twice";
                }
            } else if (!value.isNull()) {
                return "the value of " + key + " is a list; use a text";
            }
        }
        return null;
    }
}
