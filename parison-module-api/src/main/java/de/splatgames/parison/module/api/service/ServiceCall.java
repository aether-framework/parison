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

package de.splatgames.parison.module.api.service;

import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import java.util.Objects;
import java.util.function.Predicate;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * What a host's {@link ServiceProvider} receives when another module asks for its service: the project, the caller,
 * the host's own documents as the caller's person may see them, and the contributions to the host's extension points.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #documents()} lists only documents of the host's own types, and only those the person may see. A
 *       document in a folder hidden from the person is not there at all, so a service built on this view answers for
 *       a hidden document exactly as for one that does not exist: it never tells the two apart, not by a message, a
 *       count or an order.</li>
 *   <li>Documents of other modules give empty lists, as in
 *       {@link ProjectDocuments}.</li>
 *   <li>{@link #extensions()} lists the contributions of the modules enabled in the project, as an export's
 *       {@link FormatContext#extensions()} does, so a service answers with what other modules add to the host, such as
 *       kinds of objects or sources of rules. Calls through {@link Contributed#call(java.util.function.Function)}
 *       contain a contribution's failure and blame its contributor.</li>
 *   <li>{@link #services()} lists the services of the modules enabled in the project, so a host's service can build
 *       on the services of the modules it depends on, such as a schedule service on the maps and the world. They are
 *       called for the same person, who sees through them only what they may see, and as the host's module.</li>
 *   <li>The call is valid for as long as the service the provider returned is used: a host's service may keep it
 *       and read through it lazily, but must not keep it beyond that, since it is bound to the code that asked.</li>
 * </ul>
 *
 * <p>Implementations are confined to the code that asked for the service. Parison implements the interface; a host's
 * tests use {@link #of(String, ServiceCaller, ProjectDocuments)} or
 * {@link #of(String, ServiceCaller, ProjectDocuments, Extensions)}, with {@link #withServices(Services)} for the
 * services it needs and {@link #withElsewhere(HeldElsewhere)} for what {@link #elsewhere} answers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServiceProvider
 */
@ApiStatus.NonExtendable
public interface ServiceCall {

    /**
     * Returns the project the service is asked for in.
     *
     * @return the project's id
     */
    @NotNull
    String project();

    /**
     * Returns who calls.
     *
     * @return the person and the calling module
     */
    @NotNull
    ServiceCaller caller();

    /**
     * Returns the host's own documents in the project, as the caller's person may see them.
     *
     * @return the documents; see the class comment
     */
    @NotNull
    ProjectDocuments documents();

    /**
     * Returns the contributions to the host's extension points in the project.
     *
     * <p>The default answers none, for calls made before contributions reached services; Parison's calls answer the
     * contributions of the modules enabled in the project.
     *
     * @return the contributions; see the class comment
     */
    @NotNull
    default Extensions extensions() {
        return Extensions.none();
    }

    /**
     * Returns the services of the modules enabled in the project, for a service that builds on other modules'.
     *
     * <p>The default answers none, for calls made before services reached each other; Parison's calls answer the
     * services of the modules enabled in the project, called for the same person as the host's module.
     *
     * <pre>{@code
     * // A planner service of this module that walks the maps of the map module.
     * ServiceDefinition.of(PLANNER, "1.0", call -> new RoutePlanner(call.documents(),
     *         call.services().find(MapApi.MAPS).orElseThrow()));
     * }</pre>
     *
     * @return the services; see the class comment
     */
    @NotNull
    default Services services() {
        return Services.none();
    }

    /**
     * Returns this call with the given services, for a host's tests of a service that builds on other modules'.
     *
     * @param services the services the call answers with {@link #services()}
     * @return a call with this call's project, caller, documents and contributions, and the services
     * @throws NullPointerException if {@code services} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    default ServiceCall withServices(@NotNull final Services services) {
        return new HeldServiceCall(this.project(), this.caller(), this.documents(), this.extensions(),
                Objects.requireNonNull(services, "services"), this::elsewhere);
    }

    /**
     * Tells whether the project holds something in a document of the host's own module that is stored now, also if
     * the caller's person cannot read that document.
     *
     * <p>The question is put to every document of the type as it is stored now; the trash is no part of it, since
     * what lies there is part of nothing a service gives. If several match, {@link HeldElsewhere#HIDDEN} goes before
     * {@link HeldElsewhere#SEEN}; a document whose content cannot be read is passed over, so the answer is one of
     * {@code HIDDEN}, {@code SEEN} and {@link HeldElsewhere#NOWHERE}. A service uses it to refuse what would leave out
     * something the person cannot see, such as an export that would lack rows of a hidden table, without naming that
     * document or what it holds.
     *
     * <p>The default answers {@link HeldElsewhere#NOWHERE} and checks nothing about the type: it serves calls the host
     * cannot tell anything to. Parison's calls always answer, and so do those made with {@link #withElsewhere}; the
     * calls made with {@link #of} or {@link #withElsewhere} cannot tell which module a type belongs to, so only the
     * services Parison opens refuse a type of another module.
     *
     * <pre>{@code
     * // Refuses when a text of the document sits in a table the person cannot read.
     * if (call.elsewhere(TABLE, table -> table.owns(document)) == HeldElsewhere.HIDDEN) {
     *     return Optional.empty();
     * }
     * }</pre>
     *
     * @param <T>   the content type
     * @param type  a document type of the host's own module that is stored whole
     * @param holds tells whether a document's complete content holds it, also the rows the person may not see; what
     *              it learns must not reach the caller. It is called at most once for every document of the type
     *              that is stored, in an unspecified order
     * @return where it is held
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the type belongs to another module or is stored in parts
     */
    @NotNull
    default <T> HeldElsewhere elsewhere(@NotNull final DocumentType<T> type,
                                        @NotNull final Predicate<? super T> holds) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(holds, "holds");
        return HeldElsewhere.NOWHERE;
    }

    /**
     * Returns this call answering a given place to every {@link #elsewhere} question, for a host's tests of a service
     * that refuses on what the person cannot see.
     *
     * @param held what {@link #elsewhere} answers, whatever it is asked
     * @return a call with this call's project, caller, documents, contributions and services, and the answer
     * @throws NullPointerException if {@code held} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    default ServiceCall withElsewhere(@NotNull final HeldElsewhere held) {
        return new HeldServiceCall(this.project(), this.caller(), this.documents(), this.extensions(),
                this.services(), new HeldServiceCall.Answer(Objects.requireNonNull(held, "held")));
    }

    /**
     * Returns a call of the given parts, for a host's tests and for fake services in a dependent's tests.
     *
     * @param project   the project's id
     * @param caller    who calls
     * @param documents the host's documents the person may see
     * @return the call
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    static ServiceCall of(@NotNull final String project,
                          @NotNull final ServiceCaller caller,
                          @NotNull final ProjectDocuments documents) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(caller, "caller");
        Objects.requireNonNull(documents, "documents");
        return new HeldServiceCall(project, caller, documents, Extensions.none(), Services.none(),
                HeldServiceCall.Answer.NOWHERE);
    }

    /**
     * Returns a call of the given parts with contributions, for a host's tests of what its service makes of them.
     *
     * @param project    the project's id
     * @param caller     who calls
     * @param documents  the host's documents the person may see
     * @param extensions the contributions to the host's extension points
     * @return the call
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    static ServiceCall of(@NotNull final String project,
                          @NotNull final ServiceCaller caller,
                          @NotNull final ProjectDocuments documents,
                          @NotNull final Extensions extensions) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(caller, "caller");
        Objects.requireNonNull(documents, "documents");
        Objects.requireNonNull(extensions, "extensions");
        return new HeldServiceCall(project, caller, documents, extensions, Services.none(),
                HeldServiceCall.Answer.NOWHERE);
    }
}
