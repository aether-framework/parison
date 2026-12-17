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

package de.splatgames.parison.server.platform.releases.service;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleApi;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.media.Clip;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.module.api.media.IllustrationDefinition;
import de.splatgames.parison.module.api.media.Screenshot;
import de.splatgames.parison.module.api.release.ReleaseNotes;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Component;

/**
 * Every owner of releases the server runs: Parison itself first, then each active module in id order.
 *
 * <p>Parison's own release notes are declared by the {@link ShellReleases} bean and checked when the server starts,
 * by the rules a module's are checked by when it loads; its pictures are read from the server's class path and
 * checked like a module's files. A broken picture or release of Parison is left out with a warning in the log, as a
 * module's is, so the server always starts. Modules contribute what the scan checked: their release notes, their
 * illustrations and their screenshot files.
 *
 * <p>The list is built once, since modules load only at start; the component is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseOwner
 */
@Component
public class ReleaseOwners {

    /**
     * The languages Parison's interface speaks besides English, in which its own texts are expected.
     */
    static final List<String> SHELL_LANGUAGES = List.of("de", "ja");

    /**
     * Logs what is left out of Parison's own release notes.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ReleaseOwners.class);

    /**
     * The owners, Parison first, then the active modules by id.
     */
    @NotNull
    private final List<ReleaseOwner> owners;

