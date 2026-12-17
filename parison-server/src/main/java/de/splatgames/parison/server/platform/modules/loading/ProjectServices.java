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

package de.splatgames.parison.server.platform.modules.loading;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.ServiceFailure;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.version.VersionRange;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The services of the installed modules as one caller in one project may use them.
 *
 * <p>{@link #find(ServiceRef, String)} looks the service up among the services the publishing module declared, and
 * finds nothing when the module is not enabled in the project or not active on the server, publishes no service of
 * that id, publishes it with another interface class, or in a version outside the range. Otherwise it opens the
 * service for a {@link ServiceCall} of the project and the caller, whose documents are those {@code documents} gives
 * for the publishing module: the server passes the documents the caller's person may see, restricted to the
 * publisher's own types, so permissions and folder access hold inside the service. The call carries the contributions
 * of the modules enabled in the project, so a service sees what other modules add to its publisher, and the services
 * of the project for the same person, called as the publishing module, so a service can build on other modules'
 * services and sees through them no more than the person does. The call answers {@link ServiceCall#elsewhere} for the
 * publisher's own types through the {@link Elsewhere} it is given, for the same person.
 *
 * <p>Instances belong to one use, such as one export, and are confined to its thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProjectServices implements Services {

    /**
     * Logs services that are found under their id but cannot be handed out.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ProjectServices.class);

    /**
     * The modules of the server.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * The modules enabled in the project.
     */
    @NotNull
    private final Set<ModuleId> enabled;

    /**
     * The project's id.
     */
    @NotNull
    private final String project;

    /**
     * Who calls.
     */
    @NotNull
    private final ServiceCaller caller;

    /**
     * Gives the documents a publishing module's service may read.
     */
    @NotNull
    private final Function<ModuleId, ProjectDocuments> documents;

    /**
     * The contributions of the modules enabled in the project.
     */
    @NotNull
    private final Extensions extensions;

    /**
     * Receives the failures of the services, each blamed on its publisher.
     */
    @NotNull
    private final Consumer<? super ServiceFailure> failures;

    /**
     * Tells whether the use the services belong to is still going on.
     */
    @NotNull
    private final BooleanSupplier active;

    /**
     * Tells where the project holds something in a publisher's own documents, for the person.
     */
    @NotNull
    private final Elsewhere elsewhere;

    /**
     * Creates the services of one caller in one project.
     *
     * @param registry  the modules of the server
     * @param enabled   the modules enabled in the project
     * @param project   the project's id
     * @param caller    the person and the module that call
     * @param documents gives, for a publishing module, its own documents the caller's person may see
     * @param extensions the contributions of the modules enabled in the project, reporting their failures to the use
     * @param failures  receives the failures of the services, on the calling thread; it must not throw
     * @param active    tells whether the use the services belong to, such as an export, is still going on and the
     *                  calling thread is its own; a service found here stops working when it answers {@code false}
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectServices(@NotNull final ModuleRegistry registry,
                           @NotNull final Set<ModuleId> enabled,
                           @NotNull final String project,
                           @NotNull final ServiceCaller caller,
                           @NotNull final Function<ModuleId, ProjectDocuments> documents,
                           @NotNull final Extensions extensions,
                           @NotNull final Consumer<? super ServiceFailure> failures,
                           @NotNull final BooleanSupplier active) {
        this(registry, enabled, project, caller, documents, extensions, failures, active, Elsewhere.NOWHERE);
    }

    /**
     * Creates the services of one caller in one project, whose calls answer where something is held.
     *
     * @param registry   the modules of the server
     * @param enabled    the modules enabled in the project
     * @param project    the project's id
     * @param caller     the person and the module that call
     * @param documents  gives, for a publishing module, its own documents the caller's person may see
     * @param extensions the contributions of the modules enabled in the project, reporting their failures to the use
     * @param failures   receives the failures of the services, on the calling thread; it must not throw
     * @param active     tells whether the use the services belong to, such as an export, is still going on and the
     *                   calling thread is its own; a service found here stops working when it answers {@code false}
     * @param elsewhere  answers {@link ServiceCall#elsewhere} for a publishing module, for the caller's person
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectServices(@NotNull final ModuleRegistry registry,
                           @NotNull final Set<ModuleId> enabled,
                           @NotNull final String project,
                           @NotNull final ServiceCaller caller,
                           @NotNull final Function<ModuleId, ProjectDocuments> documents,
                           @NotNull final Extensions extensions,
                           @NotNull final Consumer<? super ServiceFailure> failures,
                           @NotNull final BooleanSupplier active,
                           @NotNull final Elsewhere elsewhere) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.enabled = Set.copyOf(Objects.requireNonNull(enabled, "enabled"));
        this.project = Objects.requireNonNull(project, "project");
        this.caller = Objects.requireNonNull(caller, "caller");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.extensions = Objects.requireNonNull(extensions, "extensions");
        this.failures = Objects.requireNonNull(failures, "failures");
        this.active = Objects.requireNonNull(active, "active");
        this.elsewhere = Objects.requireNonNull(elsewhere, "elsewhere");
    }

    /**
     * Finds and opens a service of an enabled module.
     *
     * @param <S>   the interface
     * @param ref   the service
     * @param range the accepted versions
     * @return the guarded service, or empty as the class comment describes
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code range} is not a version range
     */
    @NotNull
    @Override
    @SuppressWarnings("unchecked")
    public <S> Optional<S> find(@NotNull final ServiceRef<S> ref, @NotNull final String range) {
        Objects.requireNonNull(ref, "ref");
        final VersionRange accepted = VersionRange.parse(Objects.requireNonNull(range, "range"));
        if (!this.enabled.contains(ref.owner())) {
            return Optional.empty();
        }
        final Optional<ServiceDefinition<?>> published = this.registry.find(ref.owner()).flatMap(module ->
                Objects.requireNonNull(module.definition()).services().stream()
                        .filter(service -> service.ref().id().equals(ref.id())).findFirst());
        if (published.isEmpty()) {
            return Optional.empty();
        }
        final ServiceDefinition<?> definition = published.get();
        if (!definition.ref().equals(ref)) {
            LOG.warn("The module {} asked for the service {} with the interface {} from another class loader than {} "
                    + "publishes it with; it depends on the API with provided scope instead of bundling it",
                    this.caller.module(), ref.id(), ref.type().getName(), ref.owner());
            return Optional.empty();
        }
        if (!accepted.matches(definition.version())) {
            LOG.debug("The module {} needs the service {} in {}, but {} publishes {}", this.caller.module(),
                    ref.id(), range, ref.owner(), definition.version());
            return Optional.empty();
        }
        final ServiceCall call = new OwnCall(this.project, this.caller, this.documents.apply(ref.owner()),
                this.extensions, new ProjectServices(this.registry, this.enabled, this.project,
                new ServiceCaller(this.caller.person(), ref.owner()), this.documents, this.extensions, this.failures,
                this.active, this.elsewhere), ref.owner(), this.elsewhere);
        return ((ServiceDefinition<S>) definition).open(call, this.failures, this.active);
    }

    /**
     * Describes the services by their project and caller.
     *
     * @return for example {@code ProjectServices[p1 for acme.npc]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ProjectServices[" + this.project + " for " + this.caller.module() + "]";
    }

    /**
     * Tells where the project holds something in the documents of a module, for one person.
     *
     * <p>Implementations answer as {@link ServiceCall#elsewhere} describes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Elsewhere {

        /**
         * The answer of services that cannot tell: always {@link HeldElsewhere#NOWHERE}.
         */
        @NotNull
        Elsewhere NOWHERE = new Nowhere();

        /**
         * Tells where the project holds something in a document of a module.
         *
         * @param <T>   the content type
         * @param owner the module whose service asks
         * @param type  a document type of that module that is stored whole
         * @param holds the question, put to the complete content of every document of the type that is stored now;
         *              the trash is no part of it
         * @return where it is held
         * @throws IllegalArgumentException if the type is none of the module's or is stored in parts
         */
        @NotNull
        <T> HeldElsewhere find(@NotNull final ModuleId owner, @NotNull final DocumentType<T> type,
                               @NotNull final Predicate<? super T> holds);
    }

    /**
     * The call a service of one publisher is opened with.
     *
     * @param project    the project's id
     * @param caller     who calls
     * @param documents  the publisher's documents the person may see
     * @param extensions the contributions of the modules enabled in the project
     * @param services   the services of the project, called as the publisher
     * @param owner      the publisher
     * @param lookup     tells where something is held, for the person
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record OwnCall(@NotNull String project,
                           @NotNull ServiceCaller caller,
                           @NotNull ProjectDocuments documents,
                           @NotNull Extensions extensions,
                           @NotNull Services services,
                           @NotNull ModuleId owner,
                           @NotNull Elsewhere lookup) implements ServiceCall {

        /**
         * Tells where the project holds something in a document of the publisher.
         *
         * @param <T>   the content type
         * @param type  a type of the publisher that is stored whole
         * @param holds the question
         * @return where it is held
         * @throws NullPointerException     if an argument is {@code null}
         * @throws IllegalArgumentException if the type is none of the publisher's or is stored in parts
         */
        @NotNull
        @Override
        public <T> HeldElsewhere elsewhere(@NotNull final DocumentType<T> type,
                                           @NotNull final Predicate<? super T> holds) {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(holds, "holds");
            if (!type.module().equals(this.owner)) {
                throw new IllegalArgumentException(type + " is no document type of " + this.owner);
            }
            return this.lookup.find(this.owner, type, holds);
        }
    }

    /**
     * The answer of services that cannot tell.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Nowhere implements Elsewhere {

        /**
         * Creates the answer.
         */
        Nowhere() {
            // Nothing to initialize.
        }

        /**
         * Answers nowhere.
         *
         * @param <T>   the content type
         * @param owner the module, unused
         * @param type  the type, unused
         * @param holds the question, never asked
         * @return {@link HeldElsewhere#NOWHERE}
         */
        @NotNull
        @Override
        public <T> HeldElsewhere find(@NotNull final ModuleId owner,
                                      @NotNull final DocumentType<T> type,
                                      @NotNull final Predicate<? super T> holds) {
            return HeldElsewhere.NOWHERE;
        }
    }
}
