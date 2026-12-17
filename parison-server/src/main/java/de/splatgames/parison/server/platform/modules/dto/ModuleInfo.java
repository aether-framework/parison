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

package de.splatgames.parison.server.platform.modules.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import de.splatgames.parison.module.api.work.ProgressState;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Describes one installed module, as returned by {@code GET /api/v1/modules}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param file        the file name of the module jar
 * @param state       {@code ACTIVE} or {@code FAILED}
 * @param id          the module id, or {@code null} if the manifest could not be read
 * @param version     the module version, or {@code null} if the manifest could not be read
 * @param displayName the name users see, or {@code null} if the manifest could not be read
 * @param displayNames the display name in other languages by BCP 47 language tag, sorted by tag; empty if the module
 *                    declares no translation or the manifest could not be read
 * @param icon        the name of the module's Lucide icon, or {@code null} if the module declares none or the
 *                    manifest could not be read
 * @param description the one-line description of the module, or {@code null} if the module declares none or the
 *                    manifest could not be read
 * @param problems    why the module failed; empty for an active module
 * @param documents   the document types; empty if the manifest could not be read
 * @param warnings    what may go wrong although the module runs; empty if nothing
 * @param ui          the module's browser UI, or {@code null} if it has none or is not active
 * @param sha256      the SHA-256 hash of the jar in lower-case hexadecimal, or {@code null} if it could not be read
 * @param installedAt when the jar was last modified, or {@code null} if it could not be read
 * @param activities  the things people do in a project with the module, in declaration order; empty if it declares
 *                    none or the manifest could not be read
 * @param iconUrl     the path of the module's own SVG icon, or {@code null} if its jar has none or it is not active
 * @param extensionPoints the ids of the extension points the module offers other modules, in declaration order; empty
 *                    if it offers none or failed to load
 * @param integrations the modules this module adds to, in declaration order; empty if it adds to none or failed to
 *                    load
 * @param illustrations the module's checked illustrations, in declaration order; empty if it declares none or is not
 *                    active
 * @param coverIllustration the name of the illustration that stands for the module, or {@code null} if it declares
 *                    none or is not active
 * @param requires    the ids of the modules a project must use before it can use this one, in declaration order;
 *                    empty if it needs none or the manifest could not be read
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.modules.web.v1.ModuleController
 */