    /**
     * Creates the list of owners.
     *
     * @param registry the installed modules
     * @param shell    declares Parison's own releases
     * @param build    the server's build information, whose version is Parison's; absent in a build without it
     * @throws NullPointerException if an argument is {@code null}
     */
    public ReleaseOwners(@NotNull final ModuleRegistry registry,
                         @NotNull final ShellReleases shell,
                         @NotNull final ObjectProvider<BuildProperties> build) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(shell, "shell");
        final List<ReleaseOwner> all = new ArrayList<>();
        all.add(shell(shell, version(build.getIfAvailable()), ReleaseOwners.class.getClassLoader()));
        registry.active().stream().map(ReleaseOwners::module).sorted(Comparator.comparing(ReleaseOwner::id))
                .forEach(all::add);
        this.owners = List.copyOf(all);
    }

    /**
     * Returns every owner.
     *
     * @return Parison first, then the active modules by id
     */
    @NotNull
    @Unmodifiable
    public List<ReleaseOwner> all() {
        return this.owners;
    }

    /**
     * Returns one owner.
     *
     * @param id {@value ReleaseOwner#SHELL} or a module id
     * @return the owner, or empty if no active module or Parison has that id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<ReleaseOwner> find(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.owners.stream().filter(owner -> owner.id().equals(id)).findFirst();
    }

    /**
     * Returns Parison itself.
     *
     * @return the owner {@value ReleaseOwner#SHELL}
     */
    @NotNull
    public ReleaseOwner shell() {
        return this.owners.getFirst();
    }

    /**
     * Returns Parison's version.
     *
     * @param build the build information, or {@code null}
     * @return the build's version when it is a semantic version, otherwise the module API's, which a build of
     *         Parison shares
     */
    @NotNull
    static SemanticVersion version(@Nullable final BuildProperties build) {
        final String text = build == null ? null : build.getVersion();
        if (text != null) {
            try {
                return SemanticVersion.parse(text);
            } catch (final IllegalArgumentException exception) {
                LOG.debug("The build version {} is no semantic version; using the module API's", text, exception);
            }
        }
        return ModuleApi.version();
    }

    /**
     * Builds Parison itself as an owner, with its pictures read from a class loader.
     *
     * @param declaration declares the releases
     * @param version     Parison's version
     * @param loader      the class loader with the picture files
     * @return the owner
     */
    @NotNull
    static ReleaseOwner shell(@NotNull final ShellReleases declaration,
                              @NotNull final SemanticVersion version,
                              @NotNull final ClassLoader loader) {
        final ReleaseNotes notes = notes(declaration, version);
        notes.warnings().forEach(warning -> LOG.warn("Parison: {}", warning));
        notes.untranslated().forEach(note -> LOG.info("Parison: {}", note));
        final Map<String, Illustration> illustrations = new LinkedHashMap<>();
        for (final IllustrationDefinition illustration : notes.illustrations()) {
            final byte[] bytes = read(loader, illustration.entry(), Illustration.MAX_BYTES + 1);
            if (bytes == null) {
                LOG.warn("Parison: the illustration {} has no file {}", illustration.name(), illustration.entry());
                continue;
            }
            try {
                illustrations.put(illustration.name(), Illustration.check(illustration, bytes));
            } catch (final IllegalArgumentException exception) {
                LOG.warn("Parison: {}", exception.getMessage());
            }
        }
        final Screenshot.Files screenshots = Screenshot.checkFiles(notes.screenshots(), entry -> read(loader, entry,
                Screenshot.MAX_BYTES + 1));
        screenshots.problems().forEach(problem -> LOG.warn("Parison: {}", problem));
        final Clip.Files clips = Clip.checkFiles(notes.clips(), entry -> read(loader, entry, Clip.MAX_BYTES + 1));
        clips.problems().forEach(problem -> LOG.warn("Parison: {}", problem));
        return ReleaseOwner.of(ReleaseOwner.SHELL, LocalizedText.of("Parison"), version, notes, illustrations,
                screenshots.checked(), clips.checked(), Map.of(), Map.of());
    }

    /**
     * Runs the declaration of Parison's release notes.
     *
     * @param declaration declares the releases
     * @param version     Parison's version
     * @return the checked notes; empty ones if an illustration of the declaration breaks a rule
     */
    @NotNull
    private static ReleaseNotes notes(@NotNull final ShellReleases declaration,
                                      @NotNull final SemanticVersion version) {
        try {
            return ReleaseNotes.declare(version.toString(), SHELL_LANGUAGES, declaration::declare);
        } catch (final IllegalArgumentException exception) {
            LOG.warn("Parison's own release notes are left out: {}", exception.getMessage());
            return ReleaseNotes.declare(version.toString(), SHELL_LANGUAGES, spec -> {
            });
        }
    }

    /**
     * Builds an active module as an owner.
     *
     * @param module the module
     * @return the owner
     */
    @NotNull
    static ReleaseOwner module(@NotNull final InstalledModule module) {
        final ModuleManifest manifest = Objects.requireNonNull(module.manifest(), "manifest");
        final ModuleDefinition definition = Objects.requireNonNull(module.definition(), "definition");
        final Map<String, Set<String>> activities = new LinkedHashMap<>();
        for (final ActivityDefinition activity : definition.activities()) {
            final Set<String> areas = new LinkedHashSet<>();
            activity.areas().stream().map(DocumentType::name).forEach(areas::add);
            activities.put(activity.id(), areas);
        }
        final Map<String, Integer> dataVersions = new LinkedHashMap<>();
        manifest.documents().forEach(document -> dataVersions.put(document.name(), document.dataVersion()));
        return ReleaseOwner.of(manifest.id().value(), definition.localizedDisplayName(), manifest.version(),
                definition.releaseNotes(), module.illustrations(), module.screenshots(), module.clips(), activities,
                dataVersions);
    }

    /**
     * Reads a resource, at most a number of bytes.
     *
     * @param loader the class loader
     * @param name   the resource name
     * @param limit  the most bytes to read
     * @return the bytes, or {@code null} if there is no such resource
     * @throws UncheckedIOException if the resource cannot be read
     */
    @Nullable
    private static byte[] read(@NotNull final ClassLoader loader, @NotNull final String name, final int limit) {
        try (InputStream in = loader.getResourceAsStream(name)) {
            return in == null ? null : in.readNBytes(limit);
        } catch (final IOException exception) {
            throw new UncheckedIOException("Reading " + name + " failed", exception);
        }
    }
}
