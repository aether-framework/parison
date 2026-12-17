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

package de.splatgames.parison.module.api.extension;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.view.ContributedViewFormat;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import de.splatgames.parison.module.api.format.view.ViewFormat;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the contributions of a {@link ModuleIntegration} in its {@link ModuleIntegration#define(IntegrationSpec)
 * define}.
 *
 * <p>{@link #contribute(ExtensionPoint, Object)} records a contribution and never throws for one that does not fit:
 * a contribution to a point the target does not declare, to a major the target does not offer, or of the wrong type
 * is refused when {@code define} has returned, with a reason the module list shows, and the other contributions are
 * kept. Only {@code null} arguments are rejected right away.
 *
 * <p>{@link #target()} tells which version of the target loaded and which points it declares, so an integration can
 * contribute to the major the target offers:
 * {@snippet lang=java id=contributeByMajor :
 * if (spec.target().offers(MapsApi.SPAWN_KINDS)) {
 *     spec.contribute(MapsApi.SPAWN_KINDS, new NpcSpawnKind());
 * }
 * }
 *
 * <p>{@link #contributeFormat(DocumentType, DataVersion, DocumentFormat)} adds an export format to one of the target's
 * document types, checked and refused the same way; see that method.
 *
 * <p>Instances are confined to the thread that runs {@code define}; Parison implements the interface, modules do not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleIntegration
 */
@ApiStatus.NonExtendable
public interface IntegrationSpec {

    /**
     * Returns the target module as it loaded.
     *
     * @return the target's id, version, display name, extension points and document types
     */
    @NotNull
    ModulePresence target();

    /**
     * Contributes to an extension point of the target.
     *
     * @param <T>       the type of the point
     * @param point     the point, a constant of the target's API
     * @param extension the contribution; used from any thread for as long as the server runs
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if called after {@code define} has returned
     */
    @NotNull
    @Contract("_, _ -> this")
    <T> IntegrationSpec contribute(@NotNull final ExtensionPoint<T> point, @NotNull final T extension);

    /**
     * Contributes an export format to a document type of the target.
     *
     * <p>The format joins the target's own formats of the type: Parison offers it in the export settings of every
     * project that uses both modules, writes it into the project's archive when the settings name it, and asks it to
     * recognize files brought into a project. A module adds a second way out for another module's documents this way,
     * such as an engine's world files beside a map editor's own format:
     * {@snippet lang=java id=contributeFormat :
     * spec.contributeFormat(MapsModule.MAP, new DataVersion(1), new NpcRosterFormat());
     * }
     *
     * <p><b>Contract</b>
     * <ul>
     *   <li>The format works on the target's data: {@code T} is the target's content type, and {@code version} is the
     *       target's data version the format was written for. Write it as a literal, not as a constant of the target's
     *       API, which would always read the target's current version. When the target's documents are in another
     *       version, the format is refused with a reason that says to update the contributing module. The check
     *       trusts the version it is given: it catches a module built for an older version only when that version is
     *       written into the module, never one that copies the target's version from {@link #target()}.</li>
     *   <li>The format sees nothing but what it is given: the document it writes or reads, and a
     *       {@link FormatContext} whose documents are only those of the target's and the contributing module's own
     *       types.</li>
     *   <li>It is refused when {@code define} has returned, with a reason the module list shows, if the type is not
     *       one the target declares, if it names another content class than the target's, if its name is that of one
     *       of the target's own formats of the type or of a format contributed before, or if it fails the checks of
     *       {@link ModuleDefinition#formatProblems(DocumentFormat, DocumentType)}. Another module that contributes a
     *       format of the same name to the type later is refused too.</li>
     *   <li>When the contributing module is disabled in a project, uninstalled, or its integration does not run, the
     *       format is not offered and exports leave it out; documents and settings are not changed.</li>
     *   <li>When the format throws while it writes, or writes other files than its shape declares, the export leaves
     *       its files out, names the contribution as missing, and completes.</li>
     * </ul>
     *
     * @param <T>     the Java type of the documents' content, the target's
     * @param type    the target's document type, a constant of the target's API
     * @param version the data version of the target's documents the format was written for
     * @param format  the format; used from any thread for as long as the server runs
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if called after {@code define} has returned
     * @see ContributedFormat
     */
    @NotNull
    @Contract("_, _, _ -> this")
    <T> IntegrationSpec contributeFormat(@NotNull final DocumentType<T> type,
                                         @NotNull final DataVersion version,
                                         @NotNull final DocumentFormat<T> format);

    /**
     * Contributes a file format for an export view of the target's documents: the target maps each document to the
     * view, the format writes the views to files.
     *
     * <p>Writing for a view rather than for the stored documents keeps the format working when the target changes how
     * it stores its data, as long as the view stays. A format that the target cannot take is refused with a reason
     * like an extension, and the rest of the integration stays.
     *
     * <p>The range names the versions of the view the format was written for, as the caret range of the version it
     * was built against: {@code ^1} for 1.0 and every later 1.x, {@code ^1.2} for 1.2 and later. A view only grows
     * within a major, so a format written for 1.0 keeps running when the target offers 1.3; the target offering an
     * older minor than the range starts at, or another major, refuses the format with both versions named.
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The view belongs to a document type of the target, which declares it in the reference's major.</li>
     *   <li>The range is {@code ^MAJOR} or {@code ^MAJOR.MINOR}, and the version the target declares is in it.</li>
     *   <li>The format's name follows the rules of {@link DocumentFormat#name()} and is not the name of one of the
     *       target's own formats of the type.</li>
     * </ul>
     *
     * <pre>{@code
     * spec.contributeViewFormat(CardsApi.FACE, "^1", new FacePrint());
     * }</pre>
     *
     * @param <V>    the view record
     * @param view   the target's export view
     * @param range  the versions of the view the format was written for, for example {@code "^1"}
     * @param format the format; used from any thread for as long as the server runs
     * @return this specification
     * @throws NullPointerException  if an argument is {@code null}
     * @throws IllegalStateException if called after {@code define} has returned
     * @see ContributedViewFormat
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _, _ -> this")
    <V extends Record> IntegrationSpec contributeViewFormat(@NotNull final ExportViewRef<?, V> view,
                                                            @NotNull final String range,
                                                            @NotNull final ViewFormat<V> format);
}
