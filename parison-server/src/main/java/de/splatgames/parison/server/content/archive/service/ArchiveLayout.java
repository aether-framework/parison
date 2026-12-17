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

import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.common.names.ExportPaths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Decides where folders, format files and kept files go in an archive, so the archive mirrors the project's tree.
 *
 * <h2>The rule</h2>
 * <ul>
 *   <li>A folder becomes a directory named by its {@linkplain ExportPaths#segment(String) escaped} name, below its
 *       parent's directory; a folder at the top of the project lies at the top of the archive.</li>
 *   <li>A document is placed by the {@linkplain ExportShape shape} its format declares, never by how many files it
 *       wrote this time, so its path stays the same whatever its content becomes. A <b>one-file</b> format makes it
 *       {@code <escaped name>.<extension of the declared file>} in its folder's directory (no extension if the
 *       declared file has none); a <b>directory</b> format makes a directory {@code <escaped name>/} with the
 *       format's own paths below it, written as an empty directory entry when the format wrote nothing. A document
 *       exported without a format takes no place.</li>
 *   <li>A document exported in several formats claims one path per format, in the order the formats are named,
 *       each by its own shape: {@code Map.tmx} beside a directory {@code Map/}. Formats of one document whose paths
 *       would be the same are refused before the layout is made, so each keeps its plain path unless another entry
 *       of the folder holds it.</li>
 *   <li>A kept file, stored as it was brought in, becomes its own name in its folder's directory: the escaped part
 *       before its extension, then the extension as it was, so a number for a clash goes before the extension.</li>
 *   <li>Two entries of one folder that would get the same path, compared as {@link EntryNames#key(String)} compares
 *       names so that case-insensitive file systems cannot merge them, are kept apart: the one with the lowest id
 *       keeps the plain path, each further one gets {@code " (2)"}, {@code " (3)"} and so on before its extension.
 *       This happens when escaping makes two names equal ({@code A?} and {@code A_}), when a kept file and a document
 *       end up with the same file name, and when an owner exports two entries of the same name of which only one was
 *       visible to whoever named the other. The server creates ids in creation order, to the microsecond
 *       ({@link OrderedIds}), so an entry created later never takes the plain
 *       path from an older one, also when both were created within one millisecond.</li>
 *   <li>At the top, {@code project.json} and {@code .parison} are Parison's own; an entry that would get one of these
 *       paths is numbered the same way.</li>
 *   <li>A folder with nothing below it in the archive is written as an empty directory entry, so it survives
 *       unpacking; {@code project.json} lists it as well.</li>
 * </ul>
 * The layout is computed only from what it is given, which is only what the exporting person sees, so a number added
 * to a path never tells of an entry hidden from them.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ArchiveLayout {

    /**
     * Orders ids as text, which is the order a database sorts them in.
     */
    @NotNull
    static final Comparator<UUID> BY_ID = Comparator.comparing(UUID::toString);

    /**
     * The keys of the paths Parison keeps for itself at the top of an archive.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> RESERVED = Set.of(EntryNames.key(ArchiveManifest.PATH),
            EntryNames.key(ArchiveManifest.DATA));

    /**
     * The most characters of a kept file's extension that is kept as it is.
     */
    private static final int MAX_KEPT_EXTENSION = 16;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ArchiveLayout() {
    }

    /**
     * Lays out folders and documents.
     *
     * @param folders   the folders to export; the parent of each is among them or {@code null}
     * @param documents the documents to export, with the paths their format wrote; the folder of each is among the
     *                  folders or {@code null}
     * @return where everything goes
     * @throws IllegalArgumentException if a folder's parent or a document's folder is not among the folders, or the
     *                                  folders form a cycle
     */
    @NotNull
    static Layout of(@NotNull final List<Folder> folders, @NotNull final List<Document> documents) {
        return of(folders, documents, List.of());
    }

    /**
     * Lays out folders, documents and kept files.
     *
     * @param folders   the folders to export; the parent of each is among them or {@code null}
     * @param documents the documents to export, with the paths their format wrote; the folder of each is among the
     *                  folders or {@code null}
     * @param kept      the kept files to export; the folder of each is among the folders or {@code null}
     * @return where everything goes
     * @throws IllegalArgumentException if a parent or folder is not among the folders, or the folders form a cycle
     */
    @NotNull
    static Layout of(@NotNull final List<Folder> folders,
                     @NotNull final List<Document> documents,
                     @NotNull final List<Kept> kept) {
        final Map<UUID, Folder> byId = new HashMap<>();
        for (final Folder folder : folders) {
            byId.put(folder.id(), folder);
        }
        final Map<UUID, List<Folder>> childFolders = new HashMap<>();
        final Map<UUID, List<Document>> childDocuments = new HashMap<>();
        final Map<UUID, List<Kept>> childKept = new HashMap<>();
        for (final Folder folder : folders) {
            requireKnown(byId, folder.parent(), "folder " + folder.id());
            childFolders.computeIfAbsent(folder.parent(), key -> new ArrayList<>()).add(folder);
        }
        for (final Document document : documents) {
            requireKnown(byId, document.folder(), "document " + document.id());
            if (!document.outputs().isEmpty()) {
                childDocuments.computeIfAbsent(document.folder(), key -> new ArrayList<>()).add(document);
            }
        }
        for (final Kept file : kept) {
            requireKnown(byId, file.folder(), "kept file " + file.id());
            childKept.computeIfAbsent(file.folder(), key -> new ArrayList<>()).add(file);
        }
        final Map<UUID, String> folderPaths = new LinkedHashMap<>();
        final Map<UUID, List<List<String>>> files = new HashMap<>();
        final Map<UUID, String> keptPaths = new HashMap<>();
        final Map<UUID, List<String>> claimed = new HashMap<>();
        final List<String> empty = new ArrayList<>();
        final Deque<UUID> parents = new ArrayDeque<>();
        final Map<UUID, String> parentPaths = new HashMap<>();
        parents.add(Top.KEY);
        parentPaths.put(Top.KEY, "");
        while (!parents.isEmpty()) {
            final UUID key = parents.removeFirst();
            final UUID parent = key.equals(Top.KEY) ? null : key;
            final String base = parentPaths.get(key);
            final List<Claim> claims = new ArrayList<>();
            for (final Folder folder : childFolders.getOrDefault(parent, List.of())) {
                claims.add(new Claim(folder.id(), ExportPaths.segment(folder.name()), "", folder, null, null, 0));
            }
            for (final Document document : childDocuments.getOrDefault(parent, List.of())) {
                for (int output = 0; output < document.outputs().size(); output++) {
                    claims.add(new Claim(document.id(), ExportPaths.segment(document.name()),
                            document.outputs().get(output).shape().extension(), null, document, null, output));
                }
            }
            for (final Kept file : childKept.getOrDefault(parent, List.of())) {
                final String extension = keptExtension(file.name());
                final String stem = file.name().substring(0, file.name().length() - extension.length());
                claims.add(new Claim(file.id(), ExportPaths.segment(stem), extension, null, null, file, 0));
            }
            claims.sort(Comparator.comparing(Claim::id, BY_ID));
            final Set<String> used = new HashSet<>(parent == null ? RESERVED : Set.of());
            for (final Claim claim : claims) {
                String segment = claim.stem() + claim.extension();
                int number = 2;
                while (!used.add(EntryNames.key(segment))) {
                    segment = claim.stem() + " (" + number + ")" + claim.extension();
                    number++;
                }
                final String path = base.isEmpty() ? segment : base + "/" + segment;
                if (claim.folder() != null) {
                    if (folderPaths.containsKey(claim.id())) {
                        throw new IllegalArgumentException("The folders form a cycle at " + claim.id());
                    }
                    folderPaths.put(claim.id(), path);
                    parentPaths.put(claim.id(), path);
                    parents.addLast(claim.id());
                } else if (claim.kept() != null) {
                    keptPaths.put(claim.id(), path);
                } else {
                    final Document document = Objects.requireNonNull(claim.document());
                    files.computeIfAbsent(claim.id(), ignored -> new ArrayList<>(Collections.nCopies(
                            document.outputs().size(), List.<String>of())))
                            .set(claim.output(), place(document.outputs().get(claim.output()), path, empty));
                    claimed.computeIfAbsent(claim.id(), ignored -> new ArrayList<>(Collections.nCopies(
                            document.outputs().size(), ""))).set(claim.output(), path);
                }
            }
            if (parent != null && claims.isEmpty()) {
                empty.add(base + "/");
            }
        }
        if (folderPaths.size() != folders.size()) {
            throw new IllegalArgumentException("Some folders cannot be reached from the top; they form a cycle");
        }
        empty.sort(Comparator.naturalOrder());
        final Map<UUID, List<List<String>>> byOutput = new HashMap<>();
        final Map<UUID, List<String>> joined = new HashMap<>();
        files.forEach((id, outputs) -> {
            byOutput.put(id, List.copyOf(outputs));
            joined.put(id, outputs.stream().flatMap(List::stream).toList());
        });
        final Map<UUID, List<String>> claims = new HashMap<>();
        claimed.forEach((id, paths) -> claims.put(id, List.copyOf(paths)));
        return new Layout(folderPaths, joined, keptPaths, empty, byOutput, claims);
    }

    /**
     * Places the files one format wrote for a document at the path it claimed, by the format's shape.
     *
     * @param document the format's output
     * @param path     the path it claimed
     * @param empty    receives the directory entry of a directory format that wrote nothing
     * @return the archive paths of its files, in the order the format wrote them
     */
    @NotNull
    private static List<String> place(@NotNull final Output document,
                                      @NotNull final String path,
                                      @NotNull final List<String> empty) {
        if (!document.written()) {
            return List.of();
        }
        if (document.shape().isFile()) {
            return List.of(path);
        }
        if (document.files().isEmpty()) {
            empty.add(path + "/");
            return List.of();
        }
        final List<String> placed = new ArrayList<>();
        for (final String file : document.files()) {
            placed.add(path + "/" + file);
        }
        return List.copyOf(placed);
    }

    /**
     * Returns the extension of a kept file's name, which the archive keeps as it is.
     *
     * @param name the file's name
     * @return the part from the last dot on, with the dot, if it follows at least one character and is 1 to 16 ASCII
     *         letters and digits; empty otherwise, so the whole name is escaped
     */
    @NotNull
    static String keptExtension(@NotNull final String name) {
        final int dot = name.lastIndexOf('.');
        final int length = name.length() - dot - 1;
        if (dot <= 0 || length < 1 || length > MAX_KEPT_EXTENSION) {
            return "";
        }
        for (int index = dot + 1; index < name.length(); index++) {
            final char character = name.charAt(index);
            if (!((character >= 'a' && character <= 'z') || (character >= 'A' && character <= 'Z')
                    || (character >= '0' && character <= '9'))) {
                return "";
            }
        }
        return name.substring(dot);
    }

    /**
     * Checks that a place is the top or a known folder.
     *
     * @param folders the known folders
     * @param place   the place, or {@code null} for the top
     * @param what    what sits there, for the message
     * @throws IllegalArgumentException if the place is unknown
     */
    private static void requireKnown(@NotNull final Map<UUID, Folder> folders,
                                     @Nullable final UUID place,
                                     @NotNull final String what) {
        if (place != null && !folders.containsKey(place)) {
            throw new IllegalArgumentException("The " + what + " sits in the folder " + place
                    + ", which is not exported");
        }
    }

    /**
     * Stands for the top of the project in maps that cannot hold {@code null} keys.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Top {

        /**
         * The key of the top.
         */
        @NotNull
        static final UUID KEY = new UUID(0L, 0L);

        /**
         * Prevents instantiation; the class only holds the key.
         */
        private Top() {
        }
    }

    /**
     * A folder to lay out.
     *
     * @param id     the folder id
     * @param parent the parent's id, or {@code null} at the top
     * @param name   the folder name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Folder(@NotNull UUID id, @Nullable UUID parent, @NotNull String name) {
    }

    /**
     * What one format wrote for a document.
     *
     * <p>A format that was left out of the export still claims its place, so the places of the others, which formats
     * may already have written into files as relative paths, stay what they were when the formats wrote.
     *
     * @param shape   the shape the format declares, already checked against the files
     * @param files   the paths the format wrote, in order; empty if it wrote nothing
     * @param written whether the format's files go into the archive; {@code false} for a format left out
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Output(@NotNull ExportShape shape, @NotNull List<String> files, boolean written) {

        /**
         * Validates the shape and copies the paths.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Output {
            Objects.requireNonNull(shape, "shape");
            files = List.copyOf(files);
        }

        /**
         * Describes files a format wrote.
         *
         * @param shape the shape the format declares
         * @param files the paths the format wrote, in order
         */
        Output(@NotNull final ExportShape shape, @NotNull final List<String> files) {
            this(shape, files, true);
        }
    }

    /**
     * A document to lay out.
     *
     * @param id      the document id
     * @param folder  the folder's id, or {@code null} at the top
     * @param name    the document name
     * @param outputs what each of its formats wrote, in the order the formats are named; empty if it is exported
     *                without a format
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Document(@NotNull UUID id,
                    @Nullable UUID folder,
                    @NotNull String name,
                    @NotNull List<Output> outputs) {

        /**
         * Copies the outputs.
         *
         * @throws NullPointerException if {@code id}, {@code name} or {@code outputs} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Document {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            outputs = List.copyOf(outputs);
        }

        /**
         * Creates a document exported in one format, or without one.
         *
         * @param id     the document id
         * @param folder the folder's id, or {@code null} at the top
         * @param name   the document name
         * @param shape  the shape its format declares; {@code null} if it is exported without a format
         * @param files  the paths its format wrote, in order
         * @throws NullPointerException if {@code id}, {@code name} or {@code files} is {@code null}
         */
        Document(@NotNull final UUID id,
                 @Nullable final UUID folder,
                 @NotNull final String name,
                 @Nullable final ExportShape shape,
                 @NotNull final List<String> files) {
            this(id, folder, name, shape == null ? List.of() : List.of(new Output(shape, files)));
        }
    }

    /**
     * A kept file to lay out.
     *
     * @param id     the kept file's id
     * @param folder the folder's id, or {@code null} at the top
     * @param name   its name, with its extension
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Kept(@NotNull UUID id, @Nullable UUID folder, @NotNull String name) {
    }

    /**
     * One entry's claim on a path in its folder.
     *
     * @param id        the entry's id
     * @param stem      its escaped name
     * @param extension the extension after it, with its dot, or empty
     * @param folder    the folder, or {@code null} for a document or a kept file
     * @param document  the document, or {@code null} for a folder or a kept file
     * @param kept      the kept file, or {@code null} for a folder or a document
     * @param output    for a document, the index of the format whose path this is; 0 otherwise
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Claim(@NotNull UUID id,
                         @NotNull String stem,
                         @NotNull String extension,
                         @Nullable Folder folder,
                         @Nullable Document document,
                         @Nullable Kept kept,
                         int output) {
    }

    /**
     * Where everything goes.
     *
     * @param folders the archive path of each folder's directory, by folder id
     * @param files   the archive paths of each document's format files, format after format in the order the
     *                formats are named, each in the order the format wrote them, by document id; a document exported
     *                without a format is missing, one whose directory formats wrote nothing has an empty list
     * @param kept    the archive path of each kept file, by its id
     * @param empty   the directory entries, ending in {@code /}, of the folders with nothing below them and of the
     *                documents whose directory format wrote nothing, sorted
     * @param outputs the same paths as {@code files}, one list per format in the order the formats are named
     * @param claims  the path each format of a document claimed, in the order the formats are named, by document id:
     *                the file of a one-file format, the directory of a directory format; a format left out claims its
     *                path too. The claims depend on the shapes alone, never on the files written, so a layout of the
     *                shapes gives the places before any format writes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Layout(@NotNull @Unmodifiable Map<UUID, String> folders,
                  @NotNull @Unmodifiable Map<UUID, List<String>> files,
                  @NotNull @Unmodifiable Map<UUID, String> kept,
                  @NotNull @Unmodifiable List<String> empty,
                  @NotNull @Unmodifiable Map<UUID, List<List<String>>> outputs,
                  @NotNull @Unmodifiable Map<UUID, List<String>> claims) {

        /**
         * Copies the maps and the list.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Layout {
            folders = Map.copyOf(folders);
            files = Map.copyOf(files);
            kept = Map.copyOf(kept);
            empty = List.copyOf(empty);
            outputs = Map.copyOf(outputs);
            claims = Map.copyOf(claims);
        }
    }
}
