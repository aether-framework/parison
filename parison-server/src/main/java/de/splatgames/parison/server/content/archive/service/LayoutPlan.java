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

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileHead;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.server.common.files.TemporaryFile;
import de.splatgames.parison.server.common.names.EntryNames;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decides what an upload of files from elsewhere becomes: which directories become folders, which files and
 * directories become documents of which module, which are kept as they are, and which are left out.
 *
 * <h2>Recognizing</h2>
 * Every readable format of an active module that declares a {@link FileRecognition} is asked, the same way for every
 * module. Directories are tried from the top down: a directory that a directory format recognizes becomes one
 * candidate, and its files are not tried on their own, unless the person chooses {@value #FOLDER} for it; then it is
 * a folder and what lies in it is tried. Every other file is tried by the one-file formats. A directory is offered to
 * the formats only if every path below it is a valid {@link FileSet} path, since that is the only way a format can be
 * handed its files.
 *
 * <h2>Choices</h2>
 * A candidate with one claim takes it; one with several needs the person's choice of a claim key, and stays open until
 * they make it; one without claims is {@value #SKIP}ped unless the person chooses {@value #KEEP}. A choice can also
 * skip or keep a recognized candidate. A choice that does not fit its candidate is ignored.
 *
 * <h2>Names and folders</h2>
 * A document is named after its file without the recognized extension, or after its directory; a kept file keeps its
 * whole name. A candidate whose name, or the name of a directory above it, breaks the rules of names in the tree can
 * only be left out. Folders appear for the directories above something that is imported, and for directories the
 * upload holds empty.
 *
 * <p>Instances are immutable. The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LayoutPlan {

    /**
     * Logs recognitions that failed.
     */
    private static final Logger LOG = LoggerFactory.getLogger(LayoutPlan.class);

    /**
     * The choice that keeps a file as it is.
     */
    static final String KEEP = "keep";

    /**
     * The choice that leaves a candidate out.
     */
    static final String SKIP = "skip";

    /**
     * The choice that makes a recognized directory a folder.
     */
    static final String FOLDER = "folder";

    /**
     * The candidates in upload order: directories before the files of their parent, both sorted by path.
     */
    @NotNull
    @Unmodifiable
    private final List<Item> items;

    /**
     * The folders that appear, by path, sorted.
     */
    @NotNull
    @Unmodifiable
    private final List<String> folders;

    /**
     * Creates a plan.
     *
     * @param items   the candidates
     * @param folders the folders
     */
    private LayoutPlan(@NotNull final List<Item> items, @NotNull final List<String> folders) {
        this.items = List.copyOf(items);
        this.folders = List.copyOf(folders);
    }

    /**
     * Plans an upload.
     *
     * @param upload      the upload
     * @param recognizers the formats to ask, in module, type and format order
     * @param choices     the person's choices by candidate path
     * @return the plan
     */
    @NotNull
    static LayoutPlan of(@NotNull final ForeignUpload upload,
                         @NotNull final List<Recognizer> recognizers,
                         @NotNull final Map<String, String> choices) {
        final Map<String, Set<String>> childDirectories = new HashMap<>();
        final Map<String, List<String>> childFiles = new HashMap<>();
        for (final String directory : upload.directories()) {
            childDirectories.computeIfAbsent(parentOf(directory), key -> new TreeSet<>()).add(directory);
        }
        for (final String file : new TreeSet<>(upload.files().keySet())) {
            childFiles.computeIfAbsent(parentOf(file), key -> new ArrayList<>()).add(file);
        }
        final List<Item> items = new ArrayList<>();
        walk("", upload, recognizers, choices, childDirectories, childFiles, items);
        final Set<String> folders = new TreeSet<>();
        for (final Item item : items) {
            if (item.imported()) {
                addWithParents(item.folder(), folders);
            }
        }
        for (final String directory : upload.directories()) {
            final String prefix = directory + "/";
            final boolean empty = upload.files().keySet().stream().noneMatch(path -> path.startsWith(prefix));
            final boolean inside = items.stream().anyMatch(item -> item.directory()
                    && (directory.startsWith(item.path() + "/") || directory.equals(item.path())));
            if (empty && !inside && validFolder(directory)) {
                addWithParents(directory, folders);
            }
        }
        return new LayoutPlan(items, new ArrayList<>(folders));
    }

    /**
     * Returns the candidates.
     *
     * @return the candidates, directories before the files of their parent, both sorted by path
     */
    @NotNull
    @Unmodifiable
    List<Item> items() {
        return this.items;
    }

    /**
     * Returns the folders that appear.
     *
     * @return the paths, sorted, every folder after the one above it
     */
    @NotNull
    @Unmodifiable
    List<String> folders() {
        return this.folders;
    }

    /**
     * Tries the directories and files directly in one directory.
     *
     * @param directory        the directory, empty for the top
     * @param upload           the upload
     * @param recognizers      the formats
     * @param choices          the choices
     * @param childDirectories the directories in each directory
     * @param childFiles       the files in each directory
     * @param items            receives the candidates
     */
    private static void walk(@NotNull final String directory,
                             @NotNull final ForeignUpload upload,
                             @NotNull final List<Recognizer> recognizers,
                             @NotNull final Map<String, String> choices,
                             @NotNull final Map<String, Set<String>> childDirectories,
                             @NotNull final Map<String, List<String>> childFiles,
                             @NotNull final List<Item> items) {
        for (final String child : childDirectories.getOrDefault(directory, Set.of())) {
            final Map<String, TemporaryFile> below = below(upload, child);
            final List<Claim> claims = below.isEmpty() || !validPaths(below.keySet()) ? List.of()
                    : directoryClaims(below, recognizers);
            final String choice = choices.get(child);
            if (!claims.isEmpty() && !FOLDER.equals(choice)) {
                final long size = below.values().stream().mapToLong(TemporaryFile::size).sum();
                items.add(Item.of(child, true, size, nameOf(child), claims, choice, ""));
            } else {
                walk(child, upload, recognizers, choices, childDirectories, childFiles, items);
            }
        }
        final int budget = recognizers.stream().filter(recognizer -> !recognizer.recognition().isDirectory())
                .mapToInt(recognizer -> recognizer.recognition().sniffBytes()).max().orElse(0);
        for (final String file : childFiles.getOrDefault(directory, List.of())) {
            final TemporaryFile content = Objects.requireNonNull(upload.files().get(file));
            final long size = content.size();
            final byte[] head = content.head(budget);
            final List<Claim> claims = new ArrayList<>();
            for (final Recognizer recognizer : recognizers) {
                if (!recognizer.recognition().isDirectory() && recognizer.matches(List.of(FileHead.of(
                        nameOf(file), size, head, recognizer.recognition().sniffBytes())))) {
                    claims.add(new Claim(recognizer, matchedExtension(nameOf(file), recognizer.recognition())));
                }
            }
            items.add(Item.of(file, false, size, nameOf(file), claims, choices.get(file), ""));
        }
    }

    /**
     * Asks the directory formats about a directory.
     *
     * <p>Each file's head is read once, as long as the largest budget of the directory formats asks for, and cut to
     * each format's own budget.
     *
     * @param below       the files below it, by path relative to it
     * @param recognizers the formats
     * @return the claims, in recognizer order
     */
    @NotNull
    private static List<Claim> directoryClaims(@NotNull final Map<String, TemporaryFile> below,
                                               @NotNull final List<Recognizer> recognizers) {
        final List<Claim> claims = new ArrayList<>();
        final int budget = recognizers.stream().filter(recognizer -> recognizer.recognition().isDirectory())
                .mapToInt(recognizer -> recognizer.recognition().sniffBytes()).max().orElse(0);
        final Map<String, byte[]> heads = new LinkedHashMap<>();
        final Map<String, Long> sizes = new LinkedHashMap<>();
        below.forEach((path, file) -> {
            heads.put(path, file.head(budget));
            sizes.put(path, file.size());
        });
        for (final Recognizer recognizer : recognizers) {
            if (recognizer.recognition().isDirectory()) {
                final int sniff = recognizer.recognition().sniffBytes();
                final List<FileHead> fileHeads = new ArrayList<>();
                heads.forEach((path, head) -> fileHeads.add(FileHead.of(path, Objects.requireNonNull(sizes.get(path)),
                        Arrays.copyOf(head, Math.min(head.length, sniff)), sniff)));
                if (recognizer.matches(fileHeads)) {
                    claims.add(new Claim(recognizer, ""));
                }
            }
        }
        return claims;
    }

    /**
     * Returns the files below a directory.
     *
     * @param upload    the upload
     * @param directory the directory
     * @return the unpacked files by path relative to the directory, sorted by path
     */
    @NotNull
    static Map<String, TemporaryFile> below(@NotNull final ForeignUpload upload, @NotNull final String directory) {
        final Map<String, TemporaryFile> below = new TreeMap<>();
        final String prefix = directory + "/";
        upload.files().forEach((path, file) -> {
            if (path.startsWith(prefix)) {
                below.put(path.substring(prefix.length()), file);
            }
        });
        return below;
    }

    /**
     * Tells whether paths can be handed to a format as one file set.
     *
     * @param paths the paths
     * @return {@code true} if every path follows the rules of {@link FileSet} and none differs from another only in
     *         letter case
     */
    private static boolean validPaths(@NotNull final Set<String> paths) {
        final FileSet.Builder builder = FileSet.builder();
        try {
            for (final String path : paths) {
                builder.add(path, new byte[0]);
            }
            return true;
        } catch (final IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * Returns the longest extension of a recognition that a file name ends in.
     *
     * @param name        the file name
     * @param recognition the recognition, which matched the name
     * @return the extension with its dot, as the name writes it
     */
    @NotNull
    private static String matchedExtension(@NotNull final String name, @NotNull final FileRecognition recognition) {
        final String lowerCase = name.toLowerCase(Locale.ROOT);
        String longest = "";
        for (final String extension : recognition.extensions()) {
            if (lowerCase.endsWith("." + extension) && extension.length() + 1 > longest.length()) {
                longest = name.substring(name.length() - extension.length() - 1);
            }
        }
        return longest;
    }

    /**
     * Returns the directory a path lies in.
     *
     * @param path the path
     * @return the parent's path, empty at the top
     */
    @NotNull
    static String parentOf(@NotNull final String path) {
        final int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }

    /**
     * Returns the last segment of a path.
     *
     * @param path the path
     * @return the name
     */
    @NotNull
    static String nameOf(@NotNull final String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /**
     * Tells whether every segment of a directory's path is a valid folder name.
     *
     * @param directory the directory's path, empty for the top
     * @return {@code true} if a folder can be created for each segment
     */
    static boolean validFolder(@NotNull final String directory) {
        if (directory.isEmpty()) {
            return true;
        }
        for (final String segment : directory.split("/", -1)) {
            if (EntryNames.problem(segment) != null) {
                return false;
            }
        }
        return true;
    }

    /**
     * Adds a folder and every folder above it.
     *
     * @param folder  the folder's path, empty for the top
     * @param folders receives the paths
     */
    private static void addWithParents(@NotNull final String folder, @NotNull final Set<String> folders) {
        String current = folder;
        while (!current.isEmpty() && folders.add(current)) {
            current = parentOf(current);
        }
    }

    /**
     * A readable format of an active module that recognizes files.
     *
     * @param module      the module id
     * @param definition  the document type
     * @param format      the format
     * @param recognition what it recognizes
     * @param contributed the contribution, or {@code null} for a format of the type's own module
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Recognizer(@NotNull String module,
                      @NotNull DocumentDefinition<?> definition,
                      @NotNull DocumentFormat<?> format,
                      @NotNull FileRecognition recognition,
                      @Nullable ContributedFormat<?> contributed) {

        /**
         * Returns the key a choice names this format by.
         *
         * @return {@code <module>:<type>:<format>}, for example {@code core.translation:table:csv}
         */
        @NotNull
        String key() {
            return this.definition.type().id() + ":" + this.name();
        }

        /**
         * Returns the format's name; a contributed format's as it said when contributed.
         *
         * @return the name
         */
        @NotNull
        String name() {
            return this.contributed == null ? this.format.name() : this.contributed.name();
        }

        /**
         * Returns the format's shape; a contributed format's as it said when contributed.
         *
         * @return the shape
         */
        @NotNull
        ExportShape shape() {
            return this.contributed == null ? this.format.shape() : this.contributed.shape();
        }

        /**
         * Returns the module whose code reads the files: the contributor of a contributed format, else the type's.
         *
         * @return the module id
         */
        @NotNull
        String reader() {
            return this.contributed == null ? this.module : this.contributed.contributor().value();
        }

        /**
         * Asks the recognition whether it claims what it is shown, containing a failure of the module's code.
         *
         * @param heads the heads of the file, or of the files of a directory
         * @return {@code true} if it claims them; {@code false} also when the recognition failed
         */
        boolean matches(@NotNull final List<FileHead> heads) {
            try {
                return this.recognition.isDirectory() ? this.recognition.matches(heads)
                        : this.recognition.matches(heads.getFirst());
            } catch (final RuntimeException | LinkageError failure) {
                LOG.warn("The format {} of {} from {} failed while it recognized files; it claims none",
                        this.name(), this.definition.type().id(), this.reader(), failure);
                return false;
            }
        }

        /**
         * Lists the recognizers of some module definitions and of the formats other modules contribute to their
         * types.
         *
         * <p>A contributed format recognizes files as documents of the type it is contributed to, so the document
         * belongs to the type's module, as with the type's own formats.
         *
         * @param modules     the definitions by module id, in the order to ask them
         * @param contributed the formats other modules contribute, in load order
         * @return the readable formats that declare a recognition, in module and type order, each type's own formats
         *         first and then the contributed ones
         */
        @NotNull
        static List<Recognizer> of(@NotNull final Map<String, List<DocumentDefinition<?>>> modules,
                                   @NotNull final List<ContributedFormat<?>> contributed) {
            final List<Recognizer> recognizers = new ArrayList<>();
            modules.forEach((module, documents) -> {
                for (final DocumentDefinition<?> document : documents) {
                    for (final DocumentFormat<?> format : document.formats()) {
                        final FileRecognition recognition = format.recognition().orElse(null);
                        if (format.canRead() && recognition != null) {
                            recognizers.add(new Recognizer(module, document, format, recognition, null));
                        }
                    }
                    // A contributed format answers from what it said when contributed, so its code runs only to read.
                    for (final ContributedFormat<?> format : contributed) {
                        final FileRecognition recognition = format.recognition().orElse(null);
                        if (format.type().equals(document.type()) && format.canRead() && recognition != null) {
                            recognizers.add(new Recognizer(module, document, format.format(), recognition, format));
                        }
                    }
                }
            });
            return List.copyOf(recognizers);
        }
    }

    /**
     * One format's claim on a candidate.
     *
     * @param recognizer the format
     * @param extension  the extension the file name ends in, with its dot, as written; empty for a directory
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Claim(@NotNull Recognizer recognizer, @NotNull String extension) {
    }

    /**
     * What a candidate is after the claims and the person's choice.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Status {

        /**
         * A module takes it: one claims it, or the person chose one.
         */
        RECOGNIZED,

        /**
         * Several modules claim it and the person has not chosen; nothing can be imported until they do.
         */
        CONFLICT,

        /**
         * No module claims it.
         */
        UNKNOWN
    }

    /**
     * A file or directory of the upload and what becomes of it.
     *
     * @param path      the path in the upload
     * @param directory whether it is a directory a directory format claims
     * @param size      the bytes of the file, or of every file below the directory
     * @param folder    the path of the folder it lands in, empty for the top
     * @param claims    the formats that claim it
     * @param choice    what becomes of it: a claim's key, {@value #KEEP}, {@value #SKIP}, or {@code null} for an
     *                  open conflict
     * @param status    whether a module takes it, several claim it, or none
     * @param name      the name it gets in the tree
     * @param problem   why it can only be left out or why reading it failed, or empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Item(@NotNull String path,
                boolean directory,
                long size,
                @NotNull String folder,
                @NotNull @Unmodifiable List<Claim> claims,
                @Nullable String choice,
                @NotNull Status status,
                @NotNull String name,
                @NotNull String problem) {

        /**
         * Builds a candidate from its claims and the person's choice.
         *
         * @param path      the path
         * @param directory whether it is a claimed directory
         * @param size      the size
         * @param fileName  the last segment of its path
         * @param claims    the claims
         * @param wanted    the person's choice, or {@code null}
         * @param problem   a problem found before, or empty
         * @return the candidate
         */
        @NotNull
        static Item of(@NotNull final String path,
                       final boolean directory,
                       final long size,
                       @NotNull final String fileName,
                       @NotNull final List<Claim> claims,
                       @Nullable final String wanted,
                       @NotNull final String problem) {
            final Map<String, Claim> byKey = new LinkedHashMap<>();
            claims.forEach(claim -> byKey.putIfAbsent(claim.recognizer().key(), claim));
            String choice;
            if (wanted != null && (byKey.containsKey(wanted) || SKIP.equals(wanted)
                    || (KEEP.equals(wanted) && !directory))) {
                choice = wanted;
            } else if (byKey.size() == 1) {
                choice = byKey.keySet().iterator().next();
            } else {
                choice = byKey.isEmpty() ? SKIP : null;
            }
            final Claim chosen = choice == null ? null : byKey.get(choice);
            final Status status = byKey.isEmpty() ? Status.UNKNOWN
                    : chosen == null && choice == null ? Status.CONFLICT : Status.RECOGNIZED;
            final String name = chosen == null || directory ? fileName
                    : fileName.substring(0, fileName.length() - chosen.extension().length());
            String found = problem;
            if (found.isEmpty() && (!validFolder(parentOf(path)) || EntryNames.problem(name) != null)) {
                found = "name";
            }
            if (!found.isEmpty() && choice != null && !SKIP.equals(choice) && found.equals("name")) {
                choice = SKIP;
            }
            return new Item(path, directory, size, parentOf(path), List.copyOf(byKey.values()), choice, status, name,
                    found);
        }

        /**
         * Returns the claim the choice names.
         *
         * @return the claim, or {@code null} if the candidate is kept, skipped or open
         */
        @Nullable
        Claim chosen() {
            return this.claims.stream().filter(claim -> claim.recognizer().key().equals(this.choice)).findFirst()
                    .orElse(null);
        }

        /**
         * Tells whether the candidate becomes a document or a kept file.
         *
         * @return {@code true} unless it is skipped or open
         */
        boolean imported() {
            return this.choice != null && !SKIP.equals(this.choice);
        }

        /**
         * Returns the candidate with a problem found while reading it.
         *
         * @param found the problem, a sentence
         * @return the candidate with the problem
         */
        @NotNull
        Item withProblem(@NotNull final String found) {
            return new Item(this.path, this.directory, this.size, this.folder, this.claims, this.choice, this.status,
                    this.name, Objects.requireNonNull(found, "found"));
        }
    }

    /**
     * Returns a copy of the plan with some candidates replaced, as reading them found problems.
     *
     * @param replaced the candidates by path
     * @return the plan
     */
    @NotNull
    LayoutPlan with(@NotNull final Map<String, Item> replaced) {
        final List<Item> changed = new ArrayList<>();
        for (final Item item : this.items) {
            changed.add(replaced.getOrDefault(item.path(), item));
        }
        return new LayoutPlan(changed, this.folders);
    }

    /**
     * Returns the plan with some files kept that were left out by default, with the folders they land in.
     *
     * @param paths the paths of the files to keep
     * @return the new plan; this plan if {@code paths} is empty
     */
    @NotNull
    LayoutPlan keeping(@NotNull final Collection<String> paths) {
        if (paths.isEmpty()) {
            return this;
        }
        final List<Item> changed = new ArrayList<>();
        final Set<String> folders = new TreeSet<>(this.folders);
        for (final Item item : this.items) {
            if (paths.contains(item.path())) {
                changed.add(new Item(item.path(), item.directory(), item.size(), item.folder(), item.claims(), KEEP,
                        item.status(), item.name(), item.problem()));
                addWithParents(item.folder(), folders);
            } else {
                changed.add(item);
            }
        }
        return new LayoutPlan(changed, new ArrayList<>(folders));
    }

    /**
     * Orders the documents' folders and the kept files' folders for the archive manifest the import is planned as.
     *
     * @return the folders, every folder after the one above it
     */
    @NotNull
    List<String> foldersTopDown() {
        final List<String> sorted = new ArrayList<>(new LinkedHashSet<>(this.folders));
        sorted.sort(Comparator.comparingInt((String path) -> path.split("/", -1).length)
                .thenComparing(Comparator.naturalOrder()));
        return sorted;
    }
}
