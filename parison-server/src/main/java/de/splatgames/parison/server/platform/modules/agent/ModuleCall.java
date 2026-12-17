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
package de.splatgames.parison.server.platform.modules.agent;

import de.splatgames.parison.module.api.ModuleId;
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
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One call to a module's code on behalf of an actor: the project, who asks, and what they may read, as a tool, a
 * prompt or a resource provider receives them.
 *
 * <p>{@link ModuleCalls#open} creates a call; the code that opened it closes it when the request ends, best with
 * try-with-resources. The documents and services refuse to work after {@link #close()} and on any other thread than
 * the one that opened the call, so module code that keeps them reads nothing later.
 *
 * <p>Instances are confined to the thread that opened them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleCall implements AutoCloseable {

    /**
     * The project.
     */
    @NotNull
    private final UUID projectId;

    /**
     * The module whose code is called.
     */
    @NotNull
    private final ModuleId module;

    /**
     * Who asks.
     */
    @NotNull
    private final ToolCaller caller;

    /**
     * The documents the actor may read of the module's own types and of the modules it depends on.
     */
    @NotNull
    private final CappedDocuments documents;

    /**
     * The services of other modules, as the actor may use them.
     */
    @NotNull
    private final Services services;

    /**
     * When the call ends.
     */
    @NotNull
    private final Lifetime lifetime;

    /**
     * Tells which module a document belongs to and what the actor may do with it.
     */
    @NotNull
    private final Function<DocumentRef, Optional<DocumentRights>> rights;

    /**
     * Tells whether a document the actor cannot read, or one in the trash, holds something.
     */
    @NotNull
    private final Lookup lookup;

    /**
     * Creates a call that knows the rights of no document.
     *
     * @param projectId the project
     * @param module    the module whose code is called
     * @param caller    who asks
     * @param documents the documents the actor may read of the module's own types and of its dependencies
     * @param services  the services of other modules, as the actor may use them
     * @param lifetime  when the call ends; {@link #close()} ends it
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModuleCall(@NotNull final UUID projectId,
                      @NotNull final ModuleId module,
                      @NotNull final ToolCaller caller,
                      @NotNull final CappedDocuments documents,
                      @NotNull final Services services,
                      @NotNull final Lifetime lifetime) {
        this(projectId, module, caller, documents, services, lifetime, document -> Optional.empty());
    }

    /**
     * Creates a call that finds nothing outside the actor's documents.
     *
     * @param projectId the project
     * @param module    the module whose code is called
     * @param caller    who asks
     * @param documents the documents the actor may read of the module's own types and of its dependencies
     * @param services  the services of other modules, as the actor may use them
     * @param lifetime  when the call ends; {@link #close()} ends it
     * @param rights    tells which module a document of the project outside the trash belongs to and whether the
     *                  actor may change it; empty for a document the actor may not read
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModuleCall(@NotNull final UUID projectId,
                      @NotNull final ModuleId module,
                      @NotNull final ToolCaller caller,
                      @NotNull final CappedDocuments documents,
                      @NotNull final Services services,
                      @NotNull final Lifetime lifetime,
                      @NotNull final Function<DocumentRef, Optional<DocumentRights>> rights) {
        this(projectId, module, caller, documents, services, lifetime, rights, Lookup.NOWHERE);
    }

    /**
     * Creates a call.
     *
     * @param projectId the project
     * @param module    the module whose code is called
     * @param caller    who asks
     * @param documents the documents the actor may read of the module's own types and of its dependencies
     * @param services  the services of other modules, as the actor may use them
     * @param lifetime  when the call ends; {@link #close()} ends it
     * @param rights    tells which module a document of the project outside the trash belongs to and whether the
     *                  actor may change it; empty for a document the actor may not read
     * @param lookup    tells whether a document the actor cannot read, or one in the trash, holds something
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModuleCall(@NotNull final UUID projectId,
                      @NotNull final ModuleId module,
                      @NotNull final ToolCaller caller,
                      @NotNull final CappedDocuments documents,
                      @NotNull final Services services,
                      @NotNull final Lifetime lifetime,
                      @NotNull final Function<DocumentRef, Optional<DocumentRights>> rights,
                      @NotNull final Lookup lookup) {
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.rights = Objects.requireNonNull(rights, "rights");
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.module = Objects.requireNonNull(module, "module");
        this.caller = Objects.requireNonNull(caller, "caller");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.services = Objects.requireNonNull(services, "services");
        this.lifetime = Objects.requireNonNull(lifetime, "lifetime");
    }

    /**
     * Returns the project's id.
     *
     * @return the project
     */
    @NotNull
    public UUID projectId() {
        return this.projectId;
    }

    /**
     * Returns the project's id as module code sees it.
     *
     * @return the project's id as text
     */
    @NotNull
    public String project() {
        return this.projectId.toString();
    }

    /**
     * Returns the module whose code is called.
     *
     * @return the module's id
     */
    @NotNull
    public ModuleId module() {
        return this.module;
    }

    /**
     * Returns who asks.
     *
     * @return the person's display name and the agent's name
     */
    @NotNull
    public ToolCaller caller() {
        return this.caller;
    }

    /**
     * Returns the documents the actor may read of the module's own types and of the modules it depends on.
     *
     * @return the documents
     */
    @NotNull
    public ProjectDocuments documents() {
        return this.documents;
    }

    /**
     * Finds one document the actor may read, reading no other document's content.
     *
     * @param <T>      the content type
     * @param type     the document type
     * @param document the document's id
     * @return the document; empty if it is missing or unreadable
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public <T> Optional<ProjectDocument<T>> find(@NotNull final DocumentType<T> type,
                                                 @NotNull final DocumentRef document) {
        return this.documents.find(type, document);
    }

    /**
     * Lists the documents of one type the actor may read, without their content.
     *
     * @param type the document type
     * @return the documents ordered by name and then id; empty for a type of a module the call does not read
     * @throws NullPointerException  if {@code type} is {@code null}
     * @throws IllegalStateException if the call ended or the calling thread is not the call's
     */
    @NotNull
    @Unmodifiable
    public List<ListedDocument> listed(@NotNull final DocumentType<?> type) {
        return this.documents.listed(type);
    }

    /**
     * Returns the head of a document stored in parts, read without its parts, if the actor may read it; what a tool's
     * {@code ToolCall.head(...)} answers.
     *
     * @param <H>      the Java type of the head
     * @param document the document
     * @param head     the class of the head of the document's type
     * @return the head; empty if the document does not exist, belongs to a module the call does not read, or the
     *         actor may not read it
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the document's type is stored whole, or its head is not of that class
     * @throws IllegalStateException    if the call ended or the calling thread is not the call's
     */
    @NotNull
    public <H> Optional<H> head(@NotNull final DocumentRef document, @NotNull final Class<H> head) {
        return this.documents.head(document, head);
    }

    /**
     * Tells which module a document belongs to and whether the actor may change it, for any module's document; what
     * an action's {@code ActionCall.rights(...)} answers.
     *
     * @param document the document
     * @return the rights; empty if the document does not exist in the project, is in the trash or the actor may not
     *         read it
     * @throws NullPointerException  if {@code document} is {@code null}
     * @throws IllegalStateException if the call ended or the calling thread is not the call's
     */
    @NotNull
    public Optional<DocumentRights> rights(@NotNull final DocumentRef document) {
        Objects.requireNonNull(document, "document");
        this.requireOpen();
        return Objects.requireNonNull(this.rights.apply(document), "rights");
    }

    /**
     * Tells whether a document of the called module holds something, also one the actor cannot read or one in the
     * trash; what an action's {@code ActionCall.elsewhere(...)} answers.
     *
     * @param <T>   the content type
     * @param type  a document type of the called module that is stored whole
     * @param holds tells whether a document's complete content holds it
     * @return where it is held
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the type belongs to another module or is stored in parts
     * @throws IllegalStateException    if the call ended or the calling thread is not the call's
     */
    @NotNull
    public <T> HeldElsewhere elsewhere(@NotNull final DocumentType<T> type,
                                       @NotNull final Predicate<? super T> holds) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(holds, "holds");
        this.requireOpen();
        return this.lookup.find(type, holds);
    }

    /**
     * Refuses a use outside the call.
     *
     * @throws IllegalStateException if the call ended or the calling thread is not the call's
     */
    private void requireOpen() {
        if (!this.lifetime.isOpen()) {
            throw new IllegalStateException("The module call is over or runs on another thread; it reads only "
                    + "while it lasts, on the thread that runs it");
        }
    }

    /**
     * Returns the parts of one kind and layer of a document stored in parts, if the actor may read it; what a tool's
     * {@code ToolCall.parts(...)} answers.
     *
     * @param <P>      the Java type of the kind's content
     * @param document the document
     * @param kind     the kind of the parts
     * @param layer    the layer, the key segment after the kind's name
     * @return the parts by key, sorted; empty if the document does not exist, belongs to another module, or the actor
     *         may not read it
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the document's type is not stored in parts, has no such kind, or the layer
     *                                  is not one key segment
     * @throws IllegalStateException    if the call ended or the calling thread is not the call's
     */
    @NotNull
    @Unmodifiable
    public <P> SortedMap<PartKey, P> parts(@NotNull final DocumentRef document,
                                           @NotNull final PartKind<P> kind,
                                           @NotNull final String layer) {
        return this.documents.parts(document, kind, layer);
    }

    /**
     * Returns the services of other modules, as the actor may use them.
     *
     * @return the services
     */
    @NotNull
    public Services services() {
        return this.services;
    }

    /**
     * Tells whether the call is still going on and the calling thread is its own.
     *
     * @return {@code true} while the documents and services may be used
     */
    public boolean isOpen() {
        return this.lifetime.isOpen();
    }

    /**
     * Ends the call; its documents and services refuse to work from now on. Calling it again does nothing.
     */
    @Override
    public void close() {
        this.lifetime.end();
    }

    /**
     * Ends the call as soon as a condition holds, checked on every use of its documents, services and rights: code
     * that outlived its time is stopped at its next step without being interrupted, so a database or file read under
     * way finishes cleanly instead of breaking the channel it reads for everyone.
     *
     * @param stopped tells whether the call has to end; called on the call's own thread, so it must be cheap
     * @throws NullPointerException if {@code stopped} is {@code null}
     * @since 0.1.0
     */
    public void endWhen(@NotNull final BooleanSupplier stopped) {
        this.lifetime.endWhen(stopped);
    }

    /**
     * Describes the call.
     *
     * @return for example {@code ModuleCall[acme.glossary in p1 for Aiko through Claude]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ModuleCall[" + this.module + " in " + this.projectId + " for " + this.caller.person()
                + (this.caller.agent() == null ? "" : " through " + this.caller.agent()) + "]";
    }

    /**
     * Looks through the documents of the called module for an actor who may not read all of them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Lookup {

        /**
         * The lookup that finds nothing.
         */
        Lookup NOWHERE = new Nowhere();

        /**
         * Looks through every document of a type.
         *
         * @param <T>   the content type
         * @param type  a document type of the called module that is stored whole
         * @param holds tells whether a document's complete content holds what is asked for
         * @return where it is held
         * @throws IllegalArgumentException if the type belongs to another module or is stored in parts
         */
        @NotNull
        <T> HeldElsewhere find(@NotNull final DocumentType<T> type, @NotNull final Predicate<? super T> holds);
    }

    /**
     * The lookup that finds nothing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Nowhere implements Lookup {

        /**
         * Creates the lookup.
         */
        private Nowhere() {
            // Nothing to initialize.
        }

        /**
         * Finds nothing.
         *
         * @param <T>   the content type
         * @param type  the type
         * @param holds the question
         * @return always {@link HeldElsewhere#NOWHERE}
         */
        @NotNull
        @Override
        public <T> HeldElsewhere find(@NotNull final DocumentType<T> type,
                                      @NotNull final Predicate<? super T> holds) {
            return HeldElsewhere.NOWHERE;
        }
    }

    /**
     * How long a call lasts: until it is ended, and only on the thread that started it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Lifetime {

        /**
         * The thread the call runs on.
         */
        @NotNull
        private final Thread owner = Thread.currentThread();

        /**
         * Set when the call ends.
         */
        private volatile boolean ended;

        /**
         * Tells whether the call has to end although nobody ended it; never by default.
         */
        @NotNull
        private volatile BooleanSupplier stopped = () -> false;

        /**
         * Starts a lifetime on the calling thread.
         */
        public Lifetime() {
            // Starts now, on this thread.
        }

        /**
         * Tells whether the call is still going on and the calling thread is its own.
         *
         * @return {@code true} while the call may be used
         */
        public boolean isOpen() {
            return !this.ended && Thread.currentThread().equals(this.owner) && !this.stopped.getAsBoolean();
        }

        /**
         * Ends the call as soon as a condition holds; the condition is asked on every check of {@link #isOpen()}.
         *
         * @param stopped tells whether the call has to end
         * @throws NullPointerException if {@code stopped} is {@code null}
         */
        public void endWhen(@NotNull final BooleanSupplier stopped) {
            this.stopped = Objects.requireNonNull(stopped, "stopped");
        }

        /**
         * Ends the call.
         */
        public void end() {
            this.ended = true;
        }
    }
}
