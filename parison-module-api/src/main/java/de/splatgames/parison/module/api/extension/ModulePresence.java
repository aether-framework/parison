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
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A module as another module sees it: present, in one version, with the extension points and the document types it
 * declares.
 *
 * <p>An integration receives the presence of its target through {@link IntegrationSpec#target()}. A module's tests
 * build one by hand to run an integration against a target they do not load, see
 * {@link ModuleTester#integrate(ModulePresence)}, or take it from the target's definition with
 * {@link #of(ModuleDefinition)} when the target is on the test class path.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id              the id of the module
 * @param version         the version of the module that loaded
 * @param displayName     the name users see for the module
 * @param extensionPoints the extension points the module declares, in declaration order, each owned by the module
 *                        and each id once
 * @param documents       the document types the module declares, in declaration order, each owned by the module and
 *                        each name once; what another module needs to contribute a format to one of them
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IntegrationSpec#target()
 */
public record ModulePresence(@NotNull ModuleId id,
                             @NotNull SemanticVersion version,
                             @NotNull String displayName,
                             @NotNull @Unmodifiable List<ExtensionPoint<?>> extensionPoints,
                             @NotNull @Unmodifiable List<Document> documents) {

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException if a component is {@code null} or a list contains {@code null}
     * @throws IllegalArgumentException if a point or a document type belongs to another module, two points share an
     *                                  id, or two document types share a name
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModulePresence {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(displayName, "displayName");
        extensionPoints = List.copyOf(Objects.requireNonNull(extensionPoints, "extensionPoints"));
        final Set<String> ids = new HashSet<>();
        for (final ExtensionPoint<?> point : extensionPoints) {
            if (!point.owner().equals(id)) {
                throw new IllegalArgumentException("The extension point " + point.id() + " belongs to "
                        + point.owner() + ", not to " + id);
            }
            if (!ids.add(point.id())) {
                throw new IllegalArgumentException("The extension point " + point.id() + " is listed twice");
            }
        }
        documents = List.copyOf(Objects.requireNonNull(documents, "documents"));
        final Set<String> names = new HashSet<>();
        for (final Document document : documents) {
            if (!document.type().module().equals(id)) {
                throw new IllegalArgumentException("The document type " + document.type().id() + " belongs to "
                        + document.type().module() + ", not to " + id);
            }
            if (!names.add(document.type().name())) {
                throw new IllegalArgumentException("The document type " + document.type().id()
                        + " is listed twice");
            }
        }
    }

    /**
     * Creates the presence of a module without document types, as the test of an integration that only contributes
     * to extension points builds it.
     *
     * @param id              the id of the module
     * @param version         the version of the module that loaded
     * @param displayName     the name users see for the module
     * @param extensionPoints the extension points the module declares
     * @throws NullPointerException if an argument is {@code null} or {@code extensionPoints} contains {@code null}
     * @throws IllegalArgumentException if a point belongs to another module or two points share an id
     */
    public ModulePresence(@NotNull final ModuleId id,
                          @NotNull final SemanticVersion version,
                          @NotNull final String displayName,
                          @NotNull final List<ExtensionPoint<?>> extensionPoints) {
        this(id, version, displayName, extensionPoints, List.of());
    }

    /**
     * Returns the presence of a checked module.
     *
     * @param definition the module's checked declaration
     * @return its id, version, display name, extension points, and document types with their current data versions
     *         and the names of their own formats
     * @throws NullPointerException if {@code definition} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static ModulePresence of(@NotNull final ModuleDefinition definition) {
        Objects.requireNonNull(definition, "definition");
        return new ModulePresence(definition.id(), definition.version(), definition.displayName(),
                definition.extensionPoints(), definition.documents().stream().map(Document::of).toList());
    }

    /**
     * Tells whether the module declares an extension point.
     *
     * @param point the point
     * @return {@code true} if the module declares a point equal to {@code point}: the same id and the same type
     * @throws NullPointerException if {@code point} is {@code null}
     */
    public boolean offers(@NotNull final ExtensionPoint<?> point) {
        Objects.requireNonNull(point, "point");
        return this.extensionPoints.contains(point);
    }

    /**
     * Returns the extension point of an id.
     *
     * @param pointId the id, for example {@code acme.maps/spawn-kinds@1}
     * @return the point, or empty if the module declares no point of that id
     * @throws NullPointerException if {@code pointId} is {@code null}
     */
    @NotNull
    public Optional<ExtensionPoint<?>> find(@NotNull final String pointId) {
        Objects.requireNonNull(pointId, "pointId");
        return this.extensionPoints.stream().filter(point -> point.id().equals(pointId)).findFirst();
    }

    /**
     * Returns the document type of a name.
     *
     * @param name the name within the module, for example {@code map}
     * @return the type as the module declares it, or empty if it declares no type of that name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public Optional<Document> document(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.documents.stream().filter(document -> document.type().name().equals(name)).findFirst();
    }

    /**
     * A document type as another module sees it: what it is, the data version its documents are in now, the names of
     * the formats its own module declares, and the export views it offers.
     *
     * <p>A format another module contributes to the type with
     * {@link IntegrationSpec#contributeFormat(DocumentType, DataVersion, DocumentFormat)} reads and writes documents
     * in {@link #version()}, and its name differs from every name in {@link #formats()}. One contributed with
     * {@link IntegrationSpec#contributeViewFormat(de.splatgames.parison.module.api.format.view.ExportViewRef, String,
     * de.splatgames.parison.module.api.format.view.ViewFormat)} names a view of {@link #views()}.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param type    the document type
     * @param version the current data version of its documents
     * @param formats the names of the formats the owning module declares for it, in declaration order
     * @param views   the export views the owning module declares for it, in declaration order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Document(@NotNull DocumentType<?> type,
                           @NotNull DataVersion version,
                           @NotNull @Unmodifiable List<String> formats,
                           @NotNull @Unmodifiable List<View> views) {

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if a component is {@code null} or a list contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Document {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(version, "version");
            formats = List.copyOf(Objects.requireNonNull(formats, "formats"));
            views = List.copyOf(Objects.requireNonNull(views, "views"));
        }

        /**
         * Creates the presence of a document type that offers no export view.
         *
         * @param type    the document type
         * @param version the current data version of its documents
         * @param formats the names of the formats the owning module declares for it, in declaration order
         * @throws NullPointerException if an argument is {@code null} or {@code formats} contains {@code null}
         */
        public Document(@NotNull final DocumentType<?> type,
                        @NotNull final DataVersion version,
                        @NotNull final List<String> formats) {
            this(type, version, formats, List.of());
        }

        /**
         * Returns the presence of a checked document type.
         *
         * @param definition the type's checked declaration
         * @return its type, current data version, format names and export views
         * @throws NullPointerException if {@code definition} is {@code null}
         */
        @NotNull
        @Contract("_ -> new")
        public static Document of(@NotNull final DocumentDefinition<?> definition) {
            Objects.requireNonNull(definition, "definition");
            return new Document(definition.type(), definition.currentVersion(),
                    definition.formats().stream().map(DocumentFormat::name).toList(),
                    definition.exportViews().stream().map(view -> new View(view.ref(), view.version())).toList());
        }
    }

    /**
     * An export view as another module sees it: which view, and the version the owning module offers it in.
     *
     * <p>A format contributed for the view runs if this version is in the range the format names.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param ref     the view, as the owning module publishes it
     * @param version the version the owning module offers the view in, in the reference's major
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record View(@NotNull ExportViewRef<?, ?> ref, @NotNull SemanticVersion version) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException     if a component is {@code null}
         * @throws IllegalArgumentException if the version is outside the reference's major
         */
        @SuppressWarnings("RequireJavadocComplete")
        public View {
            Objects.requireNonNull(ref, "ref");
            Objects.requireNonNull(version, "version");
            if (version.major() != ref.major()) {
                throw new IllegalArgumentException("The export view " + ref.id() + " is offered in version " + version
                        + "; its version starts with its major, " + ref.major());
            }
        }
    }
}
