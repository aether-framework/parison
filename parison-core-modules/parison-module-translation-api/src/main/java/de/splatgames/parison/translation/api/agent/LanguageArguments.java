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

package de.splatgames.parison.translation.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The arguments of {@link TranslationAgents#REVIEW_UNTRANSLATED} and {@link TranslationAgents#PROOFREAD_LANGUAGE}: the
 * language to work in and, if the work is about one table, that table.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param language the language code
 * @param table    the id of one table, or empty for every table
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LanguageArguments(
        @ToolField(value = "Language code to work in", example = "ja") @NotNull String language,
        @ToolField("Id of one translation table; absent for every table") @NotNull Optional<String> table) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LanguageArguments {
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(table, "table");
    }
}
