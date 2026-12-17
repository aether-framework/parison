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

package de.splatgames.parison.server.content.archive.service;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.fix.DataFix;
import de.splatgames.aether.datafixers.api.fix.DataFixerContext;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.server.common.names.ExportPaths;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The versions of the archive manifest, {@code project.json}, and the fixes between them, for Aether Datafixers.
 *
 * <ul>
 *   <li><b>Version 1</b> had no folders: documents were grouped by module and type, and their files lay below
 *       {@code <module>/<type>/<slug>/}.</li>
 *   <li><b>Version 2</b> mirrors the project's folder tree: {@code folders} with id, parent, name and path, a
 *       {@code folder} per document, and {@code pathLimitsLifted}.</li>
 *   <li><b>Version 3</b> lists the project's files as {@code files}, each with the hash, media type and number of
 *       its current revision and the earlier revisions documents pin, and the places where documents expect a file
 *       that did not exist yet as {@code pending}.</li>
 * </ul>
 *
 * <p>The fix from 2 to 3 renames {@code keptFiles} to {@code files}; their entries keep id, name, folder and path, and
 * have no hash, so an import takes their bytes as they are and keeps no pin on them.
 *
 * <p>The fix from 1 to 2 keeps the shape a version 1 project had: it puts each document into a folder named after its
 * module and, for a module with several document types, into a subfolder named after its type, which is how the
 * project tree showed them. The names come from an {@link Arrangement}, since they belong to the installed modules,
 * not to the archive. The folders it invents have name-based ids (version 3 UUIDs), so an import never keeps them
 * and gives them new ones. The fix leaves the documents' ids, names and file paths as they were.
 *
 * <p>Instances are immutable and thread-safe if their arrangement is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ArchiveManifest
 */
final class ArchiveManifestData implements DataFixerBootstrap {

    /**
     * The format version without folders.
     */
    static final DataVersion BY_TYPE = new DataVersion(1);

    /**
     * The format version with the folder tree and kept files.
     */
    static final DataVersion TREE = new DataVersion(2);

    /**
     * The format version with files, their hashes and pinned revisions, the current one.
     */
    static final DataVersion FILES = new DataVersion(ArchiveManifest.FORMAT_VERSION);

    /**
     * Names the folders the fix to version 2 creates.
     */
    @NotNull
    private final Arrangement arrangement;

    /**
     * Creates the bootstrap.
     *
     * @param arrangement names the folders the fix to version 2 creates
     * @throws NullPointerException if {@code arrangement} is {@code null}
     */
    ArchiveManifestData(@NotNull final Arrangement arrangement) {
        this.arrangement = Objects.requireNonNull(arrangement, "arrangement");
    }

    /**
     * Registers the schemas of versions 1, 2 and 3.
     *
     * @param schemas the registry
     */
    @Override
    public void registerSchemas(@NotNull final SchemaRegistry schemas) {
        schemas.register(new Schema(BY_TYPE, new SimpleTypeRegistry()));
        schemas.register(new Schema(TREE, new SimpleTypeRegistry()));
        schemas.register(new Schema(FILES, new SimpleTypeRegistry()));
    }

    /**
     * Registers the fixes from version 1 to version 2 and from version 2 to version 3.
     *
     * @param fixes the registrar
     */
    @Override
    public void registerFixes(@NotNull final FixRegistrar fixes) {
        fixes.register(ArchiveManifest.TYPE, new IntoFolders(this.arrangement));
        fixes.register(ArchiveManifest.TYPE, new IntoFiles());
    }

    /**
     * Brings a version 2 manifest to version 3: its kept files become its files.
     *
     * @param <T>      the representation
     * @param manifest the manifest in version 2
     * @return the manifest in version 3; a value that is not a map is returned unchanged
     */
    @NotNull
    static <T> Dynamic<T> intoFiles(@NotNull final Dynamic<T> manifest) {
        if (!manifest.isMap()) {
            return manifest;
        }
        Dynamic<T> result = manifest.set("formatVersion", manifest.createInt(FILES.getVersion()));
        final Optional<Dynamic<T>> kept = manifest.getOptional("keptFiles");
        if (kept.isPresent()) {
            result = result.remove("keptFiles").set("files", kept.get());
        }
        return result;
    }

    /**
     * Brings a version 1 manifest to version 2.
     *
     * @param <T>         the data representation
     * @param manifest    the manifest in version 1
     * @param arrangement names the folders
     * @return the manifest in version 2; a manifest that is not a map is returned as it is, for the codec to refuse
     */
    @NotNull
    static <T> Dynamic<T> intoFolders(@NotNull final Dynamic<T> manifest, @NotNull final Arrangement arrangement) {
        if (!manifest.isMap()) {
            return manifest;
        }
        final Map<String, Dynamic<T>> folders = new LinkedHashMap<>();
        final List<Dynamic<T>> documents = new ArrayList<>();
        for (final Dynamic<T> document : manifest.getOptional("documents").filter(Dynamic::isList)
                .flatMap(list -> list.asListStream().result()).map(stream -> stream.toList()).orElse(List.of())) {
            final String module = text(document, "module");
            final String type = text(document, "type");
            if (module == null || type == null) {
                documents.add(document);
                continue;
            }
            final String moduleName = arrangement.moduleFolder(module);
            final String moduleId = inventedId("module\n" + module);
            folders.computeIfAbsent(moduleId, id -> folder(manifest, id, null, moduleName,
                    ExportPaths.segment(moduleName)));
            String place = moduleId;
            final Optional<String> typeName = arrangement.typeFolder(module, type);
            if (typeName.isPresent()) {
                final String typeId = inventedId("type\n" + module + "\n" + type);
                folders.computeIfAbsent(typeId, id -> folder(manifest, id, moduleId, typeName.get(),
                        ExportPaths.segment(moduleName) + "/" + ExportPaths.segment(typeName.get())));
                place = typeId;
            }
            documents.add(document.isMap() ? document.set("folder", document.createString(place)) : document);
        }
        Dynamic<T> result = manifest.set("formatVersion", manifest.createInt(TREE.getVersion()))
                .set("pathLimitsLifted", manifest.createBoolean(false))
                .set("folders", manifest.createList(folders.values().stream()));
        if (manifest.has("documents")) {
            result = result.set("documents", manifest.createList(documents.stream()));
        }
        return result;
    }

