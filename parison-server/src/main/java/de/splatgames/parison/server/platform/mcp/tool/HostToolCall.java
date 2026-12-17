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

package de.splatgames.parison.server.platform.mcp.tool;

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
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import de.splatgames.parison.module.api.tool.internal.RecordedEdits;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The server's side of a module tool's call: the decoded input, and the project's documents and services as the
 * calling agent may read them.
 *
 * <p>Everything the tool reads goes through the open {@link ModuleCall}, which caps it by the agent's access: a
 * document the agent may not read is absent, and pending suggestions are never part of what it reads. The edits the
 * tool records are only collected here; the dispatcher routes and applies them after the tool returned. Used on the
 * request's thread only, as the module call requires.
 *
 * <p>The call is also an {@link ActionCall}: the tool may run actions of its own module and of the modules it depends
 * on, whose edits the dispatcher applies together with the tool's own as one unit, under the agent's rights and its
 * connection's suggestion setting.
 *
 * @param <I> the input record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HostToolDispatcher
 */
public final class HostToolCall<I extends Record> implements ActionCall<I> {

    /**
     * The decoded input.
     */
    @NotNull
    private final I input;

    /**
     * The open module call the reads go through.
     */
    @NotNull
    private final ModuleCall call;

    /**
     * The edits the tool records.
     */
    @NotNull
    private final RecordedEdits edits = new RecordedEdits();

    /**
     * The actions the tool may run.
     */
    @NotNull
    private final Actions actions;

    /**
     * Creates the call.
     *
     * @param input   the decoded input
     * @param call    the open module call the reads go through
     * @param actions the actions the tool may run
     * @throws NullPointerException if an argument is {@code null}
     */
    public HostToolCall(@NotNull final I input, @NotNull final ModuleCall call, @NotNull final Actions actions) {
        this.input = Objects.requireNonNull(input, "input");
        this.call = Objects.requireNonNull(call, "call");
        this.actions = Objects.requireNonNull(actions, "actions");
    }

    /**
     * Returns the actions the tool may run.
     *
     * @return the actions
     */
    @NotNull
    @Override
    public Actions actions() {
        return this.actions;
    }

    /**
     * Counts the edits the tool has recorded so far, so the edits of the actions it runs keep their place.
     *
     * @return the number of edits
     */
    int recorded() {
        return this.edits.edits().size();
    }

    /**
     * Returns the decoded input.
     *
     * @return the input
     */
    @NotNull
    @Override
    public I input() {
        return this.input;
    }

    /**
     * Returns the project's id as text.
     *
     * @return the project
     */
    @NotNull
    @Override
    public String project() {
        return this.call.project();
    }

    /**
     * Returns who calls: the person's display name and the agent's name.
     *
     * @return the caller
     */
    @NotNull
    @Override
    public ToolCaller caller() {
        return this.call.caller();
    }

    /**
     * Returns the module's documents the agent may read.
     *
     * @return the documents
     */
    @NotNull
    @Override
    public ProjectDocuments documents() {
        return this.call.documents();
    }

    /**
     * Returns other modules' services, as the agent may use them.
     *
     * @return the services
     */
    @NotNull
    @Override
    public Services services() {
        return this.call.services();
    }

    /**
     * Returns the collector of the call's edits.
     *
     * @return the edits
     */
    @NotNull
    @Override
    public ToolEdits edits() {
        return this.edits;
    }

    /**
     * Finds one document the agent may read, reading no other document's content.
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
     * Lists the documents of one type the agent may read, without their content.
     *
     * @param type the document type
     * @return the documents ordered by name and then id; empty for a type of a module the call does not read
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ListedDocument> listed(@NotNull final DocumentType<?> type) {
        return this.call.listed(type);
    }

    /**
     * Returns the head of a document stored in parts the agent may read, without its parts.
     *
     * @param <H>      the Java type of the head
     * @param document the document
     * @param head     the class of the head
     * @return the head; empty if the document is missing or unreadable
     * @throws IllegalArgumentException if the document is stored whole or its head is not of that class
     * @throws NullPointerException     if an argument is {@code null}
     */
    @NotNull
    @Override
    public <H> Optional<H> head(@NotNull final DocumentRef document, @NotNull final Class<H> head) {
        return this.call.head(document, head);
    }

    /**
     * Returns the stored parts of one kind and layer of a document the agent may read.
     *
     * @param <P>      the Java type of the kind's content
     * @param document the document
     * @param kind     the kind
     * @param layer    the layer
     * @return the parts by key; empty if the document is missing or unreadable
     * @throws IllegalArgumentException if the document is not stored in parts, has no such kind, or the layer is not
     *                                  one key segment
     * @throws NullPointerException     if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public <P> SortedMap<PartKey, P> parts(@NotNull final DocumentRef document,
                                           @NotNull final PartKind<P> kind,
                                           @NotNull final String layer) {
        return this.call.parts(document, kind, layer);
    }

    /**
     * Returns no calling module: a tool is the outermost code of an agent's call.
     *
     * @return empty
     */
    @NotNull
    @Override
    public Optional<ModuleId> callingModule() {
        return Optional.empty();
    }

    /**
     * Tells which module a document belongs to and whether the person, through the agent, may change it.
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
     * Tells whether a document of the tool's module holds something, also one the agent's person cannot read or one in
     * the trash.
     *
     * @param <T>   the content type
     * @param type  a document type of the tool's module
     * @param holds tells whether a document's complete content holds it
     * @return where it is held
     */
    @NotNull
    @Override
    public <T> HeldElsewhere elsewhere(@NotNull final DocumentType<T> type,
                                       @NotNull final Predicate<? super T> holds) {
        return this.call.elsewhere(type, holds);
    }
}
