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
package de.splatgames.parison.module.api.tool;

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.scope.ScopeRef;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A checked tool declaration, as the server reads it from a module's definition.
 *
 * <p>Instances are immutable and thread-safe as far as the provider is.
 *
 * @param <I>         the input record
 * @param <O>         the output record
 * @param ref         the tool
 * @param title       the name people see
 * @param description what the tool does, for the agent
 * @param intent      what the tool does to documents
 * @param documents   the document types the tool edits, in declaration order, each once
 * @param scopes      the scopes the tool's changes fall in, in declaration order, each once
 * @param idempotent  whether a repeated call changes nothing more
 * @param provider    the tool's code
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolSpec
 */
public record ToolDefinition<I extends Record, O extends Record>(@NotNull ToolRef<I, O> ref,
                                                                 @NotNull String title,
                                                                 @NotNull String description,
                                                                 @NotNull ToolIntent intent,
                                                                 @NotNull @Unmodifiable List<DocumentType<?>> documents,
                                                                 @NotNull @Unmodifiable List<ScopeRef> scopes,
                                                                 boolean idempotent,
                                                                 @NotNull ToolProvider<I, O> provider) {

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ToolDefinition {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(intent, "intent");
        documents = List.copyOf(documents);
        scopes = List.copyOf(scopes);
        Objects.requireNonNull(provider, "provider");
    }
}
