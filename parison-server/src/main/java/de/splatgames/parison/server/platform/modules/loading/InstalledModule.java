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

package de.splatgames.parison.server.platform.modules.loading;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.media.Clip;
import de.splatgames.parison.module.api.media.ClipDefinition;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.module.api.media.Screenshot;
import de.splatgames.parison.module.api.media.ScreenshotDefinition;
import de.splatgames.parison.module.api.template.FolderTemplateCheck;
import de.splatgames.parison.server.platform.modules.ui.UiBundle;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One module jar found in the modules directory, with the outcome of loading it.
 *
 * <p>An {@link State#ACTIVE active} module has its manifest and its checked definition and no problems; it has its
 * browser UI if the manifest declares one. A {@link State#FAILED failed} module has at least one problem; its manifest
 * is present when it could be read, its definition and UI never. Warnings name what may go wrong although the module
 * runs, such as a UI built with another Tailwind CSS minor than the shell's, or an integration with another module
 * that failed while the module itself loaded.
 *
 * <p>Instances are immutable and thread-safe as far as the module's definition is.
 *
 * @param file       the file name of the jar in the modules directory
 * @param state      whether the module is in use
 * @param manifest   the manifest, or {@code null} if it could not be read
 * @param definition the checked definition of an active module, {@code null} for a failed one
 * @param problems   why the module failed, one sentence each; empty for an active module
 * @param warnings   what may go wrong although the module loaded, one sentence each
 * @param ui         the browser UI of an active module, or {@code null} if it has none or failed
 * @param provenance the jar's hash and modification time, or {@code null} if the file could not be read
 * @param integrations how each integration the module declares ended, in declaration order; empty for a failed
 *                   module
 * @param icon       the module's own checked SVG icon, or {@code null} if its jar has none or it failed
 * @param illustrations the checked illustrations of an active module by name, in declaration order; empty for a
 *                   failed module
 * @param screenshots the checked screenshot files of an active module by screenshot name, each with its variants in
 *                   the order of {@link ScreenshotDefinition#variants()}; empty
 *                   for a failed module. A screenshot whose files failed the check is missing here and named among
 *                   the warnings.
 * @param folderTemplates the checked folder templates of an active module by name, in declaration order, each with
 *                   its template or its problems; empty for a failed module. A template with problems is named among
 *                   the warnings as well.
 * @param clips      the checked clip files of an active module by clip name, each with its variants in the order of
 *                   {@link ClipDefinition#variants()}; empty for a failed module. A
 *                   clip whose files failed the check is missing here and named among the warnings.
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleScanner
 */
public record InstalledModule(@NotNull String file,
                              @NotNull State state,
                              @Nullable ModuleManifest manifest,
                              @Nullable ModuleDefinition definition,
                              @NotNull @Unmodifiable List<String> problems,
                              @NotNull @Unmodifiable List<String> warnings,
                              @Nullable UiBundle ui,
                              @Nullable Provenance provenance,
                              @NotNull @Unmodifiable List<Integration> integrations,
                              @Nullable ModuleIcon icon,
                              @NotNull @Unmodifiable Map<String, Illustration> illustrations,
                              @NotNull @Unmodifiable Map<String, List<Screenshot>> screenshots,
                              @NotNull @Unmodifiable Map<String, FolderTemplateCheck> folderTemplates,
                              @NotNull @Unmodifiable Map<String, List<Clip>> clips) {

    /**
     * Validates that state, definition, UI and problems agree, and copies the lists.
     *
     * @throws NullPointerException if {@code file}, {@code state}, {@code problems} or {@code warnings} is
     *                              {@code null}
     * @throws IllegalArgumentException if an active module lacks its manifest or definition or has problems, or a
     *                                  failed module has a definition, a UI, integrations, an icon,
     *                                  illustrations, screenshots, folder templates or no problems
     */
    @SuppressWarnings("RequireJavadocComplete")
    public InstalledModule {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(state, "state");
        problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
        warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings"));
        integrations = List.copyOf(Objects.requireNonNull(integrations, "integrations"));
        illustrations = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(illustrations,
                "illustrations")));
        final Map<String, List<Screenshot>> shots = new LinkedHashMap<>();
        Objects.requireNonNull(screenshots, "screenshots").forEach((name, files) -> shots.put(name,
                List.copyOf(files)));
        screenshots = Collections.unmodifiableMap(shots);
        folderTemplates = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(folderTemplates,
                "folderTemplates")));
        final Map<String, List<Clip>> films = new LinkedHashMap<>();
        Objects.requireNonNull(clips, "clips").forEach((name, files) -> films.put(name, List.copyOf(files)));
        clips = Collections.unmodifiableMap(films);
        if (state == State.ACTIVE && (manifest == null || definition == null || !problems.isEmpty())) {
            throw new IllegalArgumentException("An active module needs its manifest and definition and no problems");
        }
        if (state == State.FAILED && (definition != null || ui != null || problems.isEmpty()
                || !integrations.isEmpty() || icon != null || !illustrations.isEmpty() || !screenshots.isEmpty()
                || !folderTemplates.isEmpty() || !clips.isEmpty())) {
            throw new IllegalArgumentException("A failed module has problems and neither a definition, a UI, "
                    + "integrations, an icon, illustrations, screenshots, folder templates nor clips");
        }
    }

    /**
     * Returns a copy of an active module with the outcome of its integrations and their warnings added.
     *
     * @param integrated the definition with the payload types the contributions brought along
     * @param outcomes   how each integration ended, in declaration order
     * @param added      the warnings to add after the existing ones
     * @return the copy
     */
    @NotNull
    InstalledModule withIntegrations(@NotNull final ModuleDefinition integrated,
                                     @NotNull final List<Integration> outcomes,
                                     @NotNull final List<String> added) {
        final List<String> all = new ArrayList<>(this.warnings);
        all.addAll(added);
        return new InstalledModule(this.file, this.state, this.manifest, integrated, this.problems, all, this.ui,
                this.provenance, outcomes, this.icon, this.illustrations, this.screenshots, this.folderTemplates,
                this.clips);
    }

    /**
     * Returns an active module.
     *
     * @param file       the jar file name
     * @param manifest   the manifest
     * @param definition the checked definition
     * @param warnings   what may go wrong although the module loaded
     * @param ui         the browser UI, or {@code null} if the module has none
     * @param provenance the jar's hash and modification time, or {@code null}
     * @return the module, without an icon of its own
     */
    @NotNull
    static InstalledModule active(@NotNull final String file,
                                  @NotNull final ModuleManifest manifest,
                                  @NotNull final ModuleDefinition definition,
                                  @NotNull final List<String> warnings,
                                  @Nullable final UiBundle ui,
                                  @Nullable final Provenance provenance) {
        return active(file, manifest, definition, warnings, ui, provenance, null, Map.of(), Map.of());
    }

    /**
     * Returns an active module with its own icon, its illustrations and its screenshots.
     *
     * @param file       the jar file name
     * @param manifest   the manifest
     * @param definition the checked definition
     * @param warnings   what may go wrong although the module loaded
     * @param ui         the browser UI, or {@code null} if the module has none
     * @param provenance the jar's hash and modification time, or {@code null}
     * @param icon       the checked icon, or {@code null} if the jar has none
     * @param illustrations the checked illustrations by name, in declaration order
     * @param screenshots the checked screenshot files by name, in declaration order
     * @return the module
     */
    @NotNull
    static InstalledModule active(@NotNull final String file,
                                  @NotNull final ModuleManifest manifest,
                                  @NotNull final ModuleDefinition definition,
                                  @NotNull final List<String> warnings,
                                  @Nullable final UiBundle ui,
                                  @Nullable final Provenance provenance,
                                  @Nullable final ModuleIcon icon,
                                  @NotNull final Map<String, Illustration> illustrations,
                                  @NotNull final Map<String, List<Screenshot>> screenshots) {
        return active(file, manifest, definition, warnings, ui, provenance, icon, illustrations, screenshots,
                Map.of());
    }

    /**
     * Returns an active module with its own icon, its illustrations, its screenshots and its folder templates.
     *
     * @param file       the jar file name
     * @param manifest   the manifest
     * @param definition the checked definition
     * @param warnings   what may go wrong although the module loaded
     * @param ui         the browser UI, or {@code null} if the module has none
     * @param provenance the jar's hash and modification time, or {@code null}
     * @param icon       the checked icon, or {@code null} if the jar has none
     * @param illustrations the checked illustrations by name, in declaration order
     * @param screenshots the checked screenshot files by name, in declaration order
     * @param folderTemplates the checked folder templates by name, in declaration order
     * @return the module
     */
    @NotNull
    static InstalledModule active(@NotNull final String file,
                                  @NotNull final ModuleManifest manifest,
                                  @NotNull final ModuleDefinition definition,
                                  @NotNull final List<String> warnings,
                                  @Nullable final UiBundle ui,
                                  @Nullable final Provenance provenance,
                                  @Nullable final ModuleIcon icon,
                                  @NotNull final Map<String, Illustration> illustrations,
                                  @NotNull final Map<String, List<Screenshot>> screenshots,
                                  @NotNull final Map<String, FolderTemplateCheck> folderTemplates) {
        return active(file, manifest, definition, warnings, ui, provenance, icon, illustrations, screenshots,
                folderTemplates, Map.of());
    }

    /**
     * Returns an active module with its own icon, its illustrations, its screenshots, its folder templates and its
     * clips.
     *
     * @param file       the jar file name
     * @param manifest   the manifest
     * @param definition the checked definition
     * @param warnings   what may go wrong although the module loaded
     * @param ui         the browser UI, or {@code null} if the module has none
     * @param provenance the jar's hash and modification time, or {@code null}
     * @param icon       the checked icon, or {@code null} if the jar has none
     * @param illustrations the checked illustrations by name, in declaration order
     * @param screenshots the checked screenshot files by name, in declaration order
     * @param folderTemplates the checked folder templates by name, in declaration order
     * @param clips      the checked clip files by name, in declaration order
     * @return the module
     */
    @NotNull
    static InstalledModule active(@NotNull final String file,
                                  @NotNull final ModuleManifest manifest,
                                  @NotNull final ModuleDefinition definition,
                                  @NotNull final List<String> warnings,
                                  @Nullable final UiBundle ui,
                                  @Nullable final Provenance provenance,
                                  @Nullable final ModuleIcon icon,
                                  @NotNull final Map<String, Illustration> illustrations,
                                  @NotNull final Map<String, List<Screenshot>> screenshots,
                                  @NotNull final Map<String, FolderTemplateCheck> folderTemplates,
                                  @NotNull final Map<String, List<Clip>> clips) {
        return new InstalledModule(file, State.ACTIVE, manifest, definition, List.of(), warnings, ui, provenance,
                List.of(), icon, illustrations, screenshots, folderTemplates, clips);
    }

    /**
     * Returns a failed module.
     *
     * @param file       the jar file name
     * @param manifest   the manifest, or {@code null} if it could not be read
     * @param problems   the problems; not empty
     * @param provenance the jar's hash and modification time, or {@code null}
     * @return the module
     */
    @NotNull
    static InstalledModule failed(@NotNull final String file,
                                  @Nullable final ModuleManifest manifest,
                                  @NotNull final List<String> problems,
                                  @Nullable final Provenance provenance) {
        return new InstalledModule(file, State.FAILED, manifest, null, problems, List.of(), null, provenance,
                List.of(), null, Map.of(), Map.of(), Map.of(), Map.of());
    }

    /**
     * Whether a module is in use.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum State {

        /**
         * The module is loaded and its declaration is valid; projects can use it.
         */
        ACTIVE,

        /**
         * The module could not be loaded, or is disabled; the problems say why.
         */
        FAILED
    }

    /**
     * How one integration of an active module with another module ended at start-up.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param target        the module the integration talks to
     * @param state         whether it runs
     * @param reason        why it does not run or what went wrong, one sentence; empty for an integration that runs
     *                      with every contribution accepted
     * @param contributions how many of its contributions were accepted
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Integration(@NotNull ModuleId target,
                              @NotNull IntegrationState state,
                              @NotNull Optional<String> reason,
                              int contributions) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code contributions} is negative, or a failed or inactive integration
         *                                  has contributions
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Integration {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(reason, "reason");
            if (contributions < 0 || (state != IntegrationState.ACTIVE && contributions > 0)) {
                throw new IllegalArgumentException("Only an active integration has contributions, at least 0");
            }
        }
    }

    /**
     * Whether an integration runs.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum IntegrationState {

        /**
         * The target loaded and the integration ran; its accepted contributions are in use.
         */
        ACTIVE,

        /**
         * The target is not installed, failed, or is installed in a version outside the declared range; the
         * integration was never created. This is normal for an optional dependency.
         */
        INACTIVE,

        /**
         * The integration's supplier or {@code define} threw; none of its contributions are in use, and the module
         * itself stays loaded.
         */
        FAILED
    }

    /**
     * Where a module jar came from, as far as the server can tell: which build it is and when it was put in place.
     *
     * <p>The hash identifies the build; it is no protection against anyone who can replace the jar.
     *
     * @param sha256      the SHA-256 hash of the jar file in lower-case hexadecimal
     * @param installedAt when the jar file was last modified, which is when it was copied into the modules directory
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Provenance(@NotNull String sha256, @NotNull Instant installedAt) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Provenance {
            Objects.requireNonNull(sha256, "sha256");
            Objects.requireNonNull(installedAt, "installedAt");
        }
    }
}
