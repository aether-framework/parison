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

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.extension.Contributed;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * One export format of a document type: how a document becomes files, and optionally how such files become a
 * document again.
 *
 * <p>A module declares its formats with {@link DocumentSpec#format(DocumentFormat)}. The user picks a format per
 * document type when exporting a project, and the files the format writes land in the export below a place the host
 * chooses for the document.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #name()} follows the segment rules of {@link ModuleId}, for example {@code csv} or
 *       {@code yaml-per-locale}, and is unique among the formats of one document type. It never changes once published,
 *       because export settings refer to it.</li>
 *   <li>{@link #write(Object)} is deterministic: the same content always gives the same files, byte for byte. It
 *       never fails for valid content. A format that cannot write some documents of its type says why with a
 *       {@link FormatRefusal}: from {@link #refusal(Object)} where the content alone tells, else by throwing a
 *       {@link FormatRefusedException} while it writes.</li>
 *   <li>{@link #read(FileSet, Object)} is optional. A format that supports it returns {@code true} from
 *       {@link #canRead()}; reading never throws for malformed files but returns an error that names the file and
 *       the problem.</li>
 *   <li>Formats are stateless and thread-safe; the host calls them from any thread.</li>
 * </ul>
 *
 * @param <T> the Java type of the document content
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FileSet
 */
@ApiStatus.OverrideOnly
public interface DocumentFormat<T> {

    /**
     * Returns the name of the format, unique among the formats of its document type.
     *
     * @return the name, for example {@code csv}
     */
    @NotNull
    String name();

    /**
     * Returns the name users see when they pick the format.
     *
     * @return the display name in the module's own language, for example {@code CSV (one table)}
     */
    @NotNull
    String displayName();

    /**
     * Returns the display name in other languages, by language tag.
     *
     * <p>Users whose interface language matches a tag see that name instead of {@link #displayName()}, see
     * {@link LocalizedText#in(String)} for the lookup. The tags are well-formed BCP 47 language tags and the texts
     * follow the rules of {@link #displayName()}; a violation is reported with the other problems of the module's
     * declaration.
     *
     * @return the translations; empty by default
     */
    @NotNull
    default Map<String, String> displayNameTranslations() {
        return Map.of();
    }

    /**
     * Returns a one-line description of the format, which the web interface shows next to its name, for example
     * {@code One file with a column per language, for spreadsheets}.
     *
     * <p>The text is not blank, has at most {@value LocalizedText#MAX_LENGTH} characters and no line breaks. It says
     * what the format is for or what it produces, so a person can choose without knowing the file type; the file
     * extension is shown separately.
     *
     * @return the description in the module's own language, or empty if the format has none; empty by default
     */
    @NotNull
    default Optional<String> description() {
        return Optional.empty();
    }

    /**
     * Returns the description in other languages, by language tag.
     *
     * <p>The rules of {@link #displayNameTranslations()} apply. Translations of a description need a
     * {@link #description() description} to translate.
     *
     * @return the translations; empty by default
     */
    @NotNull
    default Map<String, String> descriptionTranslations() {
        return Map.of();
    }

    /**
     * Writes a document into files.
     *
     * @param content the document content
     * @return the files, in a fixed order
     */
    @NotNull
    FileSet write(@NotNull final T content);

    /**
     * Writes a document into files, with a view of the project it belongs to.
     *
     * <p>Parison calls this method when it exports a project; by default it calls {@link #write(Object)}, so a format
     * that needs nothing beyond the document implements only that. A format that lets other modules add to its files
     * overrides this method and asks {@link FormatContext#extensions()} for the contributions, each time it writes:
     * {@snippet lang=java id=writeWithContext :
     * @NotNull
     * @Override
     * public FileSet write(@NotNull final SpawnMap content, @NotNull final FormatContext context) {
     *     final StringBuilder text = new StringBuilder();
     *     for (final Spawn spawn : content.spawns()) {
     *         text.append(spawn.id()).append(' ').append(spawn.kind());
     *         for (final Contributed<SpawnKind> kind : context.extensions().of(MapsApi.SPAWN_KINDS)) {
     *             kind.call(contributed -> contributed.describe(spawn))
     *                     .ifPresent(description -> text.append(' ').append(description));
     *         }
     *         text.append('\n');
     *     }
     *     return FileSet.builder().text("spawns.txt", text.toString()).build();
     * }
     * }
     * The rules of {@link #write(Object)} apply: the same content and the same contributions give the same files. A
     * contribution that throws is left out of the files and reported against its module, see
     * {@link Contributed#call(java.util.function.Function)}.
     *
     * @param content the document content
     * @param context the contributions and documents of the project; valid only during this call
     * @return the files, in a fixed order
     * @throws FormatRefusedException if the format cannot write the document, with the reason people read
     */
    @NotNull
    default FileSet write(@NotNull final T content, @NotNull final FormatContext context) {
        return this.write(content);
    }

    /**
     * Tells before writing whether the format cannot write a document, and why.
     *
     * <p>Parison asks while people choose the formats of an export, for every document of the type, and shows the
     * reason beside the format, so nobody learns from a missing file that a map was the wrong kind; an export never
     * calls {@link #write(Object, FormatContext)} for a document this method refuses, and lists the refusal in its
     * result. See {@link FormatRefusal} for an example.
     *
     * <p>The answer depends on the content alone, is quick, since it runs for every document whenever the export
     * settings are shown, and never throws. A format that finds out only while writing throws a
     * {@link FormatRefusedException} from {@link #write(Object, FormatContext)} instead.
     *
     * @param content the document content
     * @return why the format cannot write the document, or empty if it can; empty by default
     */
    @NotNull
    default Optional<FormatRefusal> refusal(@NotNull final T content) {
        return Optional.empty();
    }

    /**
     * Tells whether the format can read files back into a document.
     *
     * @return {@code true} if {@link #read(FileSet, Object)} is supported; {@code false} by default
     */
    default boolean canRead() {
        return false;
    }

    /**
     * Reads files into a document, starting from the current content of the document.
     *
     * <p>The current content lets a format keep what its files do not carry, such as internal ids or entries the files
     * leave out.
     *
     * @param files   the files, as {@link #write(Object)} lays them out
     * @param current the current content of the document
     * @return the new content, or an error naming the file and the problem; by default an error saying that the format
     *         cannot be read
     */
    @NotNull
    default DataResult<T> read(@NotNull final FileSet files, @NotNull final T current) {
        return DataResult.error("The format " + this.name() + " cannot be read back");
    }

    /**
     * Reads files into a document, starting from its current content, with a view of the project it belongs to.
     *
     * <p>By default it calls {@link #read(FileSet, Object)}, so a format that needs nothing beyond the files implements
     * only that. A format whose files name other files overrides this method and resolves their paths with
     * {@link FormatContext#assets()} and {@link FormatContext#documents()}. The rules of {@link #read(FileSet, Object)}
     * apply.
     *
     * @param files   the files, as {@link #write(Object, FormatContext)} lays them out
     * @param current the current content of the document
     * @param context the project's files and documents, from the place of the document's files; valid only during
     *                this call
     * @return the new content, or an error naming the file and the problem
     */
    @NotNull
    default DataResult<T> read(@NotNull final FileSet files,
                               @NotNull final T current,
                               @NotNull final FormatContext context) {
        return this.read(files, current);
    }

    /**
     * Returns the shape the format's files always take: exactly one file at a fixed path, or a directory.
     *
     * <p>Parison places an exported document by this declaration, never by how many files the document happens to
     * write, so its path stays the same whatever its content becomes; see {@link ExportShape}. A format that writes
     * one file declares {@link ExportShape#file(String)} with that file's path and then becomes
     * {@code <document name>.<extension>} in an archive; a format whose files depend on the content, such as one file
     * per language, keeps the default. Every export checks the written files against the shape and fails, naming the
     * format, if they do not match.
     * {@snippet lang=java id=exportShape :
     * @NotNull
     * @Override
     * public ExportShape shape() {
     *     return ExportShape.file("spawns.txt");
     * }
     * }
     *
     * @return the shape; {@link ExportShape#directory()} by default, which fits any number of files
     */
    @NotNull
    default ExportShape shape() {
        return ExportShape.directory();
    }

    /**
     * Returns which files the format can read as a new document, when someone brings existing files into a project.
     *
     * <p>A {@linkplain #canRead() readable} format may declare a {@link FileRecognition} of the kind that fits its
     * {@link #shape()}: by extension for a one-file format, by the paths below a directory for a directory format.
     * What it recognizes is read with {@link #readNew(FileSet, Object)}; for a one-file format the file arrives at
     * the path its shape declares. The module declaration check rejects a recognition on a format that cannot read,
     * and one of the wrong kind.
     * {@snippet lang=java id=fileRecognition :
     * @NotNull
     * @Override
     * public Optional<FileRecognition> recognition() {
     *     return Optional.of(FileRecognition.extensions("txt")
     *             .sniff(head -> head.firstLine().matches("\\S+ \\S+( .*)?")));
     * }
     * }
     *
     * @return the recognition, or empty if the format recognizes nothing; empty by default
     */
    @NotNull
    default Optional<FileRecognition> recognition() {
        return Optional.empty();
    }

    /**
     * Reads files that were not written by Parison into a new document.
     *
     * <p>Parison calls this when it brings files into a project that its {@link #recognition()} recognized, with the
     * {@linkplain DocumentDefinition#newContent() initial content} of a new document of the type. By default it calls
     * {@link #read(FileSet, Object)}. A format overrides it where a new document should take something from the files
     * that {@link #read(FileSet, Object)} keeps from the current content, such as a translation table that takes its
     * languages from the file instead of refusing a column the table does not have yet. The rules of
     * {@link #read(FileSet, Object)} apply: never throw for malformed files, return an error naming the file and the
     * problem.
     *
     * @param files   the files, as {@link #write(Object)} lays them out; for a one-file format the one file at the path
     *                its {@link #shape()} declares
     * @param initial the content of a new document of the type
     * @return the content, or an error naming the file and the problem
     */
    @NotNull
    default DataResult<T> readNew(@NotNull final FileSet files, @NotNull final T initial) {
        return this.read(files, initial);
    }

    /**
     * Reads files that were not written by Parison into a new document, with a view of the project the files are
     * brought into.
     *
     * <p>Parison calls this method when it brings files into a project; by default it calls
     * {@link #readNew(FileSet, Object)}, so formats whose files name nothing else keep working unchanged. A format
     * whose files name other files, such as a tileset naming its image, overrides it: the upload's files exist before
     * any document is read, and {@link FormatAssets#byPath(String)} turns a path into a reference to the file created
     * from it; every document of the upload has its id, and {@link DocumentLinks#byPath(String)} gives the id of the
     * document created from a path. A path that resolves to nothing is listed in the import's answer. The context's
     * {@link FormatContext#project()} shows no documents yet; {@link #link(Object, FormatContext)} sees them. The rules
     * of {@link #readNew(FileSet, Object)} apply.
     * {@snippet lang=java id=assetsRead :
     * @NotNull
     * @Override
     * public DataResult<Tileset> readNew(@NotNull final FileSet files,
     *                                    @NotNull final Tileset initial,
     *                                    @NotNull final FormatContext context) {
     *     final String source = imageSource(files);
     *     return context.assets().byPath(source)
     *             .map(image -> DataResult.success(new Tileset(initial.name(), image, source)))
     *             .orElseGet(() -> DataResult.error("The image path " + source + " leaves the project"));
     * }
     * }
     *
     * @param files   the files, as for {@link #readNew(FileSet, Object)}
     * @param initial the content of a new document of the type
     * @param context the files and documents the same import creates, from the place of the files read; valid only
     *                during this call
     * @return the content, or an error naming the file and the problem
     */
    @NotNull
    default DataResult<T> readNew(@NotNull final FileSet files,
                                  @NotNull final T initial,
                                  @NotNull final FormatContext context) {
        return this.readNew(files, initial);
    }

    /**
     * Completes a document read from files once every document of the same import has been read.
     *
     * <p>Parison runs this linking pass after it has read every document an upload brings, before it stores any. The
     * context's {@link FormatContext#project()} shows the documents of the import, with the content each format read,
     * of the format's module's types and, for a contributed format, of the type's module, so a format can complete a
     * document from another it names: a map taking the tile counts of its tilesets, found by the ids
     * {@link DocumentLinks#byPath(String)} gave. The files and links of
     * {@link #readNew(FileSet, Object, FormatContext)} are there too, from the place of the document's files. By
     * default the content is kept as read. The rules of {@link #readNew(FileSet, Object)} apply: never throw, return
     * an error naming the problem, which the import reports against the document's file.
     *
     * @param content the content {@link #readNew(FileSet, Object, FormatContext)} read
     * @param context the import's documents, files and links; valid only during this call
     * @return the completed content, or an error naming the problem; by default {@code content} as it is
     */
    @NotNull
    default DataResult<T> link(@NotNull final T content, @NotNull final FormatContext context) {
        return DataResult.success(content);
    }
}
