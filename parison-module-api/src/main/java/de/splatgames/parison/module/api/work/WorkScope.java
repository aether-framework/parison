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

package de.splatgames.parison.module.api.work;

import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Where in a document a piece of open work sits: a language, or a plain name such as a map region or a chapter.
 *
 * <p>A {@link WorkCount} without a scope counts work of the whole document. A count with a scope counts the work of
 * one part, so the start page can show a person only the work in their part: a voice director who records Japanese
 * sees the Japanese lines to record, a level designer who owns the cave sees the cave's unplaced spawn points.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=workScopes :
 * final WorkScope japanese = WorkScope.language("ja");
 * final WorkScope cave = WorkScope.of("Cave");
 * }
 *
 * <h2>Contract</h2>
 * The rules are those of {@link ProgressFacet} ids, so a scope and a facet of the same part can share their id:
 * <ul>
 *   <li>A {@link ProgressFacet.Kind#LANGUAGE language} scope's id is a well-formed BCP 47 language tag, see
 *       {@link ProgressFacet#isLanguageTag(String)}. Parison shows it as the name of the language, and the language
 *       focus a person chooses in a project is matched against it.</li>
 *   <li>A {@link ProgressFacet.Kind#PLAIN plain} scope's id is shown as written: not blank, at most
 *       {@value ProgressFacet#MAX_ID_LENGTH} characters, no control character such as a line break.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe. Two scopes are equal when kind and id are equal.
 *
 * @param kind how to read the id
 * @param id   the language tag for {@link ProgressFacet.Kind#LANGUAGE}, the name to show for
 *             {@link ProgressFacet.Kind#PLAIN}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorkCount
 */
public record WorkScope(@NotNull ProgressFacet.Kind kind, @NotNull String id) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code id} is blank, longer than {@value ProgressFacet#MAX_ID_LENGTH}
     *                                  characters or contains a control character, or {@code kind} is
     *                                  {@link ProgressFacet.Kind#LANGUAGE} and {@code id} is not a well-formed
     *                                  language tag; the message names the id
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WorkScope {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("A work scope id must not be blank");
        }
        if (id.length() > ProgressFacet.MAX_ID_LENGTH) {
            throw new IllegalArgumentException("The work scope id \"" + id.substring(0, ProgressFacet.MAX_ID_LENGTH)
                    + "...\" has " + id.length() + " characters; the maximum is " + ProgressFacet.MAX_ID_LENGTH);
        }
        if (id.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("The work scope id \"" + id.strip() + "\" contains a control "
                    + "character such as a line break; use a short single-line name");
        }
        if (kind == ProgressFacet.Kind.LANGUAGE && !ProgressFacet.isLanguageTag(id)) {
            throw new IllegalArgumentException("The language work scope \"" + id + "\" is not a well-formed BCP 47 "
                    + "language tag; use a tag such as en, ja or pt-BR, or WorkScope.of(...) for a part that is not "
                    + "a language");
        }
    }

    /**
     * Returns the scope of one language.
     *
     * @param languageTag the BCP 47 language tag, for example {@code ja} or {@code pt-BR}
     * @return the scope
     * @throws NullPointerException if {@code languageTag} is {@code null}
     * @throws IllegalArgumentException if {@code languageTag} is not a well-formed language tag
     */
    @NotNull
    @Contract("_ -> new")
    public static WorkScope language(@NotNull final String languageTag) {
        return new WorkScope(ProgressFacet.Kind.LANGUAGE, languageTag);
    }

    /**
     * Returns the scope of a part of a document that is not a language, shown by its name.
     *
     * @param name the name people know the part by, for example {@code Cave} or {@code Chapter 2}
     * @return the scope
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank, too long or contains a control character
     */
    @NotNull
    @Contract("_ -> new")
    public static WorkScope of(@NotNull final String name) {
        return new WorkScope(ProgressFacet.Kind.PLAIN, name);
    }

    /**
     * Returns the scope that matches a progress facet: a language scope for a language facet, a plain one otherwise.
     *
     * @param facet the facet
     * @return the scope with the facet's kind and id
     * @throws NullPointerException if {@code facet} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static WorkScope of(@NotNull final ProgressFacet facet) {
        Objects.requireNonNull(facet, "facet");
        return new WorkScope(facet.kind(), facet.id());
    }
}