    /**
     * Builds one folder entry.
     *
     * @param <T>      the data representation
     * @param factory  any value of the representation, to create others with
     * @param id       the folder id
     * @param parent   the parent's id, or {@code null} at the top
     * @param name     the folder name
     * @param path     the folder's archive path
     * @return the entry
     */
    @NotNull
    private static <T> Dynamic<T> folder(@NotNull final Dynamic<T> factory,
                                         @NotNull final String id,
                                         @Nullable final String parent,
                                         @NotNull final String name,
                                         @NotNull final String path) {
        Dynamic<T> folder = factory.emptyMap().set("id", factory.createString(id));
        if (parent != null) {
            folder = folder.set("parent", factory.createString(parent));
        }
        return folder.set("name", factory.createString(name)).set("path", factory.createString(path));
    }

    /**
     * Returns a text field of a map.
     *
     * @param <T>   the data representation
     * @param map   the map
     * @param field the field name
     * @return the text, or {@code null} if the field is missing or not text
     */
    @Nullable
    private static <T> String text(@NotNull final Dynamic<T> map, @NotNull final String field) {
        if (!map.isMap()) {
            return null;
        }
        return map.getOptional(field).filter(Dynamic::isString).flatMap(value -> value.asString().result())
                .orElse(null);
    }

    /**
     * Returns the id of a folder the fix invents, the same for the same key.
     *
     * @param key what the folder stands for
     * @return a version 3 UUID, which an import never keeps
     */
    @NotNull
    private static String inventedId(@NotNull final String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
    }

    /**
     * Names the folders a version 1 archive's documents are put into.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    interface Arrangement {

        /**
         * Returns the name of the folder for a module's documents.
         *
         * @param module the module id
         * @return a valid folder name, such as the module's display name
         */
        @NotNull
        String moduleFolder(@NotNull final String module);

        /**
         * Returns the name of the subfolder for a document type, if the module has several types.
         *
         * @param module the module id
         * @param type   the document type name
         * @return a valid folder name, or empty to put the documents right into the module's folder
         */
        @NotNull
        Optional<String> typeFolder(@NotNull final String module, @NotNull final String type);
    }

    /**
     * The fix from version 1 to version 2; see {@link ArchiveManifestData}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class IntoFolders implements DataFix<Object> {

        /**
         * Names the folders.
         */
        @NotNull
        private final Arrangement arrangement;

        /**
         * Creates the fix.
         *
         * @param arrangement names the folders
         */
        IntoFolders(@NotNull final Arrangement arrangement) {
            this.arrangement = arrangement;
        }

        /**
         * Returns the name of the fix.
         *
         * @return {@code into-folders}
         */
        @NotNull
        @Override
        public String name() {
            return "into-folders";
        }

        /**
         * Returns the version the fix starts from.
         *
         * @return version 1
         */
        @NotNull
        @Override
        public DataVersion fromVersion() {
            return BY_TYPE;
        }

        /**
         * Returns the version the fix leads to.
         *
         * @return version 2
         */
        @NotNull
        @Override
        public DataVersion toVersion() {
            return TREE;
        }

        /**
         * Applies the fix.
         *
         * @param type    the type reference, {@link ArchiveManifest#TYPE}
         * @param input   the manifest in version 1
         * @param context the fixer's context
         * @return the manifest in version 2
         */
        @NotNull
        @Override
        public Dynamic<Object> apply(@NotNull final TypeReference type,
                                     @NotNull final Dynamic<Object> input,
                                     @NotNull final DataFixerContext context) {
            return intoFolders(input, this.arrangement);
        }
    }

    /**
     * The fix from version 2 to version 3, which turns kept files into files.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class IntoFiles implements DataFix<Object> {

        /**
         * Creates the fix.
         */
        IntoFiles() {
        }

        /**
         * Returns the name of the fix.
         *
         * @return {@code into-files}
         */
        @NotNull
        @Override
        public String name() {
            return "into-files";
        }

        /**
         * Returns the version the fix starts from.
         *
         * @return version 2
         */
        @NotNull
        @Override
        public DataVersion fromVersion() {
            return TREE;
        }

        /**
         * Returns the version the fix leads to.
         *
         * @return version 3
         */
        @NotNull
        @Override
        public DataVersion toVersion() {
            return FILES;
        }

        /**
         * Applies the fix.
         *
         * @param type    the type reference, {@link ArchiveManifest#TYPE}
         * @param input   the manifest in version 2
         * @param context the fixer's context
         * @return the manifest in version 3
         */
        @NotNull
        @Override
        public Dynamic<Object> apply(@NotNull final TypeReference type,
                                     @NotNull final Dynamic<Object> input,
                                     @NotNull final DataFixerContext context) {
            return intoFiles(input);
        }
    }
}
