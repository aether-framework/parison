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
package de.splatgames.parison.examples.agent;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The content of an example glossary: terms and their translations by language.
 *
 * <p>Terms are an array of objects with an {@code id}, so the history and the tools name a translation by the term's
 * id, as in {@code /terms/{sword}/translations/ja}.
 *
 * @param terms the terms
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Glossary(@NotNull @Unmodifiable List<Term> terms) {

    /**
     * Copies the terms.
     *
     * @throws NullPointerException if {@code terms} or one of them is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Glossary {
        terms = List.copyOf(terms);
    }

    /**
     * Returns a glossary without terms.
     *
     * @return the content of a new glossary
     */
    @NotNull
    @Contract(pure = true)
    public static Glossary empty() {
        return new Glossary(List.of());
    }

    /**
     * One term with its translations.
     *
     * @param id           the term's id, unique in its glossary, for example {@code sword}
     * @param translations the translations by language code
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Term(@NotNull String id, @NotNull @Unmodifiable Map<String, String> translations) {

        /**
         * Validates the id and copies the translations, sorted by language.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Term {
            Objects.requireNonNull(id, "id");
            translations = Collections.unmodifiableMap(new TreeMap<>(translations));
        }
    }
}
