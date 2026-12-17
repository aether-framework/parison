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


package de.splatgames.parison.module.api.document;

import de.splatgames.parison.module.api.work.ProgressFacet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The languages a project's game ships in, with the language its texts are first written in.
 *
 * <p>A project keeps one list, for example "English (source), German, Japanese". Adding a language to the project adds
 * it to every document that works in languages, and new documents start with the project's languages; see
 * {@link DocumentSpec#languages(java.util.function.Function, java.util.function.BiFunction)}. What a language means
 * for a document is the module's business: a text table gets a column, a dialogue gets voice lines to record, a map
 * gets the texts on its signs. Parison only keeps the list and hands it over.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=projectLanguages :
 * final ProjectLanguages starely = ProjectLanguages.of("en", "de", "ja");
 * final List<String> toAdd = starely.missingFrom(List.of("en", "ja"));
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Every language is a well-formed BCP 47 tag by {@link ProgressFacet#isLanguageTag(String)}, kept as written.
 *       Tags compare without regard to case, so {@code pt-BR} and {@code pt-br} are the same language and a list
 *       holds each language once.</li>
 *   <li>The source language, when there is one, is in the list. A project without languages has no source
 *       language.</li>
 *   <li>The list keeps its order: the order in which people see the languages.</li>
 *   <li>At most {@value #MAX_LANGUAGES} languages.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe. Two instances are equal when the source and the list are equal as
 * written.
 *
 * @param source    the language texts are first written in, empty if the project names none
 * @param languages every language of the project, the source among them, in the order people see them
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ProjectLanguages(@NotNull Optional<String> source, @NotNull @Unmodifiable List<String> languages) {

    /**
     * The most languages a project keeps.
     */
    public static final int MAX_LANGUAGES = 100;

    /**
     * A project without languages.
     */
    @NotNull
    private static final ProjectLanguages NONE = new ProjectLanguages(Optional.empty(), List.of());

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null} or {@code languages} contains {@code null}
     * @throws IllegalArgumentException if a language is no well-formed tag, a language appears twice, the source is not
     *                                  in the list, or the list is longer than {@value #MAX_LANGUAGES}; the message
     *                                  names the language
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProjectLanguages {
        Objects.requireNonNull(source, "source");
        languages = List.copyOf(Objects.requireNonNull(languages, "languages"));
        if (languages.size() > MAX_LANGUAGES) {
            throw new IllegalArgumentException("A project has " + languages.size() + " languages; the maximum is "
                    + MAX_LANGUAGES);
        }
        final Set<String> seen = new HashSet<>();
        for (final String language : languages) {
            if (!ProgressFacet.isLanguageTag(language)) {
                throw new IllegalArgumentException("\"" + language + "\" is not a well-formed BCP 47 language tag; "
                        + "use a tag such as en, ja or pt-BR");
            }
            if (!seen.add(key(language))) {
                throw new IllegalArgumentException("The language " + language + " appears more than once");
            }
        }
        if (source.isPresent() && !seen.contains(key(source.get()))) {
            throw new IllegalArgumentException("The source language " + source.get() + " is not one of the "
                    + "project's languages; add it to the list");
        }
    }

    /**
     * Returns the languages of a project without languages.
     *
     * @return no source and no languages
     */
    @NotNull
    public static ProjectLanguages none() {
        return NONE;
    }

    /**
     * Returns a project's languages with the source language first.
     *
     * @param source the source language
     * @param others the other languages, in the order people see them
     * @return the languages
     * @throws NullPointerException     if an argument is {@code null} or {@code others} contains {@code null}
     * @throws IllegalArgumentException if a language breaks the contract
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ProjectLanguages of(@NotNull final String source, @NotNull final String... others) {
        Objects.requireNonNull(source, "source");
        final List<String> all = new ArrayList<>(others.length + 1);
        all.add(source);
        all.addAll(List.of(others));
        return new ProjectLanguages(Optional.of(source), all);
    }

    /**
     * Tells whether the project names no language.
     *
     * @return {@code true} if the list is empty
     */
    public boolean isEmpty() {
        return this.languages.isEmpty();
    }

    /**
     * Tells whether a language is one of the project's.
     *
     * @param language the BCP 47 tag
     * @return {@code true} if the list holds the language, compared without regard to case
     * @throws NullPointerException if {@code language} is {@code null}
     */
    public boolean contains(@NotNull final String language) {
        Objects.requireNonNull(language, "language");
        final String wanted = key(language);
        return this.languages.stream().anyMatch(own -> key(own).equals(wanted));
    }

    /**
     * Returns the project's languages that a document lacks.
     *
     * @param documentLanguages the languages the document works in
     * @return the project's languages not among them, in the project's order
     * @throws NullPointerException if {@code documentLanguages} is or contains {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<String> missingFrom(@NotNull final Collection<String> documentLanguages) {
        final Set<String> present = keys(documentLanguages);
        return this.languages.stream().filter(language -> !present.contains(key(language))).toList();
    }

    /**
     * Returns the languages of a document that the project does not have.
     *
     * @param documentLanguages the languages the document works in
     * @return those not in the project, in the document's order, each once
     * @throws NullPointerException if {@code documentLanguages} is or contains {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<String> extraIn(@NotNull final Collection<String> documentLanguages) {
        final Set<String> own = keys(this.languages);
        final Set<String> seen = new HashSet<>();
        return documentLanguages.stream()
                .filter(language -> !own.contains(key(language)) && seen.add(key(language)))
                .toList();
    }

    /**
     * Returns the form in which tags are compared.
     *
     * @param language the tag
     * @return the tag in lower case
     */
    @NotNull
    static String key(@NotNull final String language) {
        return Objects.requireNonNull(language, "language").toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the comparison forms of tags.
     *
     * @param languages the tags
     * @return their lower-case forms
     */
    @NotNull
    private static Set<String> keys(@NotNull final Collection<String> languages) {
        final Set<String> keys = new HashSet<>();
        for (final String language : Objects.requireNonNull(languages, "languages")) {
            keys.add(key(language));
        }
        return keys;
    }
}
