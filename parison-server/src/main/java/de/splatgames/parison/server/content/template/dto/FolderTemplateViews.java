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

package de.splatgames.parison.server.content.template.dto;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.template.FolderTemplate;
import de.splatgames.parison.module.api.template.TemplateProblem;
import de.splatgames.parison.server.platform.modules.dto.ModuleInfo;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The request and response bodies of the folder template endpoints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FolderTemplateViews {

    /**
     * Prevents instantiation; the class only holds records.
     */
    private FolderTemplateViews() {
    }

    /**
     * Converts a text with translations into its response form.
     *
     * @param text the text
     * @return the response form
     */
    @NotNull
    public static ModuleInfo.Localized localized(@NotNull final LocalizedText text) {
        return new ModuleInfo.Localized(text.text(), text.translations());
    }

    /**
     * Where a template comes from.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTemplateOrigin", description = "Where a folder template comes from: SERVER for one a "
            + "server administrator uploaded, MODULE for one a module ships.")
    public enum Origin {

        /**
         * A server administrator uploaded it.
         */
        SERVER,

        /**
         * A module ships it.
         */
        MODULE
    }

    /**
     * One problem of a template, with where it is.
     *
     * @param line      the line, from 1
     * @param column    the column in code points, from 1
     * @param path      the place in the structure as a JSON Pointer, or the empty string
     * @param kind      the stable code of the kind of problem
     * @param arguments the details the message names, by name
     * @param message   the problem in one English sentence
     * @param excerpt   the text of the line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTemplateProblem", description = "One reason a folder template cannot be used, with its line "
            + "and column. Clients translate it by kind and arguments and fall back to message.")
    public record Problem(
            @Schema(description = "The line, from 1.", example = "4") int line,
            @Schema(description = "The column in code points, from 1.", example = "13") int column,
            @Schema(description = "The place in the template as a JSON Pointer; empty for the file as a whole or a "
                    + "syntax error.", example = "/folders/1/name") @NotNull String path,
            @Schema(description = "What kind of problem it is: syntax, encoding, too-large, empty, anchor, wrong-type, "
                    + "unknown-field, missing-field, duplicate-field, format-unsupported, list-empty, text-blank, "
                    + "text-too-long, text-control, name-space-at-end, name-separator, name-dots, name-taken, "
                    + "language-tag, language-duplicate, translation-empty, translation-without-default, too-deep, "
                    + "too-many-folders, module-id, module-duplicate, too-many-modules or path-too-long.",
                    example = "name-taken") @NotNull String kind,
            @Schema(description = "The details the message names, by name; which names a kind carries is fixed per "
                    + "kind.", example = "{\"name\": \"harbor\", \"firstLine\": \"3\", \"language\": \"\"}")
            @NotNull @Unmodifiable Map<String, String> arguments,
            @Schema(description = "The problem in one English sentence.",
                    example = "The name \"harbor\" is already taken here by the folder on line 3; names in one place "
                            + "differ in more than case") @NotNull String message,
            @Schema(description = "The text of the line, cut to 160 characters.", example = "  - name: harbor")
            @NotNull String excerpt) {

        /**
         * Validates the components and copies the arguments.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Problem {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(kind, "kind");
            arguments = Collections.unmodifiableSortedMap(new TreeMap<>(Objects.requireNonNull(arguments,
                    "arguments")));
            Objects.requireNonNull(message, "message");
            Objects.requireNonNull(excerpt, "excerpt");
        }

        /**
         * Converts a problem into its response form.
         *
         * @param problem the problem
         * @return the response form
         */
        @NotNull
        public static Problem of(@NotNull final TemplateProblem problem) {
            return new Problem(problem.line(), problem.column(), problem.path(), problem.kind().code(),
                    problem.arguments(), problem.message(), problem.excerpt());
        }
    }

    /**
     * One folder of a template.
     *
     * @param name    the name, with its translations
     * @param modules the ids of the modules whose documents usually go here
     * @param folders the folders inside it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTemplateFolder", description = "One folder of a template, with the folders inside it.")
    public record Folder(
            @Schema(description = "The folder's name, with its translations; a project gets the name in the language "
                    + "of the person who creates it.") @NotNull ModuleInfo.Localized name,
            @Schema(description = "The modules whose documents usually go here, by module id.",
                    example = "[\"core.translation\"]") @NotNull @Unmodifiable List<String> modules,
            @Schema(description = "The folders inside it, in the order of the template.")
            @NotNull @Unmodifiable List<Folder> folders) {

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Folder {
            Objects.requireNonNull(name, "name");
            modules = List.copyOf(Objects.requireNonNull(modules, "modules"));
            folders = List.copyOf(Objects.requireNonNull(folders, "folders"));
        }

        /**
         * Converts a folder of a template into its response form.
         *
         * @param folder the folder
         * @return the response form
         */
        @NotNull
        public static Folder of(@NotNull final FolderTemplate.Folder folder) {
            return new Folder(localized(folder.name()), folder.modules().stream().map(ModuleId::value).toList(),
                    folder.folders().stream().map(Folder::of).toList());
        }
    }

    /**
     * The module that ships a template.
     *
     * @param id   the module id
     * @param name the module's name, with its translations
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTemplateModule", description = "The module that ships a template.")
    public record ModuleRef(
            @Schema(description = "The module id.", example = "core.translation") @NotNull String id,
            @Schema(description = "The module's name, with its translations.") @NotNull ModuleInfo.Localized name) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ModuleRef {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * A template that can be used.
     *
     * @param id               the template's id: a UUID for an uploaded one, {@code <module id>:<name>} for a shipped
     *                         one, or the empty string for a person's own file
     * @param origin           where it comes from, or {@code null} for a person's own file
     * @param module           the module that ships it, or {@code null}
     * @param name             its name, with its translations
     * @param description      its description, with its translations, or {@code null}
     * @param folders          the folders at the top
     * @param folderCount      how many folders it holds at every level
     * @param suggestedModules every module its folders name, each once, in the order they first appear
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTemplate", description = "A tree of folders a new project can start with.")
    public record Template(
            @Schema(description = "The template's id: a UUID for one an administrator uploaded, '<module id>:<name>' "
                    + "for one a module ships, empty for a person's own file.", example = "core.translation:by-scene")
            @NotNull String id,
            @Schema(description = "Where it comes from; null for a person's own file.", nullable = true)
            @Nullable Origin origin,
            @Schema(description = "The module that ships it; null otherwise.", nullable = true)
            @Nullable ModuleRef module,
            @Schema(description = "Its name, with its translations.") @NotNull ModuleInfo.Localized name,
            @Schema(description = "One sentence on what it suits, with its translations; null if it has none.",
                    nullable = true) @Nullable ModuleInfo.Localized description,
            @Schema(description = "The folders at the top, in the order of the template.")
            @NotNull @Unmodifiable List<Folder> folders,
            @Schema(description = "How many folders it holds at every level.", example = "6") int folderCount,
            @Schema(description = "Every module its folders name, each once; creating a project offers to turn the "
                    + "installed ones on.", example = "[\"core.translation\"]")
            @NotNull @Unmodifiable List<String> suggestedModules) {

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if a non-null component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Template {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            folders = List.copyOf(Objects.requireNonNull(folders, "folders"));
            suggestedModules = List.copyOf(Objects.requireNonNull(suggestedModules, "suggestedModules"));
        }

        /**
         * Converts a checked template into its response form.
         *
         * @param id       the template's id
         * @param origin   where it comes from, or {@code null}
         * @param module   the module that ships it, or {@code null}
         * @param template the template
         * @return the response form
         */
        @NotNull
        public static Template of(@NotNull final String id,
                                  @Nullable final Origin origin,
                                  @Nullable final ModuleRef module,
                                  @NotNull final FolderTemplate template) {
            return new Template(id, origin, module, localized(template.name()),
                    template.description().map(FolderTemplateViews::localized).orElse(null),
                    template.folders().stream().map(Folder::of).toList(), template.folderCount(),
                    template.suggestedModules().stream().map(ModuleId::value).toList());
        }
    }

    /**
     * The outcome of checking a template's text.
     *
     * @param template the template, or {@code null} if it has problems
     * @param problems the problems in file order; empty if it can be used
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTemplateCheck", description = "The outcome of checking a folder template: the template, or "
            + "every problem with its line and column.")
    public record Check(
            @Schema(description = "The template; null if it has problems.", nullable = true)
            @Nullable Template template,
            @Schema(description = "The problems in file order; empty if the template can be used.")
            @NotNull @Unmodifiable List<Problem> problems) {

        /**
         * Validates the components and copies the problems.
         *
         * @throws NullPointerException if {@code problems} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Check {
            problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
        }
    }

    /**
     * A template as server administrators manage it.
     *
     * @param id        the template's id
     * @param origin    where it comes from
     * @param module    the module that ships it, or {@code null} for an uploaded one
     * @param file      the template's name in its module's jar, or {@code null} for an uploaded one
     * @param template  the template, or {@code null} if it has problems
     * @param problems  the problems; empty if it can be used
     * @param enabled   whether people creating a project are offered it, if it can be used
     * @param updatedAt when it was uploaded or switched last, or {@code null} for a shipped one never switched
     * @param updatedBy who did that, or {@code null}
     * @param version   the version to send with a change of an uploaded template, or {@code null} for a shipped one
     * @param source    the YAML of an uploaded template, or {@code null} for a shipped one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ManagedFolderTemplate", description = "A folder template as server administrators see it: "
            + "uploaded or shipped by a module, offered or not, and its problems if it cannot be used.")
    public record Managed(
            @Schema(description = "The template's id.", example = "core.translation:by-scene") @NotNull String id,
            @Schema(description = "Where it comes from.") @NotNull Origin origin,
            @Schema(description = "The module that ships it; null for an uploaded one.", nullable = true)
            @Nullable ModuleRef module,
            @Schema(description = "The template's name in its module's jar; null for an uploaded one.",
                    example = "by-scene", nullable = true) @Nullable String file,
            @Schema(description = "The template; null if it has problems.", nullable = true)
            @Nullable Template template,
            @Schema(description = "Why it cannot be used, with lines and columns; empty if it can.")
            @NotNull @Unmodifiable List<Problem> problems,
            @Schema(description = "Whether people creating a project are offered it, as long as it can be used.")
            boolean enabled,
            @Schema(description = "When it was uploaded or switched last; null for a shipped one never switched.",
                    nullable = true) @Nullable Instant updatedAt,
            @Schema(description = "The name of who did that; null if unknown.", example = "Erik", nullable = true)
            @Nullable String updatedBy,
            @Schema(description = "The version to send with a change of an uploaded template; null for a shipped "
                    + "one.", example = "0", nullable = true) @Nullable Long version,
            @Schema(description = "The YAML of an uploaded template; null for a shipped one.", nullable = true)
            @Nullable String source) {

        /**
         * Validates the components and copies the problems.
         *
         * @throws NullPointerException if a non-null component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Managed {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(origin, "origin");
            problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
        }
    }

    /**
     * A template's text, to check or to upload.
     *
     * @param source the YAML
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTemplateSource", description = "A folder template's YAML.")
    public record Source(
            @Schema(description = "The YAML, at most 65536 bytes in UTF-8.",
                    example = "name: By chapter\nfolders:\n  - name: Chapters\n") @Nullable String source) {
    }

    /**
     * A corrected text for an uploaded template.
     *
     * @param source  the YAML
     * @param version the version the correction is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTemplateReplacement", description = "A corrected YAML for an uploaded folder template.")
    public record Replacement(
            @Schema(description = "The YAML, at most 65536 bytes in UTF-8.") @Nullable String source,
            @Schema(description = "The version the correction is based on.", example = "0") @Nullable Long version) {
    }

    /**
     * Whether a template is offered.
     *
     * @param enabled whether people creating a project are offered it
     * @param version for an uploaded template, the version the change is based on; ignored for a shipped one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTemplateSwitch", description = "Whether a folder template is offered.")
    public record Switch(
            @Schema(description = "Whether people creating a project are offered it.") boolean enabled,
            @Schema(description = "For an uploaded template, the version the change is based on; ignored for a "
                    + "shipped one.", example = "0", nullable = true) @Nullable Long version) {
    }

    /**
     * What a project's folders start from.
     *
     * @param template the id of a template the server offers, or {@code null} to use {@code source}
     * @param source   the YAML of the person's own template, or {@code null} to use {@code template}
     * @param language the language to name the folders in, a BCP 47 tag; {@code null} for the names as written
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTemplateApplication", description = "What a new project's folders start from: a template "
            + "the server offers, or the person's own YAML. Exactly one of template and source is given.")
    public record Application(
            @Schema(description = "The id of a template the server offers.", example = "core.translation:by-scene",
                    nullable = true) @Nullable String template,
            @Schema(description = "The YAML of the person's own template.", nullable = true) @Nullable String source,
            @Schema(description = "The language to name the folders in, a BCP 47 tag such as de; null for the names "
                    + "as written.", example = "de", nullable = true) @Nullable String language) {
    }

    /**
     * The outcome of starting a project's folders from a template.
     *
     * @param folders  how many folders were created; 0 if the person's own file was refused
     * @param problems the problems of the person's own file; empty if folders were created
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTemplateApplied", description = "The folders a template created, or the problems of the "
            + "person's own file, which create nothing.")
    public record Applied(
            @Schema(description = "How many folders were created; 0 if the file was refused.", example = "6")
            int folders,
            @Schema(description = "The problems of the person's own file, with lines and columns; empty if folders "
                    + "were created.") @NotNull @Unmodifiable List<Problem> problems) {

        /**
         * Validates the components and copies the problems.
         *
         * @throws NullPointerException if {@code problems} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Applied {
            problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
        }
    }

    /**
     * The outcome of uploading or correcting a template.
     *
     * @param template the stored template, or {@code null} if the file was refused
     * @param problems the problems that refused the file; empty if it was stored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTemplateUpload", description = "The stored folder template, or the problems that refused "
            + "the file, which stores nothing.")
    public record Upload(
            @Schema(description = "The stored template; null if the file was refused.", nullable = true)
            @Nullable Managed template,
            @Schema(description = "The problems that refused the file, with lines and columns; empty if it was "
                    + "stored.") @NotNull @Unmodifiable List<Problem> problems) {

        /**
         * Validates the components and copies the problems.
         *
         * @throws NullPointerException if {@code problems} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Upload {
            problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
        }
    }
}
