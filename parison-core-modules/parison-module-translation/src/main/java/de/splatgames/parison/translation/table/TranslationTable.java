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

package de.splatgames.parison.translation.table;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.translation.TranslationData;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.SpeakerRef;
import de.splatgames.parison.translation.api.owned.AsideReason;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The content of a translation document: the locales of a project, the text of every translation key in them, and
 * the state of every translation.
 *
 * <p>Each entry has an immutable {@linkplain Entry#id() id} and a {@linkplain Entry#key() key}. Other documents refer
 * to an entry by its id, so the key can be renamed without breaking them; exports and games use the key.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>{@code locales} is not empty, has no duplicates, and every locale is valid by {@link #isValidLocale(String)};
 *       its order is the column order users see. Language tags do not distinguish case, so two locales that differ
 *       only in case, such as {@code pt-BR} and {@code pt-br}, are duplicates;</li>
 *   <li>{@code sourceLocale} is one of the locales, written exactly as in {@code locales}: the language texts are
 *       written in first;</li>
 *   <li>entry ids are valid {@link StableIds} and distinct, entry keys are valid by {@link #isValidKey(String)} and
 *       distinct;</li>
 *   <li>every text belongs to one of the locales, written exactly as in {@code locales};</li>
 *   <li>the source text of an entry has no {@linkplain Text#basis() basis}: only a translation is written against a
 *       source.</li>
 * </ul>
 * The constructor rejects a table that breaks a rule with an {@link IllegalArgumentException} naming it, so decoded or
 * imported data is checked as well. {@link Entry} and {@link Text} check their own rules.
 *
 * <h2>State</h2>
 * Every translation is in one {@link TextState}, which {@link #state(Entry, String)} derives from the stored fields:
 * a translation whose {@linkplain Text#basis() basis} differs from the {@linkplain TextHash hash} of the current
 * source text is outdated, an approval holds only while {@linkplain Text#approved() its hash} equals the hash of the
 * text, and {@link TranslationChecks} finds what is likely wrong. Nothing of this is stored twice: changing a source
 * text outdates its translations by itself, and changing it back makes them current again.
 *
 * <p>The constructor keeps {@linkplain Entry#earlierSources() earlier source texts} only while a translation still
 * refers to them: an entry keeps exactly the hashes some translation's basis names that differ from the hash of the
 * current source text, so the table never carries a source text nobody needs.
 *
 * <h2>Stored form and unknown fields</h2>
 * {@link #CODEC} stores a table as a map of {@code sourceLocale}, {@code locales}, {@code entries} and, when it is
 * {@code true}, {@code review}. An entry is a map of {@code id}, {@code key}, {@code texts} and, when present,
 * {@code note}, {@code speaker}, {@code maxLength}, {@code earlierSources}, {@code contributions}, the data other
 * modules keep on the entry as {@link ContributedPayload}s, {@code owner}, {@code speakerRef}, a {@link SpeakerRef}
 * to the document that speaks the entry, and {@code context}. An owner is a map of {@code document}, {@code slot},
 * {@code module} and, only for a row that is set aside, {@code aside}, the list of its reasons among
 * {@code slot-gone}, {@code owner-trashed} and {@code owner-removed}. A text is a map of {@code text} and,
 * when present, {@code basis}, {@code draft} (only ever {@code true}), {@code approved}, {@code dismissed} and
 * {@code returned}:
 * <pre>{@code
 * {"sourceLocale": "en", "locales": ["en", "de"], "review": true, "entries": [
 *   {"id": "019a0000-0000-7000-8000-000000000001", "key": "shout_fire",
 *    "texts": {"en": {"text": "Fire!"},
 *              "de": {"text": "Feuer frei!", "basis": "685d84c2e78e8ec9", "approved": "41a0ce9a2fa6d44b"}},
 *    "speaker": "Mira", "maxLength": 12}]}
 * }</pre>
 * A missing {@code locales}, {@code entries} or {@code texts} reads as empty, a missing optional field as absent, a
 * {@code false} {@code review} or {@code draft} as absent and an empty {@code dismissed} list as none; a {@code null}
 * is never a value. Fields the table, an entry or a text does not know are kept in {@link #unknownFields()},
 * {@link Entry#unknownFields()} and {@link Text#unknownFields()} and written back after the known fields, in the order
 * they were read, so data that a newer version of the module wrote passes through this one unchanged. A stored table
 * with a {@code glossary} field this version does not know decodes to a table whose {@code unknownFields()} is
 * {@code {glossary=[...]}}, and encodes back to the same map.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param sourceLocale  the locale texts are written in first, for example {@code en}
 * @param locales       the locales in display order
 * @param entries       the entries in display order
 * @param review        whether translations must be approved to count as done
 * @param unknownFields the stored fields of the table this version does not know, by name, in the order they were
 *                      read; empty for a table made in code
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TranslationModule
 * @see TranslationData
 */
public record TranslationTable(@NotNull String sourceLocale,
                               @NotNull @Unmodifiable List<String> locales,
                               @NotNull @Unmodifiable List<Entry> entries,
                               boolean review,
                               @NotNull @Unmodifiable Map<String, JsonNode> unknownFields) {

    /**
     * The maximum number of characters of a key.
     */
    public static final int MAX_KEY_LENGTH = 200;

    /**
     * The maximum number of code points of a speaker.
     */
    public static final int MAX_SPEAKER_LENGTH = 100;

    /**
     * The largest maximum length an entry can declare, in code points.
     */
    public static final int MAX_LENGTH_LIMIT = 10_000;

    /**
     * The codec of the stored form, described on {@link TranslationTable}.
     *
     * <p>A table that breaks a rule fails decoding with the constructor's message, after
     * {@code TranslationTable rejected the decoded values: }. The locales are checked before the entries are read, so
     * a table whose locales and entries are both broken reports its locales. A text that is not a map, or whose
     * fields have the wrong type, fails with {@code Invalid text object}.
     */
    public static final Codec<TranslationTable> CODEC = new TableCodec();

    /**
     * The fields of the stored table that {@link #CODEC} reads itself.
     */
    static final Set<String> TABLE_FIELDS = Set.of("sourceLocale", "locales", "entries", "review");

    /**
     * The fields of a stored entry that {@link #CODEC} reads itself.
     */
    static final Set<String> ENTRY_FIELDS = Set.of("id", "key", "texts", "note", "speaker", "maxLength",
            "earlierSources", "contributions", "owner", "speakerRef", "context");

    /**
     * The fields of a stored entry an unknown field may not have: those of {@link #ENTRY_FIELDS} but
     * {@code contributions}, which an entry keeps as an unknown field, as it was stored, when it does not read as a
     * list of payloads of distinct types.
     */
    static final Set<String> ENTRY_FIELDS_NOT_KEPT = Set.of("id", "key", "texts", "note", "speaker", "maxLength",
            "earlierSources", "owner", "speakerRef", "context");

    /**
     * The fields of a stored text that {@link #CODEC} reads itself.
     */
    static final Set<String> TEXT_FIELDS = Set.of("text", "basis", "draft", "approved", "dismissed", "returned");

    /**
     * Validates the table, copies the lists and the unknown fields, and prunes the earlier source texts nobody refers
     * to.
     *
     * @throws NullPointerException if a component is {@code null}, a list contains {@code null}, or
     *                              {@code unknownFields} has a {@code null} name or value
     * @throws IllegalArgumentException if the table breaks one of the rules described on {@link TranslationTable},
     *                                  or {@code unknownFields} names a field the table knows
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TranslationTable {
        Objects.requireNonNull(sourceLocale, "sourceLocale");
        locales = List.copyOf(Objects.requireNonNull(locales, "locales"));
        final Set<String> knownLocales = checkLocales(sourceLocale, locales);
        final Set<String> ids = new HashSet<>();
        final Set<String> keys = new HashSet<>();
        final List<Entry> pruned = new ArrayList<>();
        for (final Entry entry : Objects.requireNonNull(entries, "entries")) {
            Objects.requireNonNull(entry, "entry");
            if (!ids.add(entry.id())) {
                throw new IllegalArgumentException("The entry id " + entry.id() + " is used twice");
            }
            if (!keys.add(entry.key())) {
                throw new IllegalArgumentException("The key " + entry.key() + " is used twice");
            }
            for (final String locale : entry.texts().keySet()) {
                if (!knownLocales.contains(locale)) {
                    throw new IllegalArgumentException("The entry " + entry.key() + " has a text in " + locale
                            + ", which is not one of the locales " + locales);
                }
            }
            final Text source = entry.texts().get(sourceLocale);
            if (source != null && source.basis().isPresent()) {
                throw new IllegalArgumentException("The source text of the key " + entry.key() + " has a basis; "
                        + "only a translation is written against a source");
            }
            pruned.add(pruneEarlierSources(entry, sourceLocale));
        }
        entries = new EntryList(pruned);
        unknownFields = copyUnknownFields(unknownFields, TABLE_FIELDS, "TranslationTable");
    }

    /**
     * Creates a table without reviews and without unknown fields.
     *
     * @param sourceLocale the locale texts are written in first, for example {@code en}
     * @param locales      the locales in display order
     * @param entries      the entries in display order
     * @throws NullPointerException if an argument is {@code null} or a list contains {@code null}
     * @throws IllegalArgumentException if the table breaks one of the rules described on {@link TranslationTable}
     */
    public TranslationTable(@NotNull final String sourceLocale,
                            @NotNull final List<String> locales,
                            @NotNull final List<Entry> entries) {
        this(sourceLocale, locales, entries, false, Map.of());
    }

    /**
     * Returns the content of a new translation document: English as the only locale, no entries, no reviews.
     *
     * @return an empty table
     */
    @NotNull
    @Contract("-> new")
    public static TranslationTable empty() {
        return new TranslationTable("en", List.of("en"), List.of());
    }

    /**
     * Returns the content of a new translation document in a project with the given languages: exactly the project's
     * languages as locales, in the project's order, and the project's source language as the source locale, or its
     * first language if it names none.
     *
     * @param project the project's languages
     * @return {@link #empty()} if the project has no languages, else an empty table in the project's languages
     * @throws NullPointerException     if {@code project} is {@code null}
     * @throws IllegalArgumentException if a language does not yield a valid locale
     */
    @NotNull
    public static TranslationTable initial(@NotNull final ProjectLanguages project) {
        Objects.requireNonNull(project, "project");
        if (project.isEmpty()) {
            return empty();
        }
        final String first = asLocale(project.languages().getFirst());
        return new TranslationTable(first, List.of(first), List.of()).withLanguages(project);
    }

    /**
     * Tells whether a text is a valid locale.
     *
     * <p>A locale is a simplified BCP 47 language tag: a language of two or three lower-case letters, followed by any
     * number of subtags of two to eight ASCII letters or digits, each after a hyphen, for example {@code en},
     * {@code pt-BR} or {@code zh-Hant-TW}.
     *
     * @param locale the text to check
     * @return {@code true} if {@code locale} is a valid locale
     * @throws NullPointerException if {@code locale} is {@code null}
     */
    public static boolean isValidLocale(@NotNull final String locale) {
        final String[] parts = Objects.requireNonNull(locale, "locale").split("-", -1);
        if (parts[0].length() < 2 || parts[0].length() > 3 || !parts[0].chars().allMatch(c -> c >= 'a' && c <= 'z')) {
            return false;
        }
        for (int index = 1; index < parts.length; index++) {
            final String part = parts[index];
            if (part.length() < 2 || part.length() > 8 || !part.chars().allMatch(c -> (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9'))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tells whether a text is a valid translation key.
     *
     * <p>A key has 1 to {@value #MAX_KEY_LENGTH} characters: ASCII letters, digits and {@code . _ - : /}. Keys are
     * flat: a dot is part of the key, not a level of nesting, so {@code menu.start} and {@code menu} can coexist.
     *
     * @param key the text to check
     * @return {@code true} if {@code key} is a valid key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    public static boolean isValidKey(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        if (key.isEmpty() || key.length() > MAX_KEY_LENGTH) {
            return false;
        }
        return key.chars().allMatch(c -> (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                || c == '.' || c == '_' || c == '-' || c == ':' || c == '/');
    }

    /**
     * Tells whether a text is a valid speaker: 1 to {@value #MAX_SPEAKER_LENGTH} code points and no control character
     * (Unicode category Cc, such as a line feed or a tab).
     *
     * @param speaker the text to check
     * @return {@code true} if {@code speaker} is a valid speaker
     * @throws NullPointerException if {@code speaker} is {@code null}
     */
    public static boolean isValidSpeaker(@NotNull final String speaker) {
        Objects.requireNonNull(speaker, "speaker");
        final int length = speaker.codePointCount(0, speaker.length());
        return length >= 1 && length <= MAX_SPEAKER_LENGTH
                && speaker.codePoints().noneMatch(c -> Character.getType(c) == Character.CONTROL);
    }

    /**
     * Tells whether a text counts as missing: absent, empty, or only white space by
     * {@link Character#isWhitespace(int)}.
     *
     * <p>A no-break space (U+00A0, U+2007, U+202F) is not white space in that definition, so a text of only no-break
     * spaces is a text.
     *
     * @param text the text, or {@code null} for none
     * @return {@code true} if the text is missing
     */
    @Contract(value = "null -> true", pure = true)
    public static boolean isMissing(@Nullable final Text text) {
        return text == null || text.text().isBlank();
    }

    /**
     * Returns the stored fields of the table this version does not know.
     *
     * @return the fields by name, in the order they were read; each value is a copy, so changing it changes neither
     *         this table nor what {@link #CODEC} writes
     */
    @NotNull
    @Unmodifiable
    @Override
    public Map<String, JsonNode> unknownFields() {
        return copyUnknownFields(this.unknownFields, TABLE_FIELDS, "TranslationTable");
    }

    /**
     * Returns a copy of this table with other entries.
     *
     * @param newEntries the entries in display order
     * @return the table with the same locales, review setting and unknown fields
     * @throws NullPointerException if {@code newEntries} is {@code null} or contains {@code null}
     * @throws IllegalArgumentException if the table breaks one of the rules described on {@link TranslationTable}
     */
    @NotNull
    @Contract("_ -> new")
    public TranslationTable withEntries(@NotNull final List<Entry> newEntries) {
        return new TranslationTable(this.sourceLocale, this.locales, newEntries, this.review, this.unknownFields);
    }

    /**
     * Returns the entry with the given key.
     *
     * @param key the key
     * @return the entry, or empty if no entry has that key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public Optional<Entry> entry(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        return this.entries.stream().filter(entry -> entry.key().equals(key)).findFirst();
    }

    /**
     * Returns the entry with the given id, without walking the table.
     *
     * @param id the id, which stays when the key changes
     * @return the entry, or empty if no entry has that id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<Entry> row(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        // The constructor keeps the entries in such a list, whatever it was given.
        return ((EntryList) this.entries).withId(id);
    }

    /**
     * Returns the hash of an entry's current source text, which a current translation has as its
     * {@linkplain Text#basis() basis}.
     *
     * @param entry the entry
     * @return the hash, or empty if the entry has no source text
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    @NotNull
    public Optional<String> sourceHash(@NotNull final Entry entry) {
        final Text source = Objects.requireNonNull(entry, "entry").texts().get(this.sourceLocale);
        return source == null ? Optional.empty() : Optional.of(TextHash.of(source.text()));
    }

    /**
     * Returns the failed checks of an entry's text in one locale.
     *
     * <p>A translation is checked against the source text with {@link TranslationChecks#target}, the source text
     * alone with {@link TranslationChecks#source}. Dismissed warnings are listed as well; {@link #state} leaves them
     * out.
     *
     * @param entry  the entry
     * @param locale one of the table's locales
     * @return the failed checks in the order of {@link TranslationChecks.Check}, empty if the text is missing or
     *         passes every check
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code locale} is not one of the table's locales
     */
    @NotNull
    @Unmodifiable
    public List<TranslationChecks.Finding> checks(@NotNull final Entry entry, @NotNull final String locale) {
        requireLocale(locale);
        final Text text = Objects.requireNonNull(entry, "entry").texts().get(locale);
        if (isMissing(text)) {
            return List.of();
        }
        if (locale.equals(this.sourceLocale)) {
            return TranslationChecks.source(text.text(), entry.maxLength());
        }
        final Text source = entry.texts().get(this.sourceLocale);
        return TranslationChecks.target(source == null ? null : source.text(), text.text(), entry.maxLength());
    }

    /**
     * Returns the state of an entry's text in one locale.
     *
     * <p>The first of these that applies is the state of a translation:
     * <ol>
     *   <li>{@link TextState#MISSING}: the text is {@linkplain #isMissing(Text) missing};</li>
     *   <li>{@link TextState#PROBLEM}: the source text is missing;</li>
     *   <li>{@link TextState#OUTDATED}: the text has a basis, and it differs from {@link #sourceHash(Entry)};</li>
     *   <li>{@link TextState#PROBLEM}: a {@linkplain #checks check} fails with an error, or with a warning whose id is
     *       not in {@link Text#dismissed()};</li>
     *   <li>{@link TextState#DRAFT}: the text is a {@linkplain Text#draft() draft};</li>
     *   <li>{@link TextState#REVIEW}: the table asks for {@linkplain #review() reviews} and the text is not
     *       {@linkplain Text#isApproved() approved};</li>
     *   <li>{@link TextState#DONE} otherwise.</li>
     * </ol>
     * The source text itself is never outdated and never waits for a review: it is missing, a problem when its length
     * warning is not dismissed, a draft, or done.
     *
     * @param entry  the entry
     * @param locale one of the table's locales
     * @return the state
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code locale} is not one of the table's locales
     */
    @NotNull
    public TextState state(@NotNull final Entry entry, @NotNull final String locale) {
        requireLocale(locale);
        final Text text = Objects.requireNonNull(entry, "entry").texts().get(locale);
        if (isMissing(text)) {
            return TextState.MISSING;
        }
        final boolean isSource = locale.equals(this.sourceLocale);
        if (!isSource) {
            final Text source = entry.texts().get(this.sourceLocale);
            if (isMissing(source)) {
                return TextState.PROBLEM;
            }
            if (text.basis().isPresent() && !text.basis().get().equals(TextHash.of(source.text()))) {
                return TextState.OUTDATED;
            }
        }
        for (final TranslationChecks.Finding finding : checks(entry, locale)) {
            if (finding.isError() || !text.dismissed().contains(finding.check().id())) {
                return TextState.PROBLEM;
            }
        }
        if (text.draft()) {
            return TextState.DRAFT;
        }
        if (!isSource && this.review && !text.isApproved()) {
            return TextState.REVIEW;
        }
        return TextState.DONE;
    }

    /**
     * Returns how far the table is translated: one facet per target locale, counted by state.
     *
     * <p>Every locale except {@link #sourceLocale()} gets a facet, in the order of {@link #locales()}; the source
     * locale is where texts are written first, so it is not translation work. Each entry counts once toward the
     * {@linkplain TextState#progressState() progress state} of its {@linkplain #state state} in the locale, so the
     * facet's {@code done} is the number of {@link TextState#DONE} texts and its total the number of entries. A locale
     * that is a well-formed language tag by {@link ProgressFacet#isLanguageTag(String)} gets a
     * {@linkplain ProgressFacet.Kind#LANGUAGE language facet}; the rare locale that passes
     * {@link #isValidLocale(String)} but is not one, such as {@code en-ab-cd}, gets a plain facet with the locale as
     * written.
     *
     * @return the facets, empty for a table with only its source locale
     */
    @NotNull
    @Unmodifiable
    public List<ProgressFacet> progress() {
        final List<ProgressFacet> facets = new ArrayList<>();
        for (final String locale : this.locales) {
            if (locale.equals(this.sourceLocale)) {
                continue;
            }
            final Map<ProgressState, Integer> breakdown = new EnumMap<>(ProgressState.class);
            for (final Entry entry : this.entries) {
                breakdown.merge(state(entry, locale).progressState(), 1, Integer::sum);
            }
            facets.add(ProgressFacet.isLanguageTag(locale)
                    ? ProgressFacet.language(locale, breakdown)
                    : ProgressFacet.of(locale, breakdown));
        }
        return List.copyOf(facets);
    }

    /**
     * Returns the languages the table works in: its locales that are well-formed language tags by
     * {@link ProgressFacet#isLanguageTag(String)}.
     *
     * <p>Nearly every locale is one; the rare locale that passes {@link #isValidLocale(String)} but is not a language
     * tag, such as {@code en-ab-cd}, stays a column of the table and is left out here, as it is a plain facet in
     * {@link #progress()}.
     *
     * @return the languages in the order of {@link #locales()}, the source locale included
     */
    @NotNull
    @Unmodifiable
    public List<String> languages() {
        return this.locales.stream().filter(ProgressFacet::isLanguageTag).toList();
    }

    /**
     * Returns this table with a project's languages taken on: every language of the project becomes a locale, and
     * no locale is removed.
     *
     * <p>A language the table already has, compared without regard to case, stays as the table writes it. Each new
     * one is added as the project writes it, with its first subtag in lower case as a locale requires, after the
     * table's locales and in the project's order, so the columns people know keep their places.
     *
     * <p>The table follows the project's {@linkplain ProjectLanguages#source() source language} only while no entry
     * has a text in any locale. Then nothing is written against the old source, so changing it changes no state; the
     * project's languages also come first, in the project's order, followed by the table's other locales, so a new
     * table starts with the project's columns. Once a text exists, the source stays: changing it would turn
     * translations into sources and sources into translations, and every basis would point at the wrong text. A
     * table that differs from the project in its source language shows it, and its people decide.
     *
     * <p>When there is nothing to add and the source stays, the table itself is returned, also for a table without
     * texts whose order differs from the project's: a language removed from the project leaves the table as it is.
     *
     * @param project the project's languages
     * @return the table with the project's languages, or this table if it has all of them and keeps its source
     * @throws NullPointerException if {@code project} is {@code null}
     * @throws IllegalArgumentException if a language of the project cannot be a locale of a table, such as a tag with
     *                                  a private-use subtag like {@code en-x-ab}; the message names it
     */
    @NotNull
    public TranslationTable withLanguages(@NotNull final ProjectLanguages project) {
        Objects.requireNonNull(project, "project");
        final Map<String, String> own = new LinkedHashMap<>();
        for (final String locale : this.locales) {
            own.put(locale.toLowerCase(Locale.ROOT), locale);
        }
        final List<String> added = new ArrayList<>();
        for (final String language : project.languages()) {
            final String key = language.toLowerCase(Locale.ROOT);
            if (!own.containsKey(key)) {
                final String locale = asLocale(language);
                added.add(locale);
                own.put(key, locale);
            }
        }
        final boolean written = this.entries.stream().anyMatch(entry -> !entry.texts().isEmpty());
        final String source = written ? this.sourceLocale : project.source()
                .map(language -> own.get(language.toLowerCase(Locale.ROOT)))
                .orElse(this.sourceLocale);
        if (added.isEmpty() && source.equals(this.sourceLocale)) {
            return this;
        }
        final List<String> locales = new ArrayList<>();
        if (written) {
            locales.addAll(this.locales);
            locales.addAll(added);
        } else {
            project.languages().forEach(language -> locales.add(own.get(language.toLowerCase(Locale.ROOT))));
            this.locales.stream().filter(locale -> !locales.contains(locale)).forEach(locales::add);
        }
        return new TranslationTable(source, locales, this.entries, this.review, this.unknownFields);
    }

    /**
     * Turns a project's language into a locale: its first subtag in lower case, the rest as written.
     *
     * @param language a well-formed language tag
     * @return the locale
     * @throws IllegalArgumentException if the result is not a valid locale by {@link #isValidLocale(String)}
     */
    @NotNull
    private static String asLocale(@NotNull final String language) {
        final int hyphen = language.indexOf('-');
        final String locale = hyphen < 0
                ? language.toLowerCase(Locale.ROOT)
                : language.substring(0, hyphen).toLowerCase(Locale.ROOT) + language.substring(hyphen);
        if (!isValidLocale(locale)) {
            throw new IllegalArgumentException("The project's language " + language + " cannot be a locale of a "
                    + "translation table; a locale is a language of two or three letters followed by subtags of two "
                    + "to eight letters or digits, such as pt-BR");
        }
        return locale;
    }

    /**
     * Throws unless a locale is one of the table's.
     *
     * @param locale the locale
     * @throws NullPointerException if {@code locale} is {@code null}
     * @throws IllegalArgumentException if it is not one of the table's locales
     */
    private void requireLocale(@NotNull final String locale) {
        if (!this.locales.contains(Objects.requireNonNull(locale, "locale"))) {
            throw new IllegalArgumentException("The table has no locale " + locale + "; its locales are "
                    + this.locales);
        }
    }

    /**
     * Keeps the earlier source texts of an entry that a translation still refers to.
     *
     * @param entry        the entry
     * @param sourceLocale the source locale of the table
     * @return {@code entry} itself if nothing is pruned, otherwise a copy with the referenced earlier sources, in
     *         their order
     */
    @NotNull
    private static Entry pruneEarlierSources(@NotNull final Entry entry, @NotNull final String sourceLocale) {
        if (entry.earlierSources().isEmpty()) {
            return entry;
        }
        final Text source = entry.texts().get(sourceLocale);
        final String current = source == null ? null : TextHash.of(source.text());
        final Set<String> referenced = new HashSet<>();
        for (final Map.Entry<String, Text> text : entry.texts().entrySet()) {
            if (!text.getKey().equals(sourceLocale)) {
                text.getValue().basis().filter(basis -> !basis.equals(current)).ifPresent(referenced::add);
            }
        }
        final Map<String, String> kept = new LinkedHashMap<>();
        for (final Map.Entry<String, String> earlier : entry.earlierSources().entrySet()) {
            if (referenced.contains(earlier.getKey())) {
                kept.put(earlier.getKey(), earlier.getValue());
            }
        }
        return kept.size() == entry.earlierSources().size() ? entry : entry.withEarlierSources(kept);
    }

    /**
     * Checks the locale rules: at least one locale, every locale valid, no two equal when case is ignored, and the
     * source locale among them.
     *
     * <p>The constructor and {@link #CODEC} share it; the codec runs it before reading the entries.
     *
     * @param sourceLocale the source locale
     * @param locales      the locales, without {@code null}
     * @return the locales as a set, for checking the texts
     * @throws IllegalArgumentException if a rule is broken; the message names the locale
     */
    @NotNull
    private static Set<String> checkLocales(@NotNull final String sourceLocale, @NotNull final List<String> locales) {
        if (locales.isEmpty()) {
            throw new IllegalArgumentException("A translation table needs at least one locale");
        }
        final Set<String> known = new HashSet<>();
        final Map<String, String> byFoldedCase = new HashMap<>();
        for (final String locale : locales) {
            if (!isValidLocale(locale)) {
                throw new IllegalArgumentException("Invalid locale \"" + locale + "\"; use a language tag such as en, "
                        + "de or pt-BR");
            }
            final String other = byFoldedCase.putIfAbsent(locale.toLowerCase(Locale.ROOT), locale);
            if (other != null) {
                throw new IllegalArgumentException(other.equals(locale)
                        ? "The locale " + locale + " is listed twice"
                        : "The locale " + locale + " is listed twice, as " + other + "; language tags do not "
                                + "distinguish case");
            }
            known.add(locale);
        }
        if (!known.contains(sourceLocale)) {
            throw new IllegalArgumentException("The source locale " + sourceLocale + " is not one of the locales "
                    + locales);
        }
        return known;
    }

    /**
     * Reads a stored number as a maximum length: a whole value from 1 to {@value #MAX_LENGTH_LIMIT}, written in any
     * form, so {@code 12.0} and {@code 1.2e1} are 12, as they are in the browser.
     *
     * @param number the stored number
     * @return the maximum length, or empty if the number is a fraction, out of range, or not finite
     */
    @NotNull
    public static OptionalInt maxLengthOf(@NotNull final Number number) {
        final BigDecimal value;
        try {
            value = new BigDecimal(number.toString());
        } catch (final NumberFormatException exception) {
            // Infinity or NaN, which a JSON reader can produce for a number too large for a double.
            return OptionalInt.empty();
        }
        if (value.compareTo(BigDecimal.ONE) < 0 || value.compareTo(BigDecimal.valueOf(MAX_LENGTH_LIMIT)) > 0
                || value.stripTrailingZeros().scale() > 0) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(value.intValueExact());
    }

    /**
     * Throws unless a text has the form of a {@linkplain TextHash hash}.
     *
     * @param hash the text
     * @param what what the hash is, for the message
     * @throws IllegalArgumentException if it is not a hash
     */
    private static void requireHash(@NotNull final String hash, @NotNull final String what) {
        if (!TextHash.isValid(hash)) {
            throw new IllegalArgumentException("Invalid hash \"" + hash + "\" as " + what + "; a hash is "
                    + TextHash.LENGTH + " characters 0-9 and a-f");
        }
    }

    /**
     * Copies unknown fields deeply into an unmodifiable map that keeps their order.
     *
     * @param fields the fields
     * @param known  the names the owner reads itself, which an unknown field must not have
     * @param owner  the owner's name, for the message
     * @return the copy
     * @throws NullPointerException if {@code fields} is {@code null} or has a {@code null} name or value
     * @throws IllegalArgumentException if a field has a name in {@code known}
     */
    @NotNull
    @Unmodifiable
    private static Map<String, JsonNode> copyUnknownFields(@NotNull final Map<String, JsonNode> fields,
                                                           @NotNull final Set<String> known,
                                                           @NotNull final String owner) {
        Objects.requireNonNull(fields, "unknownFields");
        final Map<String, JsonNode> copy = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> field : fields.entrySet()) {
            final String name = Objects.requireNonNull(field.getKey(), "unknownFields name");
            final JsonNode value = Objects.requireNonNull(field.getValue(), "unknownFields value");
            if (known.contains(name)) {
                throw new IllegalArgumentException(owner + " reads the field " + name + " itself; it cannot be an "
                        + "unknown field");
            }
            copy.put(name, value.deepCopy());
        }
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Reads the fields of a stored map that its owner does not know.
     *
     * @param <T>   the data representation
     * @param ops   the operations of the data representation
     * @param input the stored map
     * @param known the names the owner reads itself
     * @param owner the owner's name, for the message
     * @return the unknown fields as JSON, in the order of the map, or an error
     */
    @NotNull
    private static <T> DataResult<Map<String, JsonNode>> readUnknownFields(@NotNull final DynamicOps<T> ops,
                                                                         @NotNull final T input,
                                                                         @NotNull final Set<String> known,
                                                                         @NotNull final String owner) {
        final DataResult<Stream<Pair<T, T>>> entries = ops.getMapEntries(input);
        if (entries.isError()) {
            return DataResult.error(owner + ": " + entries.error().orElse(""));
        }
        final Map<String, JsonNode> fields = new LinkedHashMap<>();
        for (final Pair<T, T> entry : (Iterable<Pair<T, T>>) entries.result().orElseThrow()::iterator) {
            final DataResult<String> name = ops.getStringValue(entry.first());
            if (name.isError()) {
                return DataResult.error(owner + ": a field name is not a string: " + name.error().orElse(""));
            }
            final String fieldName = name.result().orElseThrow();
            if (!known.contains(fieldName)) {
                fields.put(fieldName, JsonNodeOps.INSTANCE.convertTo(ops, entry.second()));
            }
        }
        return DataResult.success(fields);
    }

    /**
     * Writes unknown fields into a stored map, after the fields already in it.
     *
     * @param <T>    the data representation
     * @param ops    the operations of the data representation
     * @param map    the map with the known fields
     * @param fields the unknown fields
     * @return the map with the unknown fields added
     */
    @NotNull
    private static <T> T writeUnknownFields(@NotNull final DynamicOps<T> ops,
                                            @NotNull final T map,
                                            @NotNull final Map<String, JsonNode> fields) {
        T result = map;
        for (final Map.Entry<String, JsonNode> field : fields.entrySet()) {
            result = ops.set(result, field.getKey(), ops.convertTo(JsonNodeOps.INSTANCE, field.getValue().deepCopy()));
        }
        return result;
    }

    /**
     * Reads a required string field.
     *
     * @param <T>   the data representation
     * @param ops   the operations of the data representation
     * @param input the stored map
     * @param name  the field name
     * @param owner the owner's name, for the message
     * @return the string, or an error naming the field
     */
    @NotNull
    private static <T> DataResult<String> requiredString(@NotNull final DynamicOps<T> ops,
                                                         @NotNull final T input,
                                                         @NotNull final String name,
                                                         @NotNull final String owner) {
        final T field = ops.get(input, name);
        if (field == null) {
            return DataResult.error("Missing field '" + name + "' of " + owner);
        }
        return Codecs.STRING.parse(ops, field).mapError(error -> owner + "." + name + ": " + error);
    }

    /**
     * Reads an optional string field.
     *
     * @param <T>   the data representation
     * @param ops   the operations of the data representation
     * @param input the stored map
     * @param name  the field name
     * @param owner the owner's name, for the message
     * @return the string, empty if the field is absent, or an error naming the field
     */
    @NotNull
    private static <T> DataResult<Optional<String>> optionalString(@NotNull final DynamicOps<T> ops,
                                                                   @NotNull final T input,
                                                                   @NotNull final String name,
                                                                   @NotNull final String owner) {
        final T field = ops.get(input, name);
        if (field == null) {
            return DataResult.success(Optional.empty());
        }
        return Codecs.STRING.parse(ops, field).map(Optional::of).mapError(error -> owner + "." + name + ": " + error);
    }

    /**
     * Turns what a constructor threw into the error of a failed decoding.
     *
     * @param <A>       the result type
     * @param exception the exception
     * @param owner     the owner's name, for the message
     * @return the error result with the exception's message
     */
    @NotNull
    private static <A> DataResult<A> rejected(@NotNull final RuntimeException exception,
                                              @NotNull final String owner) {
        return DataResult.error(owner + " rejected the decoded values: " + exception.getMessage());
    }

    /**
     * One translation key with its texts.
     *
     * <p>Texts, the note and the speaker are never empty: an empty text means "not translated" and an empty note or
     * speaker means none, so the constructor drops them. The note and the speaker, if present, are shown to
     * translators and never exported to games.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param id             the immutable id other documents refer to
     * @param key            the key games look the text up by
     * @param texts          the text per locale, in the order of insertion
     * @param note           a note for translators
     * @param speaker        who says the line, for dialogue; valid by {@link TranslationTable#isValidSpeaker(String)}
     * @param maxLength      the maximum length of every text of the entry in code points, from 1 to
     *                       {@value TranslationTable#MAX_LENGTH_LIMIT}; a translation over it is an error, a source
     *                       text over it a warning
     * @param earlierSources earlier source texts that a translation is still based on, by their
     *                       {@linkplain TextHash hash}, in the order of insertion; the table keeps only those a
     *                       translation refers to
     * @param unknownFields  the stored fields of the entry this version does not know, by name, in the order they
     *                       were read; empty for an entry made in code
     * @param contributions  the data other modules keep on the entry, at most one payload per type, in the order they
     *                       were added; Translation keeps them as they are and never reads their data, and Parison
     *                       migrates each with its contributor's fixes when the table is read or imported
     * @param owner          the owner of a text another module owns, or empty for a row of the table's own; an owned
     *                       row's key, owner and existence change only through Translation's action for owned texts
     * @param speakerRef     the document of another module that speaks the line, such as a character, or empty; the
     *                       entry keeps {@code speaker} beside it as the name shown when no module names the document,
     *                       so a reference never hides who says a line
     * @param context        what the module that owns the row says about the text, for translators, or empty; it is
     *                       kept apart from the note people write and changes only with the owner document
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Entry(@NotNull String id,
                        @NotNull String key,
                        @NotNull @Unmodifiable Map<String, Text> texts,
                        @NotNull Optional<String> note,
                        @NotNull Optional<String> speaker,
                        @NotNull OptionalInt maxLength,
                        @NotNull @Unmodifiable Map<String, String> earlierSources,
                        @NotNull @Unmodifiable Map<String, JsonNode> unknownFields,
                        @NotNull @Unmodifiable List<ContributedPayload> contributions,
                        @NotNull Optional<Owner> owner,
                        @NotNull Optional<SpeakerRef> speakerRef,
                        @NotNull Optional<String> context) {

        /**
         * Stores an entry as {@link TranslationTable#CODEC} stores each element of {@code entries}, so code that
         * writes one entry of a stored table, such as an agent's tool, writes exactly what the table would.
         */
        @NotNull
        public static final Codec<Entry> CODEC = new EntryCodec();

        /**
         * Validates the entry, drops empty texts, an empty note, speaker and context, and copies the maps.
         *
         * @throws NullPointerException if a component is {@code null}, {@code texts} or {@code earlierSources} has a
         *                              {@code null} key or value, {@code unknownFields} has a {@code null} name
         *                              or value, or {@code contributions} contains {@code null}
         * @throws IllegalArgumentException if {@code id} is not a valid stable id, {@code key} is not a valid key,
         *                                  {@code speaker} is not a valid speaker, {@code maxLength} is out of range,
         *                                  a key of {@code earlierSources} is not a hash, {@code unknownFields}
         *                                  names a field the entry knows, or two contributions have the same type
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Entry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(texts, "texts");
            Objects.requireNonNull(note, "note");
            Objects.requireNonNull(speaker, "speaker");
            Objects.requireNonNull(maxLength, "maxLength");
            Objects.requireNonNull(earlierSources, "earlierSources");
            if (!StableIds.isValid(id)) {
                throw new IllegalArgumentException("Invalid entry id \"" + id + "\" of key " + key);
            }
            if (!isValidKey(key)) {
                throw new IllegalArgumentException("Invalid key \"" + key + "\"; use 1 to " + MAX_KEY_LENGTH
                        + " ASCII letters, digits and . _ - : /");
            }
            final Map<String, Text> copy = new LinkedHashMap<>();
            for (final Map.Entry<String, Text> text : texts.entrySet()) {
                final String locale = Objects.requireNonNull(text.getKey(), "locale");
                final Text value = Objects.requireNonNull(text.getValue(), "text");
                if (!value.text().isEmpty()) {
                    copy.put(locale, value);
                }
            }
            texts = Collections.unmodifiableMap(copy);
            note = note.filter(text -> !text.isEmpty());
            speaker = speaker.filter(text -> !text.isEmpty());
            if (speaker.isPresent() && !isValidSpeaker(speaker.get())) {
                throw new IllegalArgumentException("Invalid speaker \"" + speaker.get() + "\" of key " + key
                        + "; use 1 to " + MAX_SPEAKER_LENGTH + " characters without control characters");
            }
            if (maxLength.isPresent() && (maxLength.getAsInt() < 1 || maxLength.getAsInt() > MAX_LENGTH_LIMIT)) {
                throw new IllegalArgumentException("Invalid maxLength " + maxLength.getAsInt() + " of key " + key
                        + "; use a whole number from 1 to " + MAX_LENGTH_LIMIT);
            }
            final Map<String, String> earlier = new LinkedHashMap<>();
            for (final Map.Entry<String, String> source : earlierSources.entrySet()) {
                final String hash = Objects.requireNonNull(source.getKey(), "earlierSources hash");
                requireHash(hash, "earlier source of key " + key);
                earlier.put(hash, Objects.requireNonNull(source.getValue(), "earlierSources text"));
            }
            earlierSources = Collections.unmodifiableMap(earlier);
            unknownFields = copyUnknownFields(unknownFields, ENTRY_FIELDS_NOT_KEPT, "Entry");
            contributions = List.copyOf(Objects.requireNonNull(contributions, "contributions"));
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(speakerRef, "speakerRef");
            context = Objects.requireNonNull(context, "context").filter(text -> !text.isEmpty());
            if (!contributions.isEmpty() && unknownFields.containsKey("contributions")) {
                throw new IllegalArgumentException("The entry " + key + " holds contributions and keeps a field "
                        + "contributions it could not read; it holds one or the other");
            }
            final Set<PayloadType> types = new HashSet<>();
            for (final ContributedPayload contribution : contributions) {
                if (!types.add(contribution.type())) {
                    throw new IllegalArgumentException("The entry " + key + " holds two contributions of type "
                            + contribution.type() + "; an entry holds one per type");
                }
            }
        }

        /**
         * Creates an entry without a context.
         *
         * @param id             the immutable id other documents refer to
         * @param key            the key games look the text up by
         * @param texts          the text per locale, in the order of insertion
         * @param note           a note for translators
         * @param speaker        who says the line
         * @param maxLength      the maximum length of every text of the entry in code points
         * @param earlierSources earlier source texts that a translation is still based on, by their hash
         * @param unknownFields  the stored fields of the entry this version does not know
         * @param contributions  the data other modules keep on the entry, at most one payload per type
         * @param owner          the owner of a text another module owns, or empty for a row of the table's own
         * @param speakerRef     the document that speaks the line, or empty
         * @throws NullPointerException if an argument is {@code null}, or a map has a {@code null} key or value
         * @throws IllegalArgumentException under the conditions of the canonical constructor
         * @since 0.1.0
         */
        public Entry(@NotNull final String id,
                     @NotNull final String key,
                     @NotNull final Map<String, Text> texts,
                     @NotNull final Optional<String> note,
                     @NotNull final Optional<String> speaker,
                     @NotNull final OptionalInt maxLength,
                     @NotNull final Map<String, String> earlierSources,
                     @NotNull final Map<String, JsonNode> unknownFields,
                     @NotNull final List<ContributedPayload> contributions,
                     @NotNull final Optional<Owner> owner,
                     @NotNull final Optional<SpeakerRef> speakerRef) {
            this(id, key, texts, note, speaker, maxLength, earlierSources, unknownFields, contributions, owner,
                    speakerRef, Optional.empty());
        }

        /**
         * Creates an entry without a speaker reference.
         *
         * @param id             the immutable id other documents refer to
         * @param key            the key games look the text up by
         * @param texts          the text per locale, in the order of insertion
         * @param note           a note for translators
         * @param speaker        who says the line
         * @param maxLength      the maximum length of every text of the entry in code points
         * @param earlierSources earlier source texts that a translation is still based on, by their hash
         * @param unknownFields  the stored fields of the entry this version does not know
         * @param contributions  the data other modules keep on the entry, at most one payload per type
         * @param owner          the owner of a text another module owns, or empty for a row of the table's own
         * @throws NullPointerException if an argument is {@code null}, or a map has a {@code null} key or value
         * @throws IllegalArgumentException under the conditions of the canonical constructor
         * @since 0.1.0
         */
        public Entry(@NotNull final String id,
                     @NotNull final String key,
                     @NotNull final Map<String, Text> texts,
                     @NotNull final Optional<String> note,
                     @NotNull final Optional<String> speaker,
                     @NotNull final OptionalInt maxLength,
                     @NotNull final Map<String, String> earlierSources,
                     @NotNull final Map<String, JsonNode> unknownFields,
                     @NotNull final List<ContributedPayload> contributions,
                     @NotNull final Optional<Owner> owner) {
            this(id, key, texts, note, speaker, maxLength, earlierSources, unknownFields, contributions, owner,
                    Optional.empty());
        }

        /**
         * Creates an entry no other module owns.
         *
         * @param id             the immutable id other documents refer to
         * @param key            the key games look the text up by
         * @param texts          the text per locale, in the order of insertion
         * @param note           a note for translators
         * @param speaker        who says the line
         * @param maxLength      the maximum length of every text of the entry in code points
         * @param earlierSources earlier source texts that a translation is still based on, by their hash
         * @param unknownFields  the stored fields of the entry this version does not know
         * @param contributions  the data other modules keep on the entry, at most one payload per type
         * @throws NullPointerException if an argument is {@code null}, or a map has a {@code null} key or value
         * @throws IllegalArgumentException under the conditions of the canonical constructor
         * @since 0.1.0
         */
        public Entry(@NotNull final String id,
                     @NotNull final String key,
                     @NotNull final Map<String, Text> texts,
                     @NotNull final Optional<String> note,
                     @NotNull final Optional<String> speaker,
                     @NotNull final OptionalInt maxLength,
                     @NotNull final Map<String, String> earlierSources,
                     @NotNull final Map<String, JsonNode> unknownFields,
                     @NotNull final List<ContributedPayload> contributions) {
            this(id, key, texts, note, speaker, maxLength, earlierSources, unknownFields, contributions,
                    Optional.empty());
        }

        /**
         * Creates an entry without contributions of other modules.
         *
         * @param id             the immutable id other documents refer to
         * @param key            the key games look the text up by
         * @param texts          the text per locale, in the order of insertion
         * @param note           a note for translators
         * @param speaker        who says the line
         * @param maxLength      the maximum length of every text of the entry in code points
         * @param earlierSources earlier source texts that a translation is still based on, by their hash
         * @param unknownFields  the stored fields of the entry this version does not know
         * @throws NullPointerException if an argument is {@code null}, or a map has a {@code null} key or value
         * @throws IllegalArgumentException under the conditions of the canonical constructor
         */
        public Entry(@NotNull final String id,
                     @NotNull final String key,
                     @NotNull final Map<String, Text> texts,
                     @NotNull final Optional<String> note,
                     @NotNull final Optional<String> speaker,
                     @NotNull final OptionalInt maxLength,
                     @NotNull final Map<String, String> earlierSources,
                     @NotNull final Map<String, JsonNode> unknownFields) {
            this(id, key, texts, note, speaker, maxLength, earlierSources, unknownFields, List.of());
        }

        /**
         * Creates an entry without speaker, maximum length, earlier source texts and unknown fields.
         *
         * @param id    the immutable id other documents refer to
         * @param key   the key games look the text up by
         * @param texts the text per locale, in the order of insertion
         * @param note  a note for translators
         * @throws NullPointerException if an argument is {@code null}, or {@code texts} has a {@code null} key or
         *                              value
         * @throws IllegalArgumentException if {@code id} is not a valid stable id or {@code key} is not a valid key
         */
        public Entry(@NotNull final String id,
                     @NotNull final String key,
                     @NotNull final Map<String, Text> texts,
                     @NotNull final Optional<String> note) {
            this(id, key, texts, note, Optional.empty(), OptionalInt.empty(), Map.of(), Map.of());
        }

        /**
         * Returns a new entry with a fresh id.
         *
         * @param key   the key
         * @param texts the text per locale
         * @param note  a note for translators
         * @return the entry
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code key} is not a valid key
         */
        @NotNull
        @Contract("_, _, _ -> new")
        public static Entry create(@NotNull final String key,
                                   @NotNull final Map<String, Text> texts,
                                   @NotNull final Optional<String> note) {
            return new Entry(StableIds.next(), key, texts, note);
        }

        /**
         * Returns a copy of this entry with other texts.
         *
         * @param newTexts the text per locale
         * @return the copy
         * @throws NullPointerException if {@code newTexts} is {@code null} or has a {@code null} key or value
         */
        @NotNull
        @Contract("_ -> new")
        public Entry withTexts(@NotNull final Map<String, Text> newTexts) {
            return new Entry(this.id, this.key, newTexts, this.note, this.speaker, this.maxLength, this.earlierSources,
                    this.unknownFields, this.contributions, this.owner, this.speakerRef, this.context);
        }

        /**
         * Returns a copy of this entry with another note.
         *
         * @param newNote the note, empty or an empty text for none
         * @return the copy
         * @throws NullPointerException if {@code newNote} is {@code null}
         */
        @NotNull
        @Contract("_ -> new")
        public Entry withNote(@NotNull final Optional<String> newNote) {
            return new Entry(this.id, this.key, this.texts, newNote, this.speaker, this.maxLength, this.earlierSources,
                    this.unknownFields, this.contributions, this.owner, this.speakerRef, this.context);
        }

        /**
         * Returns a copy of this entry with another speaker.
         *
         * @param newSpeaker the speaker, empty or an empty text for none
         * @return the copy
         * @throws NullPointerException if {@code newSpeaker} is {@code null}
         * @throws IllegalArgumentException if the speaker is not valid by {@link TranslationTable#isValidSpeaker}
         */
        @NotNull
        @Contract("_ -> new")
        public Entry withSpeaker(@NotNull final Optional<String> newSpeaker) {
            return new Entry(this.id, this.key, this.texts, this.note, newSpeaker, this.maxLength, this.earlierSources,
                    this.unknownFields, this.contributions, this.owner, this.speakerRef, this.context);
        }

        /**
         * Returns a copy of this entry with another maximum length.
         *
         * @param newMaxLength the maximum length in code points, or empty for none
         * @return the copy
         * @throws NullPointerException if {@code newMaxLength} is {@code null}
         * @throws IllegalArgumentException if the maximum is not from 1 to {@value TranslationTable#MAX_LENGTH_LIMIT}
         */
        @NotNull
        @Contract("_ -> new")
        public Entry withMaxLength(@NotNull final OptionalInt newMaxLength) {
            return new Entry(this.id, this.key, this.texts, this.note, this.speaker, newMaxLength, this.earlierSources,
                    this.unknownFields, this.contributions, this.owner, this.speakerRef, this.context);
        }

        /**
         * Returns a copy of this entry with other earlier source texts.
         *
         * @param newEarlierSources the earlier source texts by hash
         * @return the copy; a table prunes the hashes no translation refers to
         * @throws NullPointerException if {@code newEarlierSources} is {@code null} or has a {@code null} key or value
         * @throws IllegalArgumentException if a key is not a hash
         */
        @NotNull
        @Contract("_ -> new")
        public Entry withEarlierSources(@NotNull final Map<String, String> newEarlierSources) {
            return new Entry(this.id, this.key, this.texts, this.note, this.speaker, this.maxLength, newEarlierSources,
                    this.unknownFields, this.contributions, this.owner, this.speakerRef, this.context);
        }

        /**
         * Returns the stored fields of the entry this version does not know.
         *
         * @return the fields by name, in the order they were read; each value is a copy, so changing it changes
         *         neither this entry nor what the codec writes
         */
        @NotNull
        @Unmodifiable
        @Override
        public Map<String, JsonNode> unknownFields() {
            return copyUnknownFields(this.unknownFields, ENTRY_FIELDS_NOT_KEPT, "Entry");
        }

        /**
         * Returns the contribution of one type.
         *
         * @param type the payload type
         * @return the payload of that type on the entry, or empty if there is none
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @NotNull
        public Optional<ContributedPayload> contribution(@NotNull final PayloadType type) {
            Objects.requireNonNull(type, "type");
            return this.contributions.stream().filter(contribution -> contribution.type().equals(type)).findFirst();
        }

        /**
         * Returns a copy of this entry with other contributions.
         *
         * <p>A stored field {@code contributions} the entry kept as it was, because it did not read, is replaced too.
         *
         * @param newContributions the contributions, at most one per type
         * @return the copy
         * @throws NullPointerException if {@code newContributions} is {@code null} or contains {@code null}
         * @throws IllegalArgumentException if two contributions have the same type
         */
        @NotNull
        @Contract("_ -> new")
        public Entry withContributions(@NotNull final List<ContributedPayload> newContributions) {
            final Map<String, JsonNode> fields = new LinkedHashMap<>(this.unknownFields);
            fields.remove("contributions");
            return new Entry(this.id, this.key, this.texts, this.note, this.speaker, this.maxLength,
                    this.earlierSources, fields, newContributions, this.owner, this.speakerRef, this.context);
        }

        /**
         * Returns a copy of this entry with another owner.
         *
         * @param newOwner the owner, or empty for a row of the table's own
         * @return the copy
         * @throws NullPointerException if {@code newOwner} is {@code null}
         * @since 0.1.0
         */
        @NotNull
        @Contract("_ -> new")
        public Entry withOwner(@NotNull final Optional<Owner> newOwner) {
            return new Entry(this.id, this.key, this.texts, this.note, this.speaker, this.maxLength,
                    this.earlierSources, this.unknownFields, this.contributions, newOwner, this.speakerRef,
                    this.context);
        }

        /**
         * Returns a copy of this entry with another key.
         *
         * @param newKey the key
         * @return the copy
         * @throws NullPointerException if {@code newKey} is {@code null}
         * @throws IllegalArgumentException if {@code newKey} is not a valid key
         * @since 0.1.0
         */
        @NotNull
        @Contract("_ -> new")
        public Entry withKey(@NotNull final String newKey) {
            return new Entry(this.id, newKey, this.texts, this.note, this.speaker, this.maxLength,
                    this.earlierSources, this.unknownFields, this.contributions, this.owner, this.speakerRef,
                    this.context);
        }

        /**
         * Returns a copy of this entry with another speaker reference; the typed speaker stays as it is.
         *
         * @param newSpeakerRef the document that speaks the line, or empty for none
         * @return the copy
         * @throws NullPointerException if {@code newSpeakerRef} is {@code null}
         * @since 0.1.0
         */
        @NotNull
        @Contract("_ -> new")
        public Entry withSpeakerRef(@NotNull final Optional<SpeakerRef> newSpeakerRef) {
            return new Entry(this.id, this.key, this.texts, this.note, this.speaker, this.maxLength,
                    this.earlierSources, this.unknownFields, this.contributions, this.owner, newSpeakerRef,
                    this.context);
        }

        /**
         * Returns a copy of this entry with another context; the note stays as it is.
         *
         * @param newContext what the owner says about the text, empty or an empty text for none
         * @return the copy
         * @throws NullPointerException if {@code newContext} is {@code null}
         * @since 0.1.0
         */
        @NotNull
        @Contract("_ -> new")
        public Entry withContext(@NotNull final Optional<String> newContext) {
            return new Entry(this.id, this.key, this.texts, this.note, this.speaker, this.maxLength,
                    this.earlierSources, this.unknownFields, this.contributions, this.owner, this.speakerRef,
                    newContext);
        }
    }

    /**
     * The owner of a row another module owns: the document, the slot in it and the module, and why the row is set
     * aside, if it is.
     *
     * <p>A row set aside keeps its key and its texts, so a deleted line that comes back or a restored owner finds its
     * translations again; it is not removed, since removing it would lose them.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param ref   the owner
     * @param aside why the row is set aside, in the order of {@link AsideReason}; empty while the row is in use
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Owner(@NotNull OwnerRef ref, @NotNull @Unmodifiable Set<AsideReason> aside) {

        /**
         * Checks the components and copies the reasons.
         *
         * @throws NullPointerException if a component is {@code null} or {@code aside} contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Owner {
            Objects.requireNonNull(ref, "ref");
            final Set<AsideReason> sorted = EnumSet.noneOf(AsideReason.class);
            sorted.addAll(Objects.requireNonNull(aside, "aside"));
            aside = Collections.unmodifiableSet(sorted);
        }

        /**
         * Creates the owner of a row in use.
         *
         * @param ref the owner
         * @throws NullPointerException if {@code ref} is {@code null}
         */
        public Owner(@NotNull final OwnerRef ref) {
            this(ref, Set.of());
        }

        /**
         * Tells whether the row is set aside, for whatever reason.
         *
         * @return {@code true} if it has a reason
         */
        @Contract(pure = true)
        public boolean retired() {
            return !this.aside.isEmpty();
        }

        /**
         * Returns the owner with one reason set or taken away; the others stay as they are.
         *
         * @param reason the reason
         * @param given  whether the row has the reason
         * @return the owner, or this one if the row already is so
         * @throws NullPointerException if {@code reason} is {@code null}
         */
        @NotNull
        public Owner with(@NotNull final AsideReason reason, final boolean given) {
            if (this.aside.contains(Objects.requireNonNull(reason, "reason")) == given) {
                return this;
            }
            final Set<AsideReason> reasons = EnumSet.noneOf(AsideReason.class);
            reasons.addAll(this.aside);
            if (given) {
                reasons.add(reason);
            } else {
                reasons.remove(reason);
            }
            return new Owner(this.ref, reasons);
        }
    }

    /**
     * The text of an entry in one locale, with what is known about its state.
     *
     * <p>Approval is the {@linkplain TextHash hash} of the text at the moment it was approved, so any later change of
     * the text, including one merged from someone else, voids it without anybody clearing it:
     * {@link #isApproved()} compares the two.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param text          the text; an empty text means "not translated", and an entry drops it
     * @param basis         for a translation, the hash of the source text it was written or last kept against; empty
     *                      means unknown, which counts as current
     * @param draft         whether the text is typed but not confirmed
     * @param approved      the hash of the text when it was approved, or empty if it never was
     * @param dismissed     the ids of the {@linkplain TranslationChecks.Check checks} whose warnings the translator
     *                      dismissed for this text, in the order stored; ids this version does not know are kept
     * @param returned      why a reviewer sent the text back, shown until the next edit, or empty
     * @param unknownFields the stored fields of the text this version does not know, by name, in the order they were
     *                      read; empty for a text made in code
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Text(@NotNull String text,
                       @NotNull Optional<String> basis,
                       boolean draft,
                       @NotNull Optional<String> approved,
                       @NotNull @Unmodifiable List<String> dismissed,
                       @NotNull Optional<String> returned,
                       @NotNull @Unmodifiable Map<String, JsonNode> unknownFields) {

        /**
         * Stores a text as {@link TranslationTable#CODEC} stores each value of an entry's {@code texts}, so code that
         * writes one text of a stored table, such as an agent's tool, writes exactly what the table would.
         */
        @NotNull
        public static final Codec<Text> CODEC = new TextCodec();

        /**
         * Validates the hashes, drops an empty reason, and copies the list and the unknown fields.
         *
         * @throws NullPointerException if a component is {@code null}, {@code dismissed} contains {@code null}, or
         *                              {@code unknownFields} has a {@code null} name or value
         * @throws IllegalArgumentException if {@code basis} or {@code approved} is not a hash, or
         *                                  {@code unknownFields} names a field the text knows
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Text {
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(basis, "basis").ifPresent(hash -> requireHash(hash, "basis"));
            Objects.requireNonNull(approved, "approved").ifPresent(hash -> requireHash(hash, "approval"));
            dismissed = List.copyOf(Objects.requireNonNull(dismissed, "dismissed"));
            returned = Objects.requireNonNull(returned, "returned").filter(reason -> !reason.isEmpty());
            unknownFields = copyUnknownFields(unknownFields, TEXT_FIELDS, "Text");
        }

        /**
         * Returns a confirmed text with nothing else known about it.
         *
         * @param text the text
         * @return the text without basis, approval, dismissed warnings and reason
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @NotNull
        @Contract("_ -> new")
        public static Text of(@NotNull final String text) {
            return new Text(text, Optional.empty(), false, Optional.empty(), List.of(), Optional.empty(), Map.of());
        }

        /**
         * Tells whether the text is approved as it stands: its approval is the hash of its text.
         *
         * @return {@code true} if it is approved
         */
        public boolean isApproved() {
            return this.approved.isPresent() && this.approved.get().equals(TextHash.of(this.text));
        }

        /**
         * Returns this text after an edit: the new text, written against a source, confirmed or not.
         *
         * <p>The edit voids the approval and clears the reviewer's reason; the dismissed warnings and the unknown
         * fields stay.
         *
         * @param newText  the new text
         * @param newBasis the hash of the source text it is written against, or empty if there is none
         * @param newDraft whether the new text is a draft
         * @return the edited text
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code newBasis} is not a hash
         */
        @NotNull
        @Contract("_, _, _ -> new")
        public Text edited(@NotNull final String newText,
                           @NotNull final Optional<String> newBasis,
                           final boolean newDraft) {
            return new Text(newText, newBasis, newDraft, Optional.empty(), this.dismissed, Optional.empty(),
                    this.unknownFields);
        }

        /**
         * Returns the stored fields of the text this version does not know.
         *
         * @return the fields by name, in the order they were read; each value is a copy, so changing it changes
         *         neither this text nor what the codec writes
         */
        @NotNull
        @Unmodifiable
        @Override
        public Map<String, JsonNode> unknownFields() {
            return copyUnknownFields(this.unknownFields, TEXT_FIELDS, "Text");
        }
    }

    /**
     * The codec of a table, described on {@link TranslationTable}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TableCodec implements Codec<TranslationTable> {

        /**
         * The codec of one entry.
         */
        private static final EntryCodec ENTRY = new EntryCodec();

        /**
         * The codec of the locale list.
         */
        private static final Codec<List<String>> LOCALES = Codecs.list(Codecs.STRING);

        /**
         * Creates the codec; {@link TranslationTable#CODEC} holds the one instance.
         */
        TableCodec() {
            // Stateless.
        }

        /**
         * Encodes a table as a map of its known fields followed by its unknown fields.
         *
         * @param <T>    the data representation
         * @param input  the table
         * @param ops    the operations of the data representation
         * @param prefix ignored, as for every complete value
         * @return the encoded map, or the first error of an entry
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final TranslationTable input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            final List<T> entries = new ArrayList<>(input.entries().size());
            for (int index = 0; index < input.entries().size(); index++) {
                final DataResult<T> entry = ENTRY.encodeStart(ops, input.entries().get(index));
                if (entry.isError()) {
                    return DataResult.error("TranslationTable.entries[" + index + "]: " + entry.error().orElse(""));
                }
                entries.add(entry.result().orElseThrow());
            }
            T result = ops.emptyMap();
            result = ops.set(result, "sourceLocale", ops.createString(input.sourceLocale()));
            result = ops.set(result, "locales", ops.createList(input.locales().stream().map(ops::createString)));
            result = ops.set(result, "entries", ops.createList(entries.stream()));
            if (input.review()) {
                result = ops.set(result, "review", ops.createBoolean(true));
            }
            return DataResult.success(writeUnknownFields(ops, result, input.unknownFields));
        }

        /**
         * Decodes a table: its locales first, then its entries, then the constructor's rules.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the stored map
         * @return the table paired with the representation's empty value, or the first error
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<TranslationTable, T>> decode(@NotNull final DynamicOps<T> ops,
                                                                @NotNull final T input) {
            if (!ops.isMap(input)) {
                return DataResult.error("TranslationTable must be a map");
            }
            final DataResult<String> sourceLocale = requiredString(ops, input, "sourceLocale", "TranslationTable");
            if (sourceLocale.isError()) {
                return DataResult.error(sourceLocale.error().orElse(""));
            }
            final T localesField = ops.get(input, "locales");
            final List<String> locales;
            if (localesField == null) {
                locales = List.of();
            } else {
                final DataResult<List<String>> decoded = LOCALES.parse(ops, localesField);
                if (decoded.isError()) {
                    return DataResult.error("TranslationTable.locales: " + decoded.error().orElse(""));
                }
                locales = decoded.result().orElseThrow();
            }
            try {
                checkLocales(sourceLocale.result().orElseThrow(), locales);
            } catch (final IllegalArgumentException exception) {
                return rejected(exception, "TranslationTable");
            }
            final T reviewField = ops.get(input, "review");
            boolean review = false;
            if (reviewField != null) {
                final DataResult<Boolean> decoded = ops.getBooleanValue(reviewField);
                if (decoded.isError() || !ops.isBoolean(reviewField)) {
                    return DataResult.error("TranslationTable.review: not a boolean");
                }
                review = decoded.result().orElseThrow();
            }
            final List<Entry> entries = new ArrayList<>();
            final T entriesField = ops.get(input, "entries");
            if (entriesField != null) {
                final DataResult<Stream<T>> list = ops.getList(entriesField);
                if (list.isError()) {
                    return DataResult.error("TranslationTable.entries: " + list.error().orElse(""));
                }
                for (final T element : (Iterable<T>) list.result().orElseThrow()::iterator) {
                    final DataResult<Entry> entry = ENTRY.parse(ops, element);
                    if (entry.isError()) {
                        return DataResult.error("TranslationTable.entries[" + entries.size() + "]: "
                                + entry.error().orElse(""));
                    }
                    entries.add(entry.result().orElseThrow());
                }
            }
            final DataResult<Map<String, JsonNode>> unknown = readUnknownFields(ops, input, TABLE_FIELDS,
                    "TranslationTable");
            if (unknown.isError()) {
                return DataResult.error(unknown.error().orElse(""));
            }
            try {
                return DataResult.success(Pair.of(new TranslationTable(sourceLocale.result().orElseThrow(), locales,
                        entries, review, unknown.result().orElseThrow()), ops.empty()));
            } catch (final IllegalArgumentException | NullPointerException exception) {
                return rejected(exception, "TranslationTable");
            }
        }
    }

    /**
     * The codec of one entry, described on {@link TranslationTable}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EntryCodec implements Codec<Entry> {

        /**
         * The codec of one text.
         */
        private static final TextCodec TEXT = new TextCodec();

        /**
         * The codec of the id of an owned row's document, marked so that the row stays its owner's when an import
         * gives the owner a new id, without the table counting as a user of the owner.
         */
        private static final Codec<String> OWNER_ID = ReferenceKind.OWNER.codec(Codecs.STRING, Function.identity());

        /**
         * Creates the codec; {@link TableCodec} holds the one instance.
         */
        EntryCodec() {
            // Stateless.
        }

        /**
         * Encodes an entry as a map of its known fields, without absent ones, followed by its unknown fields.
         *
         * @param <T>    the data representation
         * @param input  the entry
         * @param ops    the operations of the data representation
         * @param prefix ignored, as for every complete value
         * @return the encoded map
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final Entry input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            T texts = ops.emptyMap();
            for (final Map.Entry<String, Text> text : input.texts().entrySet()) {
                final DataResult<T> encoded = TEXT.encodeStart(ops, text.getValue());
                if (encoded.isError()) {
                    return DataResult.error("Entry.texts." + text.getKey() + ": " + encoded.error().orElse(""));
                }
                texts = ops.set(texts, text.getKey(), encoded.result().orElseThrow());
            }
            T result = ops.emptyMap();
            result = ops.set(result, "id", ops.createString(input.id()));
            result = ops.set(result, "key", ops.createString(input.key()));
            result = ops.set(result, "texts", texts);
            if (input.note().isPresent()) {
                result = ops.set(result, "note", ops.createString(input.note().orElseThrow()));
            }
            if (input.speaker().isPresent()) {
                result = ops.set(result, "speaker", ops.createString(input.speaker().orElseThrow()));
            }
            if (input.maxLength().isPresent()) {
                result = ops.set(result, "maxLength", ops.createInt(input.maxLength().getAsInt()));
            }
            if (!input.earlierSources().isEmpty()) {
                T earlier = ops.emptyMap();
                for (final Map.Entry<String, String> source : input.earlierSources().entrySet()) {
                    earlier = ops.set(earlier, source.getKey(), ops.createString(source.getValue()));
                }
                result = ops.set(result, "earlierSources", earlier);
            }
            if (!input.contributions().isEmpty()) {
                final List<T> contributions = new ArrayList<>();
                for (final ContributedPayload contribution : input.contributions()) {
                    final DataResult<T> encoded = ContributedPayload.CODEC.encodeStart(ops, contribution);
                    if (encoded.isError()) {
                        return DataResult.error("Entry.contributions: " + encoded.error().orElse(""));
                    }
                    contributions.add(encoded.result().orElseThrow());
                }
                result = ops.set(result, "contributions", ops.createList(contributions.stream()));
            }
            if (input.owner().isPresent()) {
                final Owner owner = input.owner().orElseThrow();
                T stored = ops.emptyMap();
                final DataResult<T> document = OWNER_ID.encodeStart(ops, owner.ref().document().id());
                if (document.isError()) {
                    return DataResult.error("Entry.owner: " + document.error().orElse(""));
                }
                stored = ops.set(stored, "document", document.result().orElseThrow());
                stored = ops.set(stored, "slot", ops.createString(owner.ref().slot()));
                stored = ops.set(stored, "module", ops.createString(owner.ref().module().value()));
                if (owner.retired()) {
                    stored = ops.set(stored, "aside", ops.createList(owner.aside().stream()
                            .map(reason -> ops.createString(stored(reason)))));
                }
                result = ops.set(result, "owner", stored);
            }
            if (input.speakerRef().isPresent()) {
                final DataResult<T> encoded = SpeakerRef.CODEC.encodeStart(ops, input.speakerRef().orElseThrow());
                if (encoded.isError()) {
                    return DataResult.error("Entry.speakerRef: " + encoded.error().orElse(""));
                }
                result = ops.set(result, "speakerRef", encoded.result().orElseThrow());
            }
            if (input.context().isPresent()) {
                result = ops.set(result, "context", ops.createString(input.context().orElseThrow()));
            }
            return DataResult.success(writeUnknownFields(ops, result, input.unknownFields));
        }

        /**
         * Decodes an entry.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the stored map
         * @return the entry paired with the representation's empty value, or the first error
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<Entry, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            if (!ops.isMap(input)) {
                return DataResult.error("Entry must be a map");
            }
            final DataResult<String> id = requiredString(ops, input, "id", "Entry");
            if (id.isError()) {
                return DataResult.error(id.error().orElse(""));
            }
            final DataResult<String> key = requiredString(ops, input, "key", "Entry");
            if (key.isError()) {
                return DataResult.error(key.error().orElse(""));
            }
            final DataResult<Map<String, Text>> texts = this.texts(ops, input);
            if (texts.isError()) {
                return DataResult.error(texts.error().orElse(""));
            }
            final DataResult<Optional<String>> note = optionalString(ops, input, "note", "Entry");
            if (note.isError()) {
                return DataResult.error(note.error().orElse(""));
            }
            final DataResult<Optional<String>> speaker = optionalString(ops, input, "speaker", "Entry");
            if (speaker.isError()) {
                return DataResult.error(speaker.error().orElse(""));
            }
            final DataResult<OptionalInt> maxLength = maxLength(ops, input);
            if (maxLength.isError()) {
                return DataResult.error(maxLength.error().orElse(""));
            }
            final DataResult<Map<String, String>> earlierSources = earlierSources(ops, input);
            if (earlierSources.isError()) {
                return DataResult.error(earlierSources.error().orElse(""));
            }
            final DataResult<Optional<Owner>> owner = owner(ops, input);
            if (owner.isError()) {
                return DataResult.error(owner.error().orElse(""));
            }
            final DataResult<Optional<SpeakerRef>> speakerRef = speakerRef(ops, input);
            if (speakerRef.isError()) {
                return DataResult.error(speakerRef.error().orElse(""));
            }
            final DataResult<Optional<String>> context = optionalString(ops, input, "context", "Entry");
            if (context.isError()) {
                return DataResult.error(context.error().orElse(""));
            }
            final List<ContributedPayload> contributions = contributions(ops, input);
            final DataResult<Map<String, JsonNode>> unknown = readUnknownFields(ops, input,
                    contributions == null ? ENTRY_FIELDS_NOT_KEPT : ENTRY_FIELDS, "Entry");
            if (unknown.isError()) {
                return DataResult.error(unknown.error().orElse(""));
            }
            try {
                return DataResult.success(Pair.of(new Entry(id.result().orElseThrow(), key.result().orElseThrow(),
                        texts.result().orElseThrow(), note.result().orElseThrow(), speaker.result().orElseThrow(),
                        maxLength.result().orElseThrow(), earlierSources.result().orElseThrow(),
                        unknown.result().orElseThrow(), contributions == null ? List.of() : contributions,
                        owner.result().orElseThrow(), speakerRef.result().orElseThrow(),
                        context.result().orElseThrow()), ops.empty()));
            } catch (final IllegalArgumentException | NullPointerException exception) {
                return rejected(exception, "Entry");
            }
        }

        /**
         * Reads the speaker reference of an entry.
         *
         * @param ops   the format
         * @param input the stored entry
         * @param <T>   the type of the format's values
         * @return the reference, empty if the entry has none, or an error if the field is not a reference
         */
        @NotNull
        private static <T> DataResult<Optional<SpeakerRef>> speakerRef(@NotNull final DynamicOps<T> ops,
                                                                       @NotNull final T input) {
            final T field = ops.get(input, "speakerRef");
            if (field == null) {
                return DataResult.success(Optional.empty());
            }
            return SpeakerRef.CODEC.parse(ops, field).map(Optional::of)
                    .mapError(error -> "Entry.speakerRef: " + error);
        }

        /**
         * Reads the owner of an owned row.
         *
         * @param ops   the format
         * @param input the stored entry
         * @param <T>   the type of the format's values
         * @return the owner, empty for a row of the table's own, or an error if the field is not an owner
         */
        @NotNull
        private static <T> DataResult<Optional<Owner>> owner(@NotNull final DynamicOps<T> ops,
                                                             @NotNull final T input) {
            final T field = ops.get(input, "owner");
            if (field == null) {
                return DataResult.success(Optional.empty());
            }
            if (!ops.isMap(field)) {
                return DataResult.error("Entry.owner: not a map");
            }
            final DataResult<String> document = requiredString(ops, field, "document", "Entry.owner");
            final DataResult<String> slot = requiredString(ops, field, "slot", "Entry.owner");
            final DataResult<String> module = requiredString(ops, field, "module", "Entry.owner");
            if (document.isError() || slot.isError() || module.isError()) {
                return DataResult.error("Entry.owner: an owner names its document, slot and module as texts");
            }
            final DataResult<Set<AsideReason>> aside = aside(ops, field);
            if (aside.isError()) {
                return DataResult.error(aside.error().orElse(""));
            }
            try {
                return DataResult.success(Optional.of(new Owner(OwnerRef.of(document.result().orElseThrow(),
                        slot.result().orElseThrow(), ModuleId.of(module.result().orElseThrow())),
                        aside.result().orElseThrow())));
            } catch (final IllegalArgumentException | NullPointerException exception) {
                return DataResult.error("Entry.owner: " + exception.getMessage());
            }
        }

        /**
         * Reads why an owned row is set aside.
         *
         * @param ops   the format
         * @param owner the stored owner
         * @param <T>   the type of the format's values
         * @return the reasons, empty if the row is in use, or an error if one is unknown
         */
        @NotNull
        private static <T> DataResult<Set<AsideReason>> aside(@NotNull final DynamicOps<T> ops,
                                                              @NotNull final T owner) {
            final Set<AsideReason> reasons = EnumSet.noneOf(AsideReason.class);
            final T field = ops.get(owner, "aside");
            if (field == null) {
                return DataResult.success(reasons);
            }
            final DataResult<Stream<T>> items = ops.getList(field);
            if (items.isError()) {
                return DataResult.error("Entry.owner.aside: not a list");
            }
            for (final T item : (Iterable<T>) items.result().orElseThrow()::iterator) {
                final String name = Codecs.STRING.parse(ops, item).result().orElse("");
                final Optional<AsideReason> reason = Arrays.stream(AsideReason.values())
                        .filter(known -> stored(known).equals(name)).findFirst();
                if (reason.isEmpty()) {
                    return DataResult.error("Entry.owner.aside: unknown reason \"" + name + "\"");
                }
                reasons.add(reason.get());
            }
            return DataResult.success(reasons);
        }

        /**
         * Returns the stored name of a reason.
         *
         * @param reason the reason
         * @return its name in small letters with hyphens, such as {@code slot-gone}
         */
        @NotNull
        private static String stored(@NotNull final AsideReason reason) {
            return reason.name().toLowerCase(Locale.ROOT).replace('_', '-');
        }

        /**
         * Decodes the contributions of an entry.
         *
         * <p>Contributions that do not read, such as a list with an item of another form or two items of one type,
         * written by a newer Parison or by hand, are not an error: the entry keeps the stored field as it is, as an
         * unknown field, and writes it back unchanged.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the stored entry
         * @return the payloads in stored order, empty if the field is absent, or {@code null} if the field does not
         *         read as a list of payloads of distinct types
         */
        @Nullable
        private static <T> List<ContributedPayload> contributions(@NotNull final DynamicOps<T> ops,
                                                                  @NotNull final T input) {
            final T field = ops.get(input, "contributions");
            if (field == null) {
                return List.of();
            }
            final DataResult<Stream<T>> items = ops.getList(field);
            if (items.isError() || !ops.isList(field)) {
                return null;
            }
            final List<ContributedPayload> result = new ArrayList<>();
            final Set<PayloadType> types = new HashSet<>();
            for (final T item : (Iterable<T>) items.result().orElseThrow()::iterator) {
                final DataResult<ContributedPayload> payload = ContributedPayload.CODEC.parse(ops, item);
                if (payload.isError() || !types.add(payload.result().orElseThrow().type())) {
                    return null;
                }
                result.add(payload.result().orElseThrow());
            }
            return result;
        }

        /**
         * Decodes the texts of an entry.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the stored entry
         * @return the texts by locale in stored order, empty if the field is absent, or the first error
         */
        @NotNull
        private <T> DataResult<Map<String, Text>> texts(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            final Map<String, Text> texts = new LinkedHashMap<>();
            final T textsField = ops.get(input, "texts");
            if (textsField == null) {
                return DataResult.success(texts);
            }
            final DataResult<Stream<Pair<T, T>>> entries = ops.getMapEntries(textsField);
            if (entries.isError()) {
                return DataResult.error("Entry.texts: " + entries.error().orElse(""));
            }
            for (final Pair<T, T> text : (Iterable<Pair<T, T>>) entries.result().orElseThrow()::iterator) {
                final DataResult<String> locale = Codecs.STRING.parse(ops, text.first());
                if (locale.isError()) {
                    return DataResult.error("Entry.texts: a locale is not a string: " + locale.error().orElse(""));
                }
                final DataResult<Text> value = TEXT.parse(ops, text.second());
                if (value.isError()) {
                    return DataResult.error("Entry.texts." + locale.result().orElseThrow() + ": "
                            + value.error().orElse(""));
                }
                texts.put(locale.result().orElseThrow(), value.result().orElseThrow());
            }
            return DataResult.success(texts);
        }

        /**
         * Decodes the maximum length of an entry: a number with a whole value.
         *
         * <p>A number such as {@code 12.0} is the whole number 12, as it is in the browser; a fraction or a value out
         * of range is reported like the constructor reports it.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the stored entry
         * @return the maximum length, empty if the field is absent, or an error
         */
        @NotNull
        private static <T> DataResult<OptionalInt> maxLength(@NotNull final DynamicOps<T> ops,
                                                             @NotNull final T input) {
            final T field = ops.get(input, "maxLength");
            if (field == null) {
                return DataResult.success(OptionalInt.empty());
            }
            final DataResult<Number> number = ops.getNumberValue(field);
            if (number.isError() || !ops.isNumber(field)) {
                return DataResult.error("Entry.maxLength: not a number");
            }
            final OptionalInt value = maxLengthOf(number.result().orElseThrow());
            if (value.isEmpty()) {
                return DataResult.error("Entry rejected the decoded values: Invalid maxLength "
                        + number.result().orElseThrow() + "; use a whole number from 1 to " + MAX_LENGTH_LIMIT);
            }
            return DataResult.success(value);
        }

        /**
         * Decodes the earlier source texts of an entry: a map from hash to text.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the stored entry
         * @return the texts by hash in stored order, empty if the field is absent, or an error
         */
        @NotNull
        private static <T> DataResult<Map<String, String>> earlierSources(@NotNull final DynamicOps<T> ops,
                                                                          @NotNull final T input) {
            final Map<String, String> sources = new LinkedHashMap<>();
            final T field = ops.get(input, "earlierSources");
            if (field == null) {
                return DataResult.success(sources);
            }
            final DataResult<Stream<Pair<T, T>>> entries = ops.getMapEntries(field);
            if (entries.isError() || !ops.isMap(field)) {
                return DataResult.error("Entry.earlierSources: not a map");
            }
            for (final Pair<T, T> source : (Iterable<Pair<T, T>>) entries.result().orElseThrow()::iterator) {
                final DataResult<String> hash = Codecs.STRING.parse(ops, source.first());
                final DataResult<String> text = Codecs.STRING.parse(ops, source.second());
                if (hash.isError() || text.isError()) {
                    return DataResult.error("Entry.earlierSources: every earlier source is a text by its hash");
                }
                sources.put(hash.result().orElseThrow(), text.result().orElseThrow());
            }
            return DataResult.success(sources);
        }
    }

    /**
     * The codec of one text, described on {@link TranslationTable}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TextCodec implements Codec<Text> {

        /**
         * The start of every error of a text that does not have the shape of one.
         */
        private static final String INVALID = "Invalid text object: ";

        /**
         * Creates the codec; {@link EntryCodec} holds the one instance.
         */
        TextCodec() {
            // Stateless.
        }

        /**
         * Encodes a text as a map of its known fields, without absent ones, followed by its unknown fields.
         *
         * @param <T>    the data representation
         * @param input  the text
         * @param ops    the operations of the data representation
         * @param prefix ignored, as for every complete value
         * @return the encoded map
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final Text input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            T result = ops.emptyMap();
            result = ops.set(result, "text", ops.createString(input.text()));
            if (input.basis().isPresent()) {
                result = ops.set(result, "basis", ops.createString(input.basis().orElseThrow()));
            }
            if (input.draft()) {
                result = ops.set(result, "draft", ops.createBoolean(true));
            }
            if (input.approved().isPresent()) {
                result = ops.set(result, "approved", ops.createString(input.approved().orElseThrow()));
            }
            if (!input.dismissed().isEmpty()) {
                result = ops.set(result, "dismissed", ops.createList(input.dismissed().stream()
                        .map(ops::createString)));
            }
            if (input.returned().isPresent()) {
                result = ops.set(result, "returned", ops.createString(input.returned().orElseThrow()));
            }
            return DataResult.success(writeUnknownFields(ops, result, input.unknownFields));
        }

        /**
         * Decodes a text.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the stored map
         * @return the text paired with the representation's empty value, or the first error
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<Text, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            if (!ops.isMap(input)) {
                return DataResult.error(INVALID + "a text is a map with a field text");
            }
            final T textField = ops.get(input, "text");
            if (textField == null || !ops.isString(textField)) {
                return DataResult.error(INVALID + "text must be a string");
            }
            final String text = ops.getStringValue(textField).result().orElseThrow();
            final DataResult<Optional<String>> basis = string(ops, input, "basis");
            final DataResult<Optional<String>> approved = string(ops, input, "approved");
            final DataResult<Optional<String>> returned = string(ops, input, "returned");
            for (final DataResult<Optional<String>> field : List.of(basis, approved, returned)) {
                if (field.isError()) {
                    return DataResult.error(field.error().orElse(""));
                }
            }
            final T draftField = ops.get(input, "draft");
            if (draftField != null && !ops.isBoolean(draftField)) {
                return DataResult.error(INVALID + "draft must be a boolean");
            }
            final boolean draft = draftField != null && ops.getBooleanValue(draftField).result().orElseThrow();
            final List<String> dismissed = new ArrayList<>();
            final T dismissedField = ops.get(input, "dismissed");
            if (dismissedField != null) {
                final DataResult<Stream<T>> list = ops.getList(dismissedField);
                if (list.isError() || !ops.isList(dismissedField)) {
                    return DataResult.error(INVALID + "dismissed must be a list of check ids");
                }
                for (final T id : (Iterable<T>) list.result().orElseThrow()::iterator) {
                    if (!ops.isString(id)) {
                        return DataResult.error(INVALID + "dismissed must be a list of check ids");
                    }
                    dismissed.add(ops.getStringValue(id).result().orElseThrow());
                }
            }
            final DataResult<Map<String, JsonNode>> unknown = readUnknownFields(ops, input, TEXT_FIELDS, "Text");
            if (unknown.isError()) {
                return DataResult.error(unknown.error().orElse(""));
            }
            try {
                return DataResult.success(Pair.of(new Text(text, basis.result().orElseThrow(), draft,
                        approved.result().orElseThrow(), dismissed, returned.result().orElseThrow(),
                        unknown.result().orElseThrow()), ops.empty()));
            } catch (final IllegalArgumentException | NullPointerException exception) {
                return rejected(exception, "Text");
            }
        }

        /**
         * Reads an optional string field of a text.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the stored text
         * @param name  the field name
         * @return the string, empty if the field is absent, or an error if it is not a string
         */
        @NotNull
        private static <T> DataResult<Optional<String>> string(@NotNull final DynamicOps<T> ops,
                                                               @NotNull final T input,
                                                               @NotNull final String name) {
            final T field = ops.get(input, name);
            if (field == null) {
                return DataResult.success(Optional.empty());
            }
            if (!ops.isString(field)) {
                return DataResult.error(INVALID + name + " must be a string");
            }
            return DataResult.success(ops.getStringValue(field).result());
        }
    }
}
