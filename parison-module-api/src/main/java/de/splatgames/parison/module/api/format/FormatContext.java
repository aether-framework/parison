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

package de.splatgames.parison.module.api.format;

import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.service.Services;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * What a format can see beyond the document it writes or reads: the contributions of other modules, the documents of
 * the project the document belongs to, the services other modules publish, the project's files, and the paths between
 * documents.
 *
 * <p>Parison passes a context to {@link DocumentFormat#write(Object, FormatContext)} when it exports a project, and to
 * {@link DocumentFormat#readNew(FileSet, Object, FormatContext)} and {@link DocumentFormat#link(Object, FormatContext)}
 * when it brings files into one. Every view belongs to that project: {@link #extensions()} lists only contributions
 * of modules enabled in it, {@link #project()} reads only its documents, {@link #services()} finds only services of
 * modules enabled in it, answering for the exporting person and for the module whose format writes, and
 * {@link #assets()} and {@link #documents()} answer for the person, from the place of the document's file.
 *
 * <p>Implementations are confined to the call they belong to and must not be kept. Parison implements the
 * interface; a format's tests use {@link #of(Extensions, ProjectDocuments)},
 * {@link #of(Extensions, ProjectDocuments, Services)}, a {@link FormatFixture} or {@link #empty()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentFormat#write(Object, FormatContext)
 */
@ApiStatus.NonExtendable
public interface FormatContext {

    /**
     * Returns the contributions of the modules enabled in the project.
     *
     * @return the extensions
     */
    @NotNull
    Extensions extensions();

    /**
     * Returns a read-only view of the documents of the project.
     *
     * @return the documents
     */
    @NotNull
    ProjectDocuments project();

    /**
     * Returns the services of other modules, as the module whose format writes may use them.
     *
     * <p>A service answers for the exporting person: documents the person may not see are missing for it. The caller
     * the host sees is the module of the format that writes; a contribution the format calls with this context, such
     * as an export column, calls as that module too.
     *
     * @return the services; by default none
     */
    @NotNull
    default Services services() {
        return Services.none();
    }

    /**
     * Returns the project's files as the person sees them, with paths from the place of the document's file.
     *
     * @return the files; by default none
     */
    @NotNull
    default FormatAssets assets() {
        return FormatAssets.none();
    }

    /**
     * Returns the paths between the document's file and the project's other documents, as the person sees them.
     *
     * @return the links; by default none
     */
    @NotNull
    default DocumentLinks documents() {
        return DocumentLinks.none();
    }

    /**
     * Returns the memory the formats of this import or export may still fill with what they decode, shared by every
     * document of it; see {@link DecodeBudget}.
     *
     * <p>Parison's contexts of one import or export all return the same budget. This default, for implementations
     * that do not hold one, returns a new budget of {@value DecodeBudget#MAX_BYTES} bytes on every call, so a format
     * asks once per call and keeps the answer for that call.
     *
     * @return the budget
     */
    @NotNull
    default DecodeBudget decoding() {
        return DecodeBudget.of(DecodeBudget.MAX_BYTES);
    }

    /**
     * Returns a context without contributions and without documents.
     *
     * @return the empty context
     */
    @NotNull
    @Contract(pure = true)
    static FormatContext empty() {
        return of(Extensions.none(), ProjectDocuments.none());
    }

    /**
     * Returns a context of the given parts, for a format's tests.
     *
     * @param extensions the contributions
     * @param project    the documents
     * @return the context
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    static FormatContext of(@NotNull final Extensions extensions, @NotNull final ProjectDocuments project) {
        Objects.requireNonNull(extensions, "extensions");
        Objects.requireNonNull(project, "project");
        return new FixedFormatContext(extensions, project, Services.none(), FormatAssets.none(),
                DocumentLinks.none(), DecodeBudget.of(DecodeBudget.MAX_BYTES));
    }

    /**
     * Returns a context of the given parts with services, for the tests of a format that uses another module's
     * service.
     *
     * @param extensions the contributions
     * @param project    the documents
     * @param services   the services, for example a fake service of the host the format asks, made with
     *                   {@code Services.of}
     * @return the context
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    static FormatContext of(@NotNull final Extensions extensions,
                            @NotNull final ProjectDocuments project,
                            @NotNull final Services services) {
        Objects.requireNonNull(extensions, "extensions");
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(services, "services");
        return new FixedFormatContext(extensions, project, services, FormatAssets.none(), DocumentLinks.none(),
                DecodeBudget.of(DecodeBudget.MAX_BYTES));
    }

    /**
     * Returns a context of the given parts with files and links, for the tests of a format that writes or reads paths
     * between files; {@link FormatFixture} builds the files and links.
     *
     * @param extensions the contributions
     * @param project    the documents
     * @param services   the services
     * @param assets     the files
     * @param documents  the links between documents
     * @return the context
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _, _, _ -> new")
    static FormatContext of(@NotNull final Extensions extensions,
                            @NotNull final ProjectDocuments project,
                            @NotNull final Services services,
                            @NotNull final FormatAssets assets,
                            @NotNull final DocumentLinks documents) {
        Objects.requireNonNull(extensions, "extensions");
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(services, "services");
        Objects.requireNonNull(assets, "assets");
        Objects.requireNonNull(documents, "documents");
        return new FixedFormatContext(extensions, project, services, assets, documents,
                DecodeBudget.of(DecodeBudget.MAX_BYTES));
    }

    /**
     * Returns a context of the given parts with a decode budget of its own choosing, so the contexts of several
     * documents can share one budget, as Parison's contexts of one import do.
     *
     * @param extensions the contributions
     * @param project    the documents
     * @param services   the services
     * @param assets     the files
     * @param documents  the links between documents
     * @param decoding   the budget of decoded memory, shared by whoever holds it
     * @return the context
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _, _, _, _ -> new")
    static FormatContext of(@NotNull final Extensions extensions,
                            @NotNull final ProjectDocuments project,
                            @NotNull final Services services,
                            @NotNull final FormatAssets assets,
                            @NotNull final DocumentLinks documents,
                            @NotNull final DecodeBudget decoding) {
        Objects.requireNonNull(extensions, "extensions");
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(services, "services");
        Objects.requireNonNull(assets, "assets");
        Objects.requireNonNull(documents, "documents");
        Objects.requireNonNull(decoding, "decoding");
        return new FixedFormatContext(extensions, project, services, assets, documents, decoding);
    }
}