@Schema(description = "An installed module and whether it is in use.")
public record ModuleInfo(
        @Schema(description = "The file name of the module jar.", example = "parison-module-translation.jar")
        @NotNull String file,
        @Schema(description = "ACTIVE if the module is in use, FAILED if it could not be loaded.",
                allowableValues = {"ACTIVE", "FAILED"})
        @NotNull String state,
        @Schema(description = "The module id; absent if the manifest could not be read.", example = "acme.quests",
                nullable = true)
        @Nullable String id,
        @Schema(description = "The module version; absent if the manifest could not be read.", example = "0.1.0",
                nullable = true)
        @Nullable String version,
        @Schema(description = "The name users see; absent if the manifest could not be read.",
                example = "Translation", nullable = true)
        @Nullable String displayName,
        @Schema(description = "The display name in other languages, by BCP 47 language tag. Show the entry for the "
                + "user's interface language, trying the tag with its last subtags removed (de-AT, then de), and "
                + "displayName if none fits. Left out if the module declares no translation.",
                example = "{\"de\": \"Übersetzung\", \"ja\": \"翻訳\"}")
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        @NotNull @Unmodifiable Map<String, String> displayNames,
        @Schema(description = "The name of the icon to show for the module, from the Lucide icon set in kebab-case, "
                + "such as languages or message-square. Only its form is checked: lower-case letters and digits with "
                + "single hyphens, at most 48 characters. Show a generic module icon for a name the client does not "
                + "know. Absent if the module declares no icon or the manifest could not be read.",
                example = "languages", nullable = true)
        @Nullable String icon,
        @Schema(description = "A one-line description of what the module is for, in the module's own language and "
                + "its translations. Left out if the module declares none or the manifest could not be read.",
                nullable = true)
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        @Nullable Localized description,
        @ArraySchema(arraySchema = @Schema(description = "Why the module failed, one sentence each; empty for an "
                + "active module."))
        @NotNull @Unmodifiable List<String> problems,
        @ArraySchema(arraySchema = @Schema(description = "The document types of the module."))
        @NotNull @Unmodifiable List<DocumentInfo> documents,
        @ArraySchema(arraySchema = @Schema(description = "What may go wrong although the module runs, one sentence "
                + "each, for administrators: for example a UI whose styles were compiled with another Tailwind CSS "
                + "minor than the shell's, or a failed rebuild of a UI served in development mode. Empty if "
                + "nothing."))
        @NotNull @Unmodifiable List<String> warnings,
        @Schema(description = "The module's browser UI, from which the shell loads its editors; absent if the module "
                + "has none or is not active.", nullable = true)
        @Nullable Ui ui,
        @Schema(description = "The SHA-256 hash of the jar file in lower-case hexadecimal, as sha256sum prints it, "
                + "so an administrator can tell which build is installed. It identifies the build; it does not "
                + "prove who made it. Absent if the file could not be read.",
                example = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08", nullable = true)
        @Nullable String sha256,
        @Schema(description = "When the jar file was last modified, which is when it was copied into the modules "
                + "directory. Absent if the file could not be read.", nullable = true)
        @Nullable Instant installedAt,
        @ArraySchema(arraySchema = @Schema(description = "What people do in a project with the module, in their "
                + "words, in the module's order: the shell asks a person which of these they do and opens their "
                + "areas and lists the work queues that serve them first. Left out if the module declares none; then "
                + "everything of the module concerns everybody."))
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        @NotNull @Unmodifiable List<ActivityInfo> activities,
        @Schema(description = "The path of the module's own icon, an SVG from its jar that the server checked when "
                + "it scanned the module: shapes only, without scripts, event handlers, embedded content or "
                + "external references. Draw it as a mask in the module's color, and prefer it to icon. The path "
                + "changes with the file, so the file can be cached as immutable. Absent if the module brings no "
                + "icon of its own or is not active.", example = "/modules/acme.quests/icon/5d1c9e07.svg",
                nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Nullable String iconUrl,
        @ArraySchema(arraySchema = @Schema(description = "The ids of the extension points the module offers other "
                + "modules, <owner>/<name>@<major>, in declaration order: places where other modules can add to "
                + "what it does, such as columns of an export. Left out if it offers none or failed to load."))
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        @NotNull @Unmodifiable List<String> extensionPoints,
        @ArraySchema(arraySchema = @Schema(description = "The modules this module adds to when they are installed, "
                + "in declaration order. Left out if it adds to none or failed to load."))
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        @NotNull @Unmodifiable List<IntegrationInfo> integrations,
        @ArraySchema(arraySchema = @Schema(description = "The pictures the module ships, still or as short scenes, "
                + "which the server checked when it loaded the module. Activities, the cover and the module's own "
                + "browser code name them; fetch one from its url. Left out if the module declares none or is not "
                + "active."))
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        @NotNull @Unmodifiable List<IllustrationInfo> illustrations,
        @Schema(description = "The name of the illustration that stands for the module as a whole, shown on its card "
                + "where people choose what a project holds. Left out if the module declares none or is not "
                + "active.", example = "tilemap", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Nullable String coverIllustration,
        @ArraySchema(arraySchema = @Schema(description = "The ids of the modules a project must use before it can use "
                + "this one, in declaration order: turning this module on in a project is refused while one of them "
                + "is off, so a client turns them on first. Left out if it needs none or the manifest could not be "
                + "read."))
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        @NotNull @Unmodifiable List<String> requires) {

    /**
     * Creates a description of a module that needs no other module.
     *
     * @param file              the file name of the module jar
     * @param state             {@code ACTIVE} or {@code FAILED}
     * @param id                the module id, or {@code null}
     * @param version           the module version, or {@code null}
     * @param displayName       the name users see, or {@code null}
     * @param displayNames      the display name in other languages by language tag
     * @param icon              the name of the module's icon, or {@code null}
     * @param description       the one-line description, or {@code null}
     * @param problems          why the module failed
     * @param documents         the document types
     * @param warnings          what may go wrong although the module runs
     * @param ui                the module's browser UI, or {@code null}
     * @param sha256            the SHA-256 hash of the jar, or {@code null}
     * @param installedAt       when the jar was last modified, or {@code null}
     * @param activities        the things people do with the module
     * @param iconUrl           the path of the module's own SVG icon, or {@code null}
     * @param extensionPoints   the ids of the module's extension points
     * @param integrations      the modules this module adds to
     * @param illustrations     the module's checked illustrations
     * @param coverIllustration the name of the illustration that stands for the module, or {@code null}
     * @throws NullPointerException under the same conditions as the canonical constructor
     */
    public ModuleInfo(@NotNull final String file,
                      @NotNull final String state,
                      @Nullable final String id,
                      @Nullable final String version,
                      @Nullable final String displayName,
                      @NotNull final Map<String, String> displayNames,
                      @Nullable final String icon,
                      @Nullable final Localized description,
                      @NotNull final List<String> problems,
                      @NotNull final List<DocumentInfo> documents,
                      @NotNull final List<String> warnings,
                      @Nullable final Ui ui,
                      @Nullable final String sha256,
                      @Nullable final Instant installedAt,
                      @NotNull final List<ActivityInfo> activities,
                      @Nullable final String iconUrl,
                      @NotNull final List<String> extensionPoints,
                      @NotNull final List<IntegrationInfo> integrations,
                      @NotNull final List<IllustrationInfo> illustrations,
                      @Nullable final String coverIllustration) {
        this(file, state, id, version, displayName, displayNames, icon, description, problems, documents, warnings,
                ui, sha256, installedAt, activities, iconUrl, extensionPoints, integrations, illustrations,
                coverIllustration, List.of());
    }

    /**
     * Creates a description without illustrations.
     *
     * @param file            the file name of the module jar
     * @param state           {@code ACTIVE} or {@code FAILED}
     * @param id              the module id, or {@code null}
     * @param version         the module version, or {@code null}
     * @param displayName     the name users see, or {@code null}
     * @param displayNames    the display name in other languages by language tag
     * @param icon            the name of the module's icon, or {@code null}
     * @param description     the one-line description, or {@code null}
     * @param problems        why the module failed
     * @param documents       the document types
     * @param warnings        what may go wrong although the module runs
     * @param ui              the module's browser UI, or {@code null}
     * @param sha256          the SHA-256 hash of the jar, or {@code null}
     * @param installedAt     when the jar was last modified, or {@code null}
     * @param activities      the things people do with the module
     * @param iconUrl         the path of the module's own SVG icon, or {@code null}
     * @param extensionPoints the ids of the module's extension points
     * @param integrations    the modules this module adds to
     * @throws NullPointerException under the same conditions as the canonical constructor
     */
    public ModuleInfo(@NotNull final String file,
                      @NotNull final String state,
                      @Nullable final String id,
                      @Nullable final String version,
                      @Nullable final String displayName,
                      @NotNull final Map<String, String> displayNames,
                      @Nullable final String icon,
                      @Nullable final Localized description,
                      @NotNull final List<String> problems,
                      @NotNull final List<DocumentInfo> documents,
                      @NotNull final List<String> warnings,
                      @Nullable final Ui ui,
                      @Nullable final String sha256,
                      @Nullable final Instant installedAt,
                      @NotNull final List<ActivityInfo> activities,
                      @Nullable final String iconUrl,
                      @NotNull final List<String> extensionPoints,
                      @NotNull final List<IntegrationInfo> integrations) {
        this(file, state, id, version, displayName, displayNames, icon, description, problems, documents, warnings,
                ui, sha256, installedAt, activities, iconUrl, extensionPoints, integrations, List.of(), null);
    }

    /**
     * Creates a description without extension points and integrations.
     *
     * @param file         the file name of the module jar
     * @param state        {@code ACTIVE} or {@code FAILED}
     * @param id           the module id, or {@code null}
     * @param version      the module version, or {@code null}
     * @param displayName  the name users see, or {@code null}
     * @param displayNames the display name in other languages by language tag
     * @param icon         the name of the module's icon, or {@code null}
     * @param description  the one-line description, or {@code null}
     * @param problems     why the module failed
     * @param documents    the document types
     * @param warnings     what may go wrong although the module runs
     * @param ui           the module's browser UI, or {@code null}
     * @param sha256       the SHA-256 hash of the jar, or {@code null}
     * @param installedAt  when the jar was last modified, or {@code null}
     * @param activities   the things people do with the module
     * @param iconUrl      the path of the module's own SVG icon, or {@code null}
     * @throws NullPointerException under the same conditions as the canonical constructor
     */
    public ModuleInfo(@NotNull final String file,
                      @NotNull final String state,
                      @Nullable final String id,
                      @Nullable final String version,
                      @Nullable final String displayName,
                      @NotNull final Map<String, String> displayNames,
                      @Nullable final String icon,
                      @Nullable final Localized description,
                      @NotNull final List<String> problems,
                      @NotNull final List<DocumentInfo> documents,
                      @NotNull final List<String> warnings,
                      @Nullable final Ui ui,
                      @Nullable final String sha256,
                      @Nullable final Instant installedAt,
                      @NotNull final List<ActivityInfo> activities,
                      @Nullable final String iconUrl) {
        this(file, state, id, version, displayName, displayNames, icon, description, problems, documents, warnings,
                ui, sha256, installedAt, activities, iconUrl, List.of(), List.of());
    }

    /**
     * Creates a description without activities.
     *
     * @param file         the file name of the module jar
     * @param state        {@code ACTIVE} or {@code FAILED}
     * @param id           the module id, or {@code null}
     * @param version      the module version, or {@code null}
     * @param displayName  the name users see, or {@code null}
     * @param displayNames the display name in other languages by language tag
     * @param icon         the name of the module's icon, or {@code null}
     * @param description  the one-line description, or {@code null}
     * @param problems     why the module failed
     * @param documents    the document types
     * @param warnings     what may go wrong although the module runs
     * @param ui           the module's browser UI, or {@code null}
     * @param sha256       the SHA-256 hash of the jar, or {@code null}
     * @param installedAt  when the jar was last modified, or {@code null}
     * @throws NullPointerException under the same conditions as the canonical constructor
     */
    public ModuleInfo(@NotNull final String file,
                      @NotNull final String state,
                      @Nullable final String id,
                      @Nullable final String version,
                      @Nullable final String displayName,
                      @NotNull final Map<String, String> displayNames,
                      @Nullable final String icon,
                      @Nullable final Localized description,
                      @NotNull final List<String> problems,
                      @NotNull final List<DocumentInfo> documents,
                      @NotNull final List<String> warnings,
                      @Nullable final Ui ui,
                      @Nullable final String sha256,
                      @Nullable final Instant installedAt) {
        this(file, state, id, version, displayName, displayNames, icon, description, problems, documents, warnings,
                ui, sha256, installedAt, List.of());
    }

    /**
     * Creates a description without an icon of the module's own.
     *
     * @param file         the file name of the module jar
     * @param state        {@code ACTIVE} or {@code FAILED}
     * @param id           the module id, or {@code null}
     * @param version      the module version, or {@code null}
     * @param displayName  the name users see, or {@code null}
     * @param displayNames the display name in other languages by language tag
     * @param icon         the name of the module's icon, or {@code null}
     * @param description  the one-line description, or {@code null}
     * @param problems     why the module failed
     * @param documents    the document types
     * @param warnings     what may go wrong although the module runs
     * @param ui           the module's browser UI, or {@code null}
     * @param sha256       the SHA-256 hash of the jar, or {@code null}
     * @param installedAt  when the jar was last modified, or {@code null}
     * @param activities   the things people do with the module
     * @throws NullPointerException under the same conditions as the canonical constructor
     */
    public ModuleInfo(@NotNull final String file,
                      @NotNull final String state,
                      @Nullable final String id,
                      @Nullable final String version,
                      @Nullable final String displayName,
                      @NotNull final Map<String, String> displayNames,
                      @Nullable final String icon,
                      @Nullable final Localized description,
                      @NotNull final List<String> problems,
                      @NotNull final List<DocumentInfo> documents,
                      @NotNull final List<String> warnings,
                      @Nullable final Ui ui,
                      @Nullable final String sha256,
                      @Nullable final Instant installedAt,
                      @NotNull final List<ActivityInfo> activities) {
        this(file, state, id, version, displayName, displayNames, icon, description, problems, documents, warnings,
                ui, sha256, installedAt, activities, null);
    }

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException if {@code file}, {@code state}, {@code problems}, {@code documents},
     *                              {@code warnings}, {@code activities}, {@code extensionPoints},
     *                              {@code integrations}, {@code illustrations} or {@code requires} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleInfo {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(state, "state");
        displayNames = Collections.unmodifiableSortedMap(new TreeMap<>(Objects.requireNonNull(displayNames,
                "displayNames")));
        problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
        documents = List.copyOf(Objects.requireNonNull(documents, "documents"));
        warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings"));
        activities = List.copyOf(Objects.requireNonNull(activities, "activities"));
        extensionPoints = List.copyOf(Objects.requireNonNull(extensionPoints, "extensionPoints"));
        integrations = List.copyOf(Objects.requireNonNull(integrations, "integrations"));
        illustrations = List.copyOf(Objects.requireNonNull(illustrations, "illustrations"));
        requires = List.copyOf(Objects.requireNonNull(requires, "requires"));
    }

    /**
     * One illustration of a module: its name, where to fetch it and whether it is a scene.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name  the name of the illustration, unique in the module
     * @param url   the path to fetch the checked illustration from
     * @param scene whether the illustration has steps that Parison plays
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "IllustrationInfo", description = "A picture a module ships, still or as a short scene.")
    public record IllustrationInfo(
            @Schema(description = "The name of the illustration, unique in the module.", example = "place-objects")
            @NotNull String name,
            @Schema(description = "The path of the checked illustration: GET it for the picture and the steps of its "
                    + "scene.", example = "/api/v1/modules/acme.tilemap/illustrations/place-objects")
            @NotNull String url,
            @Schema(description = "Whether the illustration is a scene, a picture with steps Parison plays in a "
                    + "loop.", example = "true")
            boolean scene) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code name} or {@code url} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public IllustrationInfo {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(url, "url");
        }
    }

    /**
     * A module that this module adds to, and what it adds.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param module the id of the module added to
     * @param active whether that module is installed and loaded, so the integration runs
     * @param points the ids of its extension points this module contributes to, in the order of the contributions;
     *               empty while the module added to is not loaded
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "IntegrationInfo", description = "A module that this module adds to when both are installed, such "
            + "as a characters module that adds a column to the export of translation tables. Each project uses the "
            + "contributions only while it has both modules turned on.")
    public record IntegrationInfo(
            @Schema(description = "The id of the module added to.", example = "core.translation")
            @NotNull String module,
            @Schema(description = "Whether the module added to is installed and loaded, so the integration runs.",
                    example = "true")
            boolean active,
            @ArraySchema(arraySchema = @Schema(description = "The ids of the extension points of that module this "
                    + "module contributes to, <owner>/<name>@<major>; empty while that module is not loaded."))
            @NotNull @Unmodifiable List<String> points) {

        /**
         * Validates the components and copies the points.
         *
         * @throws NullPointerException if {@code module} or {@code points} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public IntegrationInfo {
            Objects.requireNonNull(module, "module");
            points = List.copyOf(Objects.requireNonNull(points, "points"));
        }
    }

    /**
     * A thing people do in a project with a module.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param id          the id of the activity, unique in the module
     * @param displayName the name people choose the activity by
     * @param description the one-line description, or {@code null} if the activity has none
     * @param areas       the names of the document types the activity opens first, in the module's order
     * @param perLanguage whether a person does the activity in one language at a time
     * @param inSourceLanguage whether a person does the activity in the project's source language
     * @param illustration the name of the illustration on the activity's card, or {@code null} if it has none
     * @param demo        the id of the live demo on the activity's card, or {@code null} if it has none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ActivityInfo", description = "A thing people do in a project with a module, named in their "
            + "words, such as Paint maps or Record voice lines.")
    public record ActivityInfo(
            @Schema(description = "The id of the activity, unique in the module. Answers are stored as "
                    + "<module>:<id>, for example acme.tilemap:paint-maps.", example = "paint-maps")
            @NotNull String id,
            @Schema(description = "The name a person chooses the activity by.")
            @NotNull Localized displayName,
            @Schema(description = "One line that tells a person whether the activity is theirs. Left out if the "
                    + "activity has none.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable Localized description,
            @ArraySchema(arraySchema = @Schema(description = "The names of the document types the activity opens "
                    + "first, in the module's order; every document type of the module if the module names none."))
            @NotNull @Unmodifiable List<String> areas,
            @Schema(description = "Whether a person does the activity in one language at a time; the shell then "
                    + "asks for the person's language when a module reports language scopes.", example = "false")
            boolean perLanguage,
            @Schema(description = "Whether a person does the activity in the project's source language, such as "
                    + "writing the dialogue; the shell takes the source language as the person's language instead of "
                    + "asking. Never true together with perLanguage. Left out when false.", example = "true")
            @JsonInclude(JsonInclude.Include.NON_DEFAULT)
            boolean inSourceLanguage,
            @Schema(description = "The name of one of the module's illustrations, shown on the activity's card. Left "
                    + "out if the activity has none.", example = "place-objects", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable String illustration,
            @Schema(description = "The id of the module's live demo on the activity's card: a contribution of its "
                    + "browser code to the shell's slot shell/demo@1, played in place of the illustration wherever it "
                    + "can run. Left out if the activity has none.", example = "place-objects", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable String demo) {

        /**
         * Creates an activity that is not done in the source language and has no illustration.
         *
         * @param id          the id of the activity
         * @param displayName the name people choose the activity by
         * @param description the one-line description, or {@code null}
         * @param areas       the names of the document types the activity opens first
         * @param perLanguage whether a person does the activity in one language at a time
         * @throws NullPointerException if {@code id}, {@code displayName} or {@code areas} is {@code null}
         */
        public ActivityInfo(@NotNull final String id,
                            @NotNull final Localized displayName,
                            @Nullable final Localized description,
                            @NotNull final List<String> areas,
                            final boolean perLanguage) {
            this(id, displayName, description, areas, perLanguage, false, null, null);
        }

        /**
         * Validates the components and copies the areas.
         *
         * @throws NullPointerException if {@code id}, {@code displayName} or {@code areas} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ActivityInfo {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(displayName, "displayName");
            areas = List.copyOf(Objects.requireNonNull(areas, "areas"));
        }
    }

    /**
     * A kind of open work in documents of one type.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param id         the id of the queue, unique within the document type
     * @param name       what the open work is called
     * @param state      the state of the open items, which gives the queue its color and urgency
     * @param activities the ids of the module's activities the queue serves; empty if it serves everybody
     * @param exclusive  whether only a person who chose one of the activities sees the queue
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "WorkQueueInfo", description = "A kind of open work in documents of one type, named in the words "
            + "of the people who do it, such as Unplaced spawn points. Document summaries count it in work[].")
    public record QueueInfo(
            @Schema(description = "The id of the queue, unique within the document type; work counts and view "
                    + "intents name it.", example = "unplaced-spawns")
            @NotNull String id,
            @Schema(description = "What the open work is called, to show with its count, for example \"2 Unplaced "
                    + "spawn points\".")
            @NotNull Localized name,
            @Schema(description = "The state of the open items, for the queue's color and urgency: PROBLEM before "
                    + "ATTENTION before MISSING before IN_PROGRESS. More states may follow; show an unknown state "
                    + "like ATTENTION.", example = "PROBLEM")
            @NotNull ProgressState state,
            @ArraySchema(arraySchema = @Schema(description = "The ids of the module's activities the queue serves; "
                    + "a person who chose one of them sees the queue first. Empty if it serves everybody."))
            @NotNull @Unmodifiable List<String> activities,
            @Schema(description = "Whether only a person who chose one of the activities sees the queue: nobody "
                    + "else is shown it, not even under other work, and the explorer's marks leave it out for them. "
                    + "Absent when false.", example = "true")
            @JsonInclude(JsonInclude.Include.NON_DEFAULT)
            boolean exclusive) {

        /**
         * Validates the components and copies the activities.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public QueueInfo {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(state, "state");
            activities = List.copyOf(Objects.requireNonNull(activities, "activities"));
        }
    }

    /**
     * A short text with its translations.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param text         the text in the module's own language, shown when no translation fits
     * @param translations the text in other languages by BCP 47 language tag, sorted by tag
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "LocalizedText", description = "A short text written by a module, with its translations. Show the "
            + "translation for the user's interface language, trying the tag with its last subtags removed (de-AT, "
            + "then de), and text if none fits.")
    public record Localized(
            @Schema(description = "The text in the module's own language.", example = "Translation table")
            @NotNull String text,
            @Schema(description = "The text in other languages by BCP 47 language tag.",
                    example = "{\"de\": \"Übersetzungstabelle\"}")
            @NotNull @Unmodifiable Map<String, String> translations) {

        /**
         * Validates the components and copies the translations.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Localized {
            Objects.requireNonNull(text, "text");
            translations = Collections.unmodifiableSortedMap(new TreeMap<>(Objects.requireNonNull(translations,
                    "translations")));
        }
    }

    /**
     * The browser UI of a module, as the shell loads it.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param entry       the absolute URL path of the entry module
     * @param styles      the absolute URL paths of the stylesheets, in order
     * @param sdk         the SDK version the bundle was built with
     * @param development whether the bundle is served from a local folder in development mode
     * @param documents   the data version each document type's views were written for, by type name, sorted
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ModuleUi", description = "The browser UI of a module: what the shell loads, and what the bundle "
            + "was built for.")
    public record Ui(
            @Schema(description = "The absolute URL path of the entry module, whose default export is the module's "
                    + "UI definition. Its path segment after the module id is the UI's stamp: the module version "
                    + "and a fingerprint of the UI's files, or dev-<millis> in development mode, so every changed "
                    + "build has new URLs. Clients use the URL as given and never build it themselves.",
                    example = "/modules/acme.quests/0.1.0-5d1c9e07/entry-3f2a1b9c.js")
            @NotNull String entry,
            @ArraySchema(arraySchema = @Schema(description = "The absolute URL paths of the stylesheets, to insert "
                    + "in this order before the entry is imported."))
            @NotNull @Unmodifiable List<String> styles,
            @Schema(description = "The version of @parison/module-sdk the bundle was built with.", example = "0.1.0")
            @NotNull String sdk,
            @Schema(description = "Whether the bundle is served from a local folder in development mode; while any "
                    + "module's is, the shell shows every user a banner.", example = "false")
            boolean development,
            @Schema(description = "The data version each document type's views were written for, by type name. "
                    + "The shell shows a document of another data version as data instead of mounting a view.",
                    example = "{\"table\": 1}")
            @NotNull @Unmodifiable Map<String, Integer> documents) {

        /**
         * Validates the components and copies the collections.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Ui {
            Objects.requireNonNull(entry, "entry");
            styles = List.copyOf(Objects.requireNonNull(styles, "styles"));
            Objects.requireNonNull(sdk, "sdk");
            final SortedMap<String, Integer> sorted = new TreeMap<>(Objects.requireNonNull(documents, "documents"));
            documents = Collections.unmodifiableSortedMap(sorted);
        }
    }

    /**
     * Describes one document type of a module.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name        the name of the document type within the module
     * @param dataVersion the current data version
     * @param formats     the names of the export formats
     * @param displayName the name users see for the type, or {@code null} if the module declares none
     * @param description the one-line description of the type, or {@code null} if the module declares none
     * @param formatDetails the name and description of each export format, in the order of {@code formats}
     * @param queues      the kinds of open work in documents of the type, in the module's order; empty if the type has
     *                    no work
     * @param contributedFormats the formats other installed modules contribute to the type, in load order
     * @param icon        the Lucide name of the type's own icon, or {@code null} if the type shows its module's icon
     * @param onePerProject whether a project holds at most one document of the type; the server creates that one
     *                    itself and refuses a second
     * @param namedAfterModules whether other modules make documents of the type and name them after themselves
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A document type of a module.")
    public record DocumentInfo(
            @Schema(description = "The name within the module.", example = "table")
            @NotNull String name,
            @Schema(description = "The current data version of stored documents.", example = "1")
            int dataVersion,
            @ArraySchema(arraySchema = @Schema(description = "The names of the export formats."))
            @NotNull @Unmodifiable List<String> formats,
            @Schema(description = "The name people know the document type by, for example Translation table. Absent "
                    + "if the module declares none; then show the name of the type, humanized.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_EMPTY)
            @Nullable Localized displayName,
            @Schema(description = "A one-line description of what the document type holds. Left out if the module "
                    + "declares none.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_EMPTY)
            @Nullable Localized description,
            @ArraySchema(arraySchema = @Schema(description = "The human name and description of each export format, "
                    + "in the order of formats. Empty unless a format of the type declares a description or a "
                    + "translation; show the format names then. Left out when empty."))
            @JsonInclude(JsonInclude.Include.NON_EMPTY)
            @NotNull @Unmodifiable List<FormatInfo> formatDetails,
            @ArraySchema(arraySchema = @Schema(description = "The kinds of open work in documents of the type, in "
                    + "the module's order; document summaries count them in work[]. A type that reports progress "
                    + "but names no queue gets the generic queues missing, in-progress, attention and problem, "
                    + "counted from its progress breakdowns. Left out when the type has no work."))
            @JsonInclude(JsonInclude.Include.NON_EMPTY)
            @NotNull @Unmodifiable List<QueueInfo> queues,
            @ArraySchema(arraySchema = @Schema(description = "The formats other installed modules contribute to the "
                    + "type, in load order, each with the module that contributes it, then those they contribute for "
                    + "the type's export views, which write the same documents and only export. A project offers one "
                    + "while it uses that module. Left out when there are none."))
            @JsonInclude(JsonInclude.Include.NON_EMPTY)
            @NotNull @Unmodifiable List<ContributedFormatInfo> contributedFormats,
            @Schema(description = "The Lucide name of the type's own icon, shown for its documents in place of the "
                    + "module's icon, for example grid-3x3. Absent if the type declares none; then show the module's "
                    + "icon.", nullable = true, example = "grid-3x3")
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable String icon,
            @Schema(description = "Whether a project holds at most one document of the type. The server creates "
                    + "that document itself when the project's documents are listed and refuses a second with the "
                    + "problem one-per-project, also while the first is in the trash. A client offers to open the "
                    + "existing document instead of creating one. Left out when false.")
            @JsonInclude(JsonInclude.Include.NON_DEFAULT)
            boolean onePerProject,
            @Schema(description = "Whether other modules make documents of the type for themselves and name them "
                    + "after themselves, such as the table of a module's texts. Show a document of the type whose "
                    + "name equals the displayName of a module by that module's name in the user's interface "
                    + "language, and any other by its own name. Left out when false.")
            @JsonInclude(JsonInclude.Include.NON_DEFAULT)
            boolean namedAfterModules) {

        /**
         * Creates a description of a document type that a project may hold any number of.
         *
         * @param name               the name of the document type within the module
         * @param dataVersion        the current data version
         * @param formats            the names of the export formats
         * @param displayName        the name users see for the type, or {@code null}
         * @param description        the one-line description of the type, or {@code null}
         * @param formatDetails      the name and description of each export format
         * @param queues             the kinds of open work in documents of the type
         * @param contributedFormats the formats other installed modules contribute to the type
         * @param icon               the Lucide name of the type's own icon, or {@code null}
         * @throws NullPointerException if {@code name}, {@code formats}, {@code formatDetails}, {@code queues} or
         *                              {@code contributedFormats} is {@code null}
         */
        public DocumentInfo(@NotNull final String name,
                            final int dataVersion,
                            @NotNull final List<String> formats,
                            @Nullable final Localized displayName,
                            @Nullable final Localized description,
                            @NotNull final List<FormatInfo> formatDetails,
                            @NotNull final List<QueueInfo> queues,
                            @NotNull final List<ContributedFormatInfo> contributedFormats,
                            @Nullable final String icon) {
            this(name, dataVersion, formats, displayName, description, formatDetails, queues, contributedFormats,
                    icon, false, false);
        }

        /**
         * Creates a description of a document type that shows its module's icon.
         *
         * @param name               the name of the document type within the module
         * @param dataVersion        the current data version
         * @param formats            the names of the export formats
         * @param displayName        the name users see for the type, or {@code null}
         * @param description        the one-line description of the type, or {@code null}
         * @param formatDetails      the name and description of each export format
         * @param queues             the kinds of open work in documents of the type
         * @param contributedFormats the formats other installed modules contribute to the type
         * @throws NullPointerException if {@code name}, {@code formats}, {@code formatDetails}, {@code queues} or
         *                              {@code contributedFormats} is {@code null}
         */
        public DocumentInfo(@NotNull final String name,
                            final int dataVersion,
                            @NotNull final List<String> formats,
                            @Nullable final Localized displayName,
                            @Nullable final Localized description,
                            @NotNull final List<FormatInfo> formatDetails,
                            @NotNull final List<QueueInfo> queues,
                            @NotNull final List<ContributedFormatInfo> contributedFormats) {
            this(name, dataVersion, formats, displayName, description, formatDetails, queues, contributedFormats,
                    null);
        }

        /**
         * Creates a description of a document type to which no module contributes formats.
         *
         * @param name          the name of the document type within the module
         * @param dataVersion   the current data version
         * @param formats       the names of the export formats
         * @param displayName   the name users see for the type, or {@code null}
         * @param description   the one-line description of the type, or {@code null}
         * @param formatDetails the name and description of each export format
         * @param queues        the kinds of open work in documents of the type
         * @throws NullPointerException if {@code name}, {@code formats}, {@code formatDetails} or {@code queues} is
         *                              {@code null}
         */
        public DocumentInfo(@NotNull final String name,
                            final int dataVersion,
                            @NotNull final List<String> formats,
                            @Nullable final Localized displayName,
                            @Nullable final Localized description,
                            @NotNull final List<FormatInfo> formatDetails,
                            @NotNull final List<QueueInfo> queues) {
            this(name, dataVersion, formats, displayName, description, formatDetails, queues, List.of());
        }

        /**
         * Creates a description of a document type without work queues.
         *
         * @param name          the name of the document type within the module
         * @param dataVersion   the current data version
         * @param formats       the names of the export formats
         * @param displayName   the name users see for the type, or {@code null}
         * @param description   the one-line description of the type, or {@code null}
         * @param formatDetails the name and description of each export format
         * @throws NullPointerException if {@code name}, {@code formats} or {@code formatDetails} is {@code null}
         */
        public DocumentInfo(@NotNull final String name,
                            final int dataVersion,
                            @NotNull final List<String> formats,
                            @Nullable final Localized displayName,
                            @Nullable final Localized description,
                            @NotNull final List<FormatInfo> formatDetails) {
            this(name, dataVersion, formats, displayName, description, formatDetails, List.of(), List.of());
        }

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if {@code name}, {@code formats}, {@code formatDetails}, {@code queues} or
         *                              {@code contributedFormats} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DocumentInfo {
            Objects.requireNonNull(name, "name");
            formats = List.copyOf(Objects.requireNonNull(formats, "formats"));
            formatDetails = List.copyOf(Objects.requireNonNull(formatDetails, "formatDetails"));
            queues = List.copyOf(Objects.requireNonNull(queues, "queues"));
            contributedFormats = List.copyOf(Objects.requireNonNull(contributedFormats, "contributedFormats"));
        }
    }

    /**
     * How people see one export format of a document type.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name        the name of the format, as listed in {@code formats}
     * @param displayName the name users see
     * @param description the one-line description, or {@code null} if the format has none
     * @param extension   the extension of the one file the format writes, with its dot, or {@code null} if it writes
     *                    a folder, several files or something the module did not declare
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FormatInfo", description = "The human name and description of an export format.")
    public record FormatInfo(
            @Schema(description = "The name of the format, the key export settings use.", example = "csv")
            @NotNull String name,
            @Schema(description = "The name people choose the format by, for example CSV (one table).")
            @NotNull Localized displayName,
            @Schema(description = "A one-line description of what the format is for. Absent if there is none.",
                    nullable = true)
            @Nullable Localized description,
            @Schema(description = "The extension of the one file the format writes, with its dot, for example .md. "
                    + "Absent when the format writes a folder or several files.", example = ".md", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable String extension) {

        /**
         * Creates a format without an extension.
         *
         * @param name        the name of the format
         * @param displayName the name users see
         * @param description the one-line description, or {@code null}
         */
        public FormatInfo(@NotNull final String name, @NotNull final Localized displayName,
                          @Nullable final Localized description) {
            this(name, displayName, description, null);
        }

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code name} or {@code displayName} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FormatInfo {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(displayName, "displayName");
        }
    }

    /**
     * An export format another module contributes to a document type.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name        the name of the format, the key export settings use
     * @param contributor the id of the module that contributes it
     * @param displayName the name users see
     * @param description the one-line description, or {@code null} if the format has none
     * @param extension   the extension of the one file the format writes, with its dot, or {@code null} if it writes
     *                    a folder or several files
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ContributedFormatInfo", description = "An export format another module contributes to a document "
            + "type.")
    public record ContributedFormatInfo(
            @Schema(description = "The name of the format, the key export settings use.", example = "glazz-world")
            @NotNull String name,
            @Schema(description = "The id of the module that contributes it.", example = "glazz.engine")
            @NotNull String contributor,
            @Schema(description = "The name people choose the format by.")
            @NotNull Localized displayName,
            @Schema(description = "A one-line description of what the format is for. Absent if there is none.",
                    nullable = true)
            @Nullable Localized description,
            @Schema(description = "The extension of the one file the format writes, with its dot, for example .md. "
                    + "Absent when the format writes a folder or several files.", example = ".md", nullable = true)
            @Nullable String extension) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code description} and {@code extension} is
         *                              {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ContributedFormatInfo {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(contributor, "contributor");
            Objects.requireNonNull(displayName, "displayName");
        }
    }
}
