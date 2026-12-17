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

package de.splatgames.parison.server.platform.modules.action;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.Actions;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.module.api.tool.internal.RecordedEdits;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The call one action's code receives: its input, the documents its module may read for the person, the edits it
 * records, and the actions it may run in turn.
 *
 * <p>Everything but the edits and the nested actions is the {@link ModuleCall} the runner opened for the action's
 * module, so an action reads exactly what a tool of the same module would read for the same person. Instances belong to
 * the thread that runs the action and are not thread-safe.
 *
 * @param <I> the input record
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HostActionCall<I extends Record> implements ActionCall<I> {

    /**
     * The input.
     */
    @NotNull
    private final I input;

    /**
     * The module's call.
     */
    @NotNull
    private final ModuleCall call;

    /**
     * The actions it may run.
     */
    @NotNull
    private final Actions actions;

    /**
     * The edits it records.
     */
    @NotNull
    private final RecordedEdits edits = new RecordedEdits();

    /**
     * The module whose action or tool runs this action, or {@code null} for browser code.
     */
    @Nullable
    private final ModuleId caller;

    /**
     * Creates the call.
     *
     * @param input   the input
     * @param call    the module's call
     * @param actions the actions the code may run
     * @param caller  the module whose action or tool runs this action, or {@code null} for browser code
     * @throws NullPointerException if {@code input}, {@code call} or {@code actions} is {@code null}
     */
    HostActionCall(@NotNull final I input,
                   @NotNull final ModuleCall call,
                   @NotNull final Actions actions,
                   @Nullable final ModuleId caller) {
        this.input = Objects.requireNonNull(input, "input");
        this.call = Objects.requireNonNull(call, "call");
        this.actions = Objects.requireNonNull(actions, "actions");
        this.caller = caller;
    }

    /**
     * Returns the module whose action or tool runs this action.
     *
     * @return the module, or empty when a person's browser code runs it
     */
    @NotNull
    @Override
    public Optional<ModuleId> callingModule() {
        return Optional.ofNullable(this.caller);
    }

    /**
     * Tells which module a document belongs to and whether the person or agent may change it.
     *
     * @param document the document
     * @return the rights, or empty if the document is in the trash, does not exist or cannot be read
     */
    @NotNull
    @Override
    public Optional<DocumentRights> rights(@NotNull final DocumentRef document) {
        return this.call.rights(document);
    }

    /**
     * Tells whether a document of the action's module holds something, also one the person cannot read or one in the
     * trash.
     *
     * @param <T>   the content type
     * @param type  a document type of the action's module
     * @param holds tells whether a document's complete content holds it
     * @return where it is held
     */
    @NotNull
    @Override
    public <T> HeldElsewhere elsewhere(@NotNull final DocumentType<T> type,
                                       @NotNull final Predicate<? super T> holds) {
        return this.call.elsewhere(type, holds);
    }

    /**
     * Returns the input.
     *
     * @return the input
     */
    @NotNull
    @Override
    public I input() {
        return this.input;
    }

    /**
     * Returns the project's id.
     *
     * @return the id
     */
    @NotNull
    @Override
    public String project() {
        return this.call.project();
    }

    /**
     * Returns the person who runs the action; the agent is always empty.
     *
     * @return the caller
     */
    @NotNull
    @Override
    public ToolCaller caller() {
        return this.call.caller();
    }

    /**
     * Returns the documents the module may read for the person.
     *
     * @return the documents
     */
    @NotNull
    @Override
    public ProjectDocuments documents() {
        return this.call.documents();
    }

    /**
     * Returns the services of the module.
     *
     * @return the services
     */
    @NotNull
    @Override
    public Services services() {
        return this.call.services();
    }

    /**
     * Returns the edits the action records.
     *
     * @return the edits
     */
    @NotNull
    @Override
    public RecordedEdits edits() {
        return this.edits;
    }

    /**
     * Returns the actions the action may run in turn.
     *
     * @return the actions
     */
    @NotNull
    @Override
    public Actions actions() {
        return this.actions;
    }

    /**
     * Finds one document the person may read, reading no other document's content.
     *
     * @param <T>      the content type
     * @param type     the document type
     * @param document the document's id
     * @return the document; empty if it is missing or unreadable
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public <T> Optional<ProjectDocument<T>> find(@NotNull final DocumentType<T> type,
                                                 @NotNull final DocumentRef document) {
        return this.call.find(type, document);
    }

    /**
     * Lists the documents of a type the module may read.
     *
     * @param type the type
     * @return the documents
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ListedDocument> listed(@NotNull final DocumentType<?> type) {
        return this.call.listed(type);
    }

    /**
     * Reads a document's head.
     *
     * @param <H>      the head's class
     * @param document the document
     * @param head     the head's class
     * @return the head, or empty if the document cannot be read
     */
    @NotNull
    @Override
    public <H> Optional<H> head(@NotNull final DocumentRef document, @NotNull final Class<H> head) {
        return this.call.head(document, head);
    }

    /**
     * Reads the parts of one layer of a document.
     *
     * @param <P>      the part's class
     * @param document the document
     * @param kind     the part kind
     * @param layer    the layer
     * @return the parts by key
     */
    @NotNull
    @Unmodifiable
    @Override
    public <P> SortedMap<PartKey, P> parts(@NotNull final DocumentRef document,
                                           @NotNull final PartKind<P> kind,
                                           @NotNull final String layer) {
        return this.call.parts(document, kind, layer);
    }
}
