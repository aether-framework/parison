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

import java.util.Collection;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;

/**
 * How documents of one type work in the project's languages: which languages a document has, and how it takes on the
 * project's languages.
 *
 * <p>A module declares it with
 * {@link DocumentSpec#languages(Function, BiFunction)}; {@link DocumentDefinition#languagesOf(Object)} and
 * {@link DocumentDefinition#adoptLanguages(Object, ProjectLanguages)} call the two functions with the checks of that
 * method's contract.
 *
 * <p>Instances are immutable and thread-safe as far as the two functions are.
 *
 * @param <T>   the Java type of the document content
 * @param read  returns the languages a document works in
 * @param adopt returns the document with the project's languages taken on
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DocumentLanguages<T>(@NotNull Function<? super T, ? extends Collection<String>> read,
                                   @NotNull BiFunction<? super T, ? super ProjectLanguages, ? extends T> adopt) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentLanguages {
        Objects.requireNonNull(read, "read");
        Objects.requireNonNull(adopt, "adopt");
    }
}
