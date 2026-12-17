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

package de.splatgames.parison.module.api.activity;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The checked declaration of one activity, as part of a {@link ModuleDefinition}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id          the id of the activity, unique in the module
 * @param displayName the name people choose the activity by, with its translations
 * @param description the one-line description with its translations, empty if the module declares none
 * @param areas       the document types the activity opens first, in declaration order; all document types of the
 *                    module, in their declaration order, if the module names none
 * @param perLanguage whether a person does the activity in one language at a time
 * @param inSourceLanguage whether a person does the activity in the project's source language
 * @param illustration the name of the illustration on the activity's card, empty if the module declares none
 * @param demo        the name of the live demo on the activity's card, which the module contributes in its browser
 *                    code, empty if the module names none
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActivitySpec
 */
public record ActivityDefinition(@NotNull String id,
                                 @NotNull LocalizedText displayName,
                                 @NotNull Optional<LocalizedText> description,
                                 @NotNull @Unmodifiable List<DocumentType<?>> areas,
                                 boolean perLanguage,
                                 boolean inSourceLanguage,
                                 @NotNull Optional<String> illustration,
                                 @NotNull Optional<String> demo) {

    /**
     * Validates the components and copies the areas.
     *
     * @throws NullPointerException if a component is {@code null} or {@code areas} contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ActivityDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(description, "description");
        areas = List.copyOf(Objects.requireNonNull(areas, "areas"));
        Objects.requireNonNull(illustration, "illustration");
        Objects.requireNonNull(demo, "demo");
    }

    /**
     * Creates the definition of an activity without a live demo.
     *
     * @param id               the id of the activity
     * @param displayName      the name people choose the activity by
     * @param description      the one-line description, empty for none
     * @param areas            the document types the activity opens first
     * @param perLanguage      whether a person does the activity in one language at a time
     * @param inSourceLanguage whether a person does the activity in the project's source language
     * @param illustration     the name of the illustration on the activity's card, empty for none
     * @throws NullPointerException if an argument is {@code null} or {@code areas} contains {@code null}
     */
    public ActivityDefinition(@NotNull final String id,
                              @NotNull final LocalizedText displayName,
                              @NotNull final Optional<LocalizedText> description,
                              @NotNull final List<DocumentType<?>> areas,
                              final boolean perLanguage,
                              final boolean inSourceLanguage,
                              @NotNull final Optional<String> illustration) {
        this(id, displayName, description, areas, perLanguage, inSourceLanguage, illustration, Optional.empty());
    }

    /**
     * Creates the definition of an activity that is not done in the source language and has no illustration.
     *
     * @param id          the id of the activity
     * @param displayName the name people choose the activity by
     * @param description the one-line description, empty for none
     * @param areas       the document types the activity opens first
     * @param perLanguage whether a person does the activity in one language at a time
     * @throws NullPointerException if an argument is {@code null} or {@code areas} contains {@code null}
     */
    public ActivityDefinition(@NotNull final String id,
                              @NotNull final LocalizedText displayName,
                              @NotNull final Optional<LocalizedText> description,
                              @NotNull final List<DocumentType<?>> areas,
                              final boolean perLanguage) {
        this(id, displayName, description, areas, perLanguage, false, Optional.empty(), Optional.empty());
    }
}
