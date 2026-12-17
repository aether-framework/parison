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

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.scope.ScopeRef;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one tool, returned by {@link ModuleSpec#tool(ToolRef, ToolProvider)}.
 * {@snippet lang=java id=declareTool :
 * module.tool(GlossaryApi.TERMS_CHANGE, new SetTermsTool())
 *         .title("Set term translations")
 *         .description("Sets the translation of terms in one language; each change names the text it replaces.")
 *         .intent(ToolIntent.CHANGE)
 *         .documents(GlossaryModule.GLOSSARY)
 *         .scope(GlossaryApi.LANGUAGE);
 * }
 *
 * <h2>Rules</h2>
 * {@link ModuleDefinition#of} reports every broken rule as a problem of the declaration:
 * <ul>
 *   <li>The tool belongs to the module, and each tool id is declared once.</li>
 *   <li>The title, the description and the intent are required, each declared once.</li>
 *   <li>Every component of the input record, and of every record it contains, carries a {@link ToolField}
 *       description.</li>
 *   <li>The document types are the module's own: a tool changes only its own module's documents. A tool that names
 *       none may still read; the host refuses edits to types it did not name.</li>
 *   <li>A scope the tool names is declared by the module.</li>
 * </ul>
 *
 * <p>Instances are confined to the thread that runs {@code define}. Parison implements the interface.
 *
 * @param <I> the input record
 * @param <O> the output record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolRef
 */
@ApiStatus.NonExtendable
public interface ToolSpec<I extends Record, O extends Record> {

    /**
     * Declares the name people see for the tool in their client and in Parison's history.
     *
     * @param title the name, for example {@code Set translations}; not blank, at most 64 characters, no line breaks
     * @return this specification
     * @throws NullPointerException if {@code title} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ToolSpec<I, O> title(@NotNull final String title);

    /**
     * Declares what the tool does, for the agent: the sentence it decides by whether to call the tool.
     *
     * <p>Say what the tool does and when to use it, in one to three sentences; describe facts, never instruct the
     * model. Fields are described with {@link ToolField}, not here.
     *
     * @param description the description; not blank, at most 1024 characters
     * @return this specification
     * @throws NullPointerException if {@code description} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ToolSpec<I, O> description(@NotNull final String description);

    /**
     * Declares what the tool does to documents, which the host holds it to.
     *
     * @param intent the intent
     * @return this specification
     * @throws NullPointerException if {@code intent} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ToolSpec<I, O> intent(@NotNull final ToolIntent intent);

    /**
     * Declares the module's document types the tool edits; may be called more than once.
     *
     * @param types the document types, the module's own
     * @return this specification
     * @throws NullPointerException if {@code types} or one of them is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ToolSpec<I, O> documents(@NotNull final DocumentType<?>... types);

    /**
     * Declares a scope of the module the tool's changes fall in, so a person can see before connecting which of their
     * narrowed rights the tool needs; may be called more than once.
     *
     * <p>The declaration informs; the host checks every edit against the scope rules either way, through the document
     * types' resolvers.
     *
     * @param scope the scope, declared by the module
     * @return this specification
     * @throws NullPointerException if {@code scope} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ToolSpec<I, O> scope(@NotNull final ScopeRef scope);

    /**
     * Declares whether calling the tool twice with the same input has the same effect as calling it once.
     *
     * <p>The default is {@code false}. A tool whose edits all name their base is idempotent in effect, since a repeated
     * edit finds its value already there; declare it so clients may retry it.
     *
     * @param idempotent whether a repeated call changes nothing more
     * @return this specification
     */
    @NotNull
    @Contract("_ -> this")
    ToolSpec<I, O> idempotent(final boolean idempotent);
}
