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

package de.splatgames.parison.module.api.template;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A folder template: a tree of folders a new project can start with, written in YAML.
 *
 * <p>Templates come from three places: a server administrator uploads them, a module ships them in its jar (see
 * {@link ModuleSpec#folderTemplate(String)}), and a person creating a project reads in their own file for that project.
 * All three are the same format and are read by {@link #read(String)}.
 *
 * <h2>The format</h2>
 * <pre>{@code
 * # yaml-language-server: $schema=https://parison.example.com/api/v1/schemas/folder-template.schema.json
 * format: 1
 * name: By chapter
 * description: A folder per chapter, and one for what all chapters share
 * translations:
 *   de:
 *     name: Nach Kapiteln
 *     description: Ein Ordner pro Kapitel und einer für das, was alle Kapitel teilen
 * folders:
 *   - name: Chapters
 *     translations: { de: Kapitel, ja: 章 }
 *     folders:
 *       - name: 01 Prologue
 *         modules: [core.translation]
 *   - name: Shared
 * }</pre>
 * <ul>
 *   <li>{@code format} is optional and, when written, {@value #FORMAT}.</li>
 *   <li>{@code name} is required: not blank, at most {@value #MAX_NAME_LENGTH} characters, no control characters.
 *       {@code description} is optional, with the same rules and at most {@value LocalizedText#MAX_LENGTH}
 *       characters.</li>
 *   <li>{@code translations} gives name and description in other languages, keyed by BCP 47 language tag; each
 *       translation has at least one of the two, and a description only when the template has one.</li>
 *   <li>{@code folders} is required and holds at least one folder. A folder has a {@code name} by the rules of
 *       folder names in a project: 1 to {@value #MAX_FOLDER_NAME_LENGTH} characters, no {@code /} or {@code \}, no
 *       control characters, not only dots, no white space at either end. Its optional {@code translations} map
 *       language tags to names by the same rules, its optional {@code modules} name at most {@value #MAX_MODULES}
 *       modules whose documents usually go there, and its optional {@code folders} the folders inside it.</li>
 *   <li>Two folders in one place never share a name, ignoring case, in the names as written or in any language of
 *       the template.</li>
 *   <li>A template holds at most {@value #MAX_FOLDERS} folders, at most {@value #MAX_DEPTH} levels deep, and the
 *       file at most {@value #MAX_BYTES} bytes of UTF-8. Anchors and aliases are refused, and every field not named
 *       here is a problem, so a misspelled field never goes unnoticed.</li>
 * </ul>
 * Templates hold folders only, never documents: a document's content belongs to its module and its data version, so
 * a template stays valid whatever modules a server runs.
 *
 * <h2>The schema</h2>
 * {@link #schema()} returns the same rules as a JSON Schema (draft 2020-12, {@code $id} {@value #SCHEMA_ID}), which
 * the server publishes at {@code /api/v1/schemas/folder-template.schema.json}. With the comment line of the example
 * at the top of a file, editors that use the YAML language server (VS Code, IntelliJ IDEA) check the file while it is
 * written. The reader goes further than a schema can in three places: names unique per place ignoring case, language
 * tags checked by BCP 47 rather than by their shape, and lengths in UTF-16 units, as Parison stores names, where the
 * schema counts code points.
 *
 * <h2>Applying</h2>
 * When a project starts from a template, Parison creates the folders from the top down, each in the language of the
 * person creating the project by {@link LocalizedText#in(String)}, and offers to turn on the modules the folders
 * name. The project's own rules apply as for folders made by hand.
 *
 * <p>Instances are immutable and thread-safe. Two templates are equal when they have the same format, texts and
 * folders, positions included.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderTemplateCheck
 * @see TemplateProblem
 */
public final class FolderTemplate {

    /**
     * The version of the format this release reads and writes.
     */
    public static final int FORMAT = 1;

    /**
     * The most bytes of UTF-8 a template file may have.
     */
    public static final int MAX_BYTES = 65_536;

    /**
     * The most folders a template may hold, at every level together.
     */
    public static final int MAX_FOLDERS = 200;

    /**
     * The deepest a folder may be nested; the folders at the top are at depth 1.
     */
    public static final int MAX_DEPTH = 12;

    /**
     * The most characters of a template's name and of each of its translations.
     */
    public static final int MAX_NAME_LENGTH = 64;

    /**
     * The most characters of a folder name, as in a project.
     */
    public static final int MAX_FOLDER_NAME_LENGTH = 100;

    /**
     * The most modules one folder may name.
     */
    public static final int MAX_MODULES = 16;

    /**
     * The {@code $id} of the JSON Schema of the format.
     */
    public static final String SCHEMA_ID = "urn:parison:schema:folder-template:1";

    /**
     * Where a module keeps a template in its jar, before the template's name and {@value #ENTRY_SUFFIX}.
     */
    public static final String ENTRY_PREFIX = "META-INF/parison/folder-templates/";

    /**
     * The file name extension of a template in a module's jar.
     */
    public static final String ENTRY_SUFFIX = ".yaml";

    /**
     * The class path resource that holds the JSON Schema, next to this class.
     */
    private static final String SCHEMA_RESOURCE = "folder-template.schema.json";

    /**
     * The format version.
     */
    private final int format;

    /**
     * The name, with its translations.
     */
    @NotNull
    private final LocalizedText name;

    /**
     * The description with its translations, or {@code null}.
     */
    @Nullable
    private final LocalizedText description;

    /**
     * The folders at the top.
     */
    @NotNull
    private final List<Folder> folders;

    /**
     * Creates a template from checked parts.
     *
     * @param format      the format version
     * @param name        the name
     * @param description the description, or {@code null}
     * @param folders     the folders at the top
     */
    FolderTemplate(final int format,
                   @NotNull final LocalizedText name,
                   @Nullable final LocalizedText description,
                   @NotNull final List<Folder> folders) {
        this.format = format;
        this.name = name;
        this.description = description;
        this.folders = List.copyOf(folders);
    }

    /**
     * Reads and checks a template.
     *
     * <p>Reading never throws for a mistake in the text: every problem is in the returned check, each with its line,
     * column and a sentence on what to change, so a person fixes the file in one pass. A byte order mark at the start
     * is skipped.
     * {@snippet lang=java id=readFolderTemplate :
     * final FolderTemplateCheck check = FolderTemplate.read("""
     *         name: By chapter
     *         folders:
     *           - name: Chapters
     *             folders:
     *               - name: 01 Prologue
     *           - name: Shared
     *         """);
     * final int folders = check.require().folderCount();
     * }
     * Here {@code folders} is 3.
     *
     * @param source the template's text
     * @return the template, or its problems
     * @throws NullPointerException if {@code source} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static FolderTemplateCheck read(@NotNull final String source) {
        return TemplateReader.read(Objects.requireNonNull(source, "source"));
    }

    /**
     * Reads and checks a template from its bytes, which must be UTF-8.
     *
     * <p>Bytes that are no UTF-8 are a problem of kind {@link TemplateProblem.Kind#ENCODING}, a file over
     * {@value #MAX_BYTES} bytes one of kind {@link TemplateProblem.Kind#TOO_LARGE}; otherwise the result is that of
     * {@link #read(String)}.
     *
     * @param source the template's bytes
     * @return the template, or its problems
     * @throws NullPointerException if {@code source} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static FolderTemplateCheck read(@NotNull final byte[] source) {
        return TemplateReader.read(Objects.requireNonNull(source, "source"));
    }

    /**
     * Returns the JSON Schema of the format, as the server publishes it.
     *
     * @return the schema's JSON text
     */
    @NotNull
    public static String schema() {
        try (InputStream in = FolderTemplate.class.getResourceAsStream(SCHEMA_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("The schema " + SCHEMA_RESOURCE + " is missing from the module API");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("Reading the folder template schema failed", exception);
        }
    }

    /**
     * Returns where a module keeps a template of a name in its jar.
     *
     * @param name the template's name, as declared with
     *             {@link ModuleSpec#folderTemplate(String)}
     * @return the jar entry, such as {@code META-INF/parison/folder-templates/by-chapter.yaml}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public static String entry(@NotNull final String name) {
        return ENTRY_PREFIX + Objects.requireNonNull(name, "name") + ENTRY_SUFFIX;
    }

    /**
     * Returns the format version the file was written in.
     *
     * @return the version, {@value #FORMAT} in this release
     */
    public int format() {
        return this.format;
    }

    /**
     * Returns the template's name, with its translations.
     *
     * @return the name
     */
    @NotNull
    public LocalizedText name() {
        return this.name;
    }

    /**
     * Returns the template's description, with its translations.
     *
     * @return the description, or empty if the template has none
     */
    @NotNull
    public Optional<LocalizedText> description() {
        return Optional.ofNullable(this.description);
    }

    /**
     * Returns the folders at the top of the template.
     *
     * @return the folders in the order of the file; never empty
     */
    @NotNull
    @Unmodifiable
    public List<Folder> folders() {
        return this.folders;
    }

    /**
     * Counts the template's folders at every level.
     *
     * @return the number of folders, at least 1
     */
    public int folderCount() {
        int count = 0;
        final List<Folder> pending = new ArrayList<>(this.folders);
        while (!pending.isEmpty()) {
            final Folder folder = pending.removeLast();
            count++;
            pending.addAll(folder.folders());
        }
        return count;
    }

    /**
     * Returns every module a folder of the template names, each once.
     *
     * @return the module ids in the order they first appear, depth first in the order of the file
     */
    @NotNull
    @Unmodifiable
    public List<ModuleId> suggestedModules() {
        final Set<ModuleId> modules = new LinkedHashSet<>();
        collect(this.folders, modules);
        return List.copyOf(modules);
    }

    /**
     * Adds the modules of folders and their subfolders, depth first.
     *
     * @param folders the folders
     * @param modules receives the modules
     */
    private static void collect(@NotNull final List<Folder> folders, @NotNull final Set<ModuleId> modules) {
        for (final Folder folder : folders) {
            modules.addAll(folder.modules());
            collect(folder.folders(), modules);
        }
    }

    /**
     * Tells whether another object is a template with the same format, texts and folders.
     *
     * @param other the other object
     * @return {@code true} if they are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final FolderTemplate template && this.format == template.format
                && this.name.equals(template.name) && Objects.equals(this.description, template.description)
                && this.folders.equals(template.folders);
    }

    /**
     * Returns a hash code consistent with {@link #equals(Object)}.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.format, this.name, this.description, this.folders);
    }

    /**
     * Returns the template's name and how many folders it holds.
     *
     * @return a short description
     */
    @NotNull
    @Override
    public String toString() {
        return "FolderTemplate[" + this.name.text() + ", " + this.folderCount() + " folders]";
    }

    /**
     * One folder of a template.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name    the folder's name, with its translations
     * @param modules the modules whose documents usually go here, in the order of the file; copied
     * @param folders the folders inside it, in the order of the file; copied
     * @param line    the line of the folder in the file, from 1
     * @param column  the column of the folder in the file, from 1
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Folder(@NotNull LocalizedText name,
                         @NotNull @Unmodifiable List<ModuleId> modules,
                         @NotNull @Unmodifiable List<Folder> folders,
                         int line,
                         int column) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Folder {
            Objects.requireNonNull(name, "name");
            modules = List.copyOf(Objects.requireNonNull(modules, "modules"));
            folders = List.copyOf(Objects.requireNonNull(folders, "folders"));
        }
    }
}
