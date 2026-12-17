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


package de.splatgames.parison.module.api.action;

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The checked declaration of an action, as {@link de.splatgames.parison.module.api.ModuleDefinition#actions()} lists
 * it.
 *
 * <p>Instances are immutable and thread-safe as far as the provider is.
 *
 * @param <I>       the input record
 * @param <O>       the output record
 * @param ref       the action
 * @param title     the name people see in the history
 * @param intent    what the action does to documents
 * @param documents the module's document types the action edits, in declaration order
 * @param scopes    the scopes the action's changes fall in, in declaration order
 * @param provider  the action's code
 * @param nestedOnly whether only actions and agent tools run the action, never browser code directly; see
 *                   {@link ActionSpec#nestedOnly()}
 * @param creates   the document types the action makes for the generic creation tool, each with the function that
 *                  turns an agent's request into the action's input; see {@link ActionSpec#creates}
 * @param texts     the document types whose owned texts the action writes for the generic text tool, each with
 *                  the slots its documents have and the function that turns one text into the action's input; see
 *                  {@link ActionSpec#writesTexts}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActionSpec
 */
public record ActionDefinition<I extends Record, O extends Record>(@NotNull ActionRef<I, O> ref,
                                                                   @NotNull String title,
                                                                   @NotNull ToolIntent intent,
                                                                   @NotNull @Unmodifiable
                                                                   List<DocumentType<?>> documents,
                                                                   @NotNull @Unmodifiable List<ScopeRef> scopes,
                                                                   @NotNull ActionProvider<I, O> provider,
                                                                   boolean nestedOnly,
                                                                   @NotNull @Unmodifiable
                                                                   Map<DocumentType<?>, Function<? super NewDocument,
                                                                           ? extends I>> creates,
                                                                   @NotNull @Unmodifiable
                                                                   Map<DocumentType<?>,
                                                                           TextWriter<? extends I>> texts) {

    /**
     * Validates the components and copies the lists and maps.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ActionDefinition {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(intent, "intent");
        documents = List.copyOf(documents);
        scopes = List.copyOf(scopes);
        Objects.requireNonNull(provider, "provider");
        creates = Map.copyOf(creates);
        texts = Map.copyOf(texts);
    }

    /**
     * Creates the declaration of an action that the generic creation and text tools do not use.
     *
     * @param ref        the action
     * @param title      the name people see in the history
     * @param intent     what the action does to documents
     * @param documents  the module's document types the action edits, in declaration order
     * @param scopes     the scopes the action's changes fall in, in declaration order
     * @param provider   the action's code
     * @param nestedOnly whether only actions and agent tools run the action, never browser code directly
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    public ActionDefinition(@NotNull final ActionRef<I, O> ref,
                            @NotNull final String title,
                            @NotNull final ToolIntent intent,
                            @NotNull final List<DocumentType<?>> documents,
                            @NotNull final List<ScopeRef> scopes,
                            @NotNull final ActionProvider<I, O> provider,
                            final boolean nestedOnly) {
        this(ref, title, intent, documents, scopes, provider, nestedOnly, Map.of(), Map.of());
    }

    /**
     * Creates the declaration of an action that browser code may run directly.
     *
     * @param ref       the action
     * @param title     the name people see in the history
     * @param intent    what the action does to documents
     * @param documents the module's document types the action edits, in declaration order
     * @param scopes    the scopes the action's changes fall in, in declaration order
     * @param provider  the action's code
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    public ActionDefinition(@NotNull final ActionRef<I, O> ref,
                            @NotNull final String title,
                            @NotNull final ToolIntent intent,
                            @NotNull final List<DocumentType<?>> documents,
                            @NotNull final List<ScopeRef> scopes,
                            @NotNull final ActionProvider<I, O> provider) {
        this(ref, title, intent, documents, scopes, provider, false);
    }
}
