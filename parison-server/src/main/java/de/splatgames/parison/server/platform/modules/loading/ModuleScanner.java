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

import de.splatgames.parison.module.api.ModuleApi;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleDependency;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.IntegrationDefinition;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.view.ContributedViewFormat;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.media.Clip;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.module.api.media.Screenshot;
import de.splatgames.parison.module.api.template.FolderTemplateCheck;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.server.platform.modules.ui.ShellManifest;
import de.splatgames.parison.server.platform.modules.ui.UiBundle;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Finds the module jars of a directory, decides which of them can run, and loads those.
 *
 * <p>A module that cannot run never stops the server: it is listed as failed with every reason, and the other modules
 * load without it. The scan works in phases, each on the modules that passed the one before:
 * <ol>
 *   <li><b>Read:</b> every {@code *.jar} file directly in the directory, in file-name order. A jar needs a valid
 *       manifest, must not contain classes of a {@linkplain SharedPackages shared package}, must accept this server's
 *       module API version with its host range, must have a module id no earlier jar has, and must not be disabled.
 *       If the manifest declares a browser UI, the UI's files are read into memory and must pass the checks of
 *       {@link UiBundle}: exactly the declared files with their hashes, known file types, no bundled React, and
 *       versions the shell can run.</li>
 *   <li><b>APIs:</b> a jar must not contain classes of a package that another module lists among its API packages;
 *       a contributor depends on another module's API with {@code provided} scope instead of bundling it. Of two
 *       modules that list the same or overlapping API packages, the one without classes in the package it lists is
 *       refused, and only between equals the later one in file order.</li>
 *   <li><b>Dependencies:</b> every required dependency must be one of the remaining modules, in a matching version.
 *       A module that loses a dependency is removed, which may remove its dependents in turn, until nothing changes.
 *       An optional dependency that is missing or in another version removes nothing.</li>
 *   <li><b>Order:</b> modules are loaded after their dependencies, optional ones that are installed included; modules
 *       in a dependency cycle fail, also when the cycle runs through an optional dependency.</li>
 *   <li><b>Load:</b> PF4J creates the module's class loader, the scanner creates the entry point with its public
 *       no-argument constructor and checks the declaration with {@link ModuleDefinition#of(ParisonModule)}. The
 *       declaration must produce exactly the manifest in the jar, apart from the UI section, which the declaration
 *       does not know; otherwise the jar was built from other code and must be rebuilt. A module whose required
 *       dependency failed in this phase fails too. The class loader sees an optional dependency only when that module
 *       loaded in a matching version. The module's illustrations are checked against their files and refuse the
 *       module when one breaks a rule; its releases and screenshots never do: a release or a screenshot that breaks a
 *       rule is left out and named among the module's warnings, and so is a folder template with problems.</li>
 *   <li><b>Integrate:</b> after every module is defined, each integration whose target loaded in a matching version
 *       runs once, and its contributions are checked against the target's extension points and the contributor's
 *       payload types with {@link IntegrationDefinition#run(ModuleDefinition, ModulePresence)}. A refused contribution
 *       and a failed integration become warnings of the contributing module, which stays loaded; an integration
 *       whose target is absent never runs.</li>
 * </ol>
 * Exceptions thrown by module code during the load phase are reported as problems of that module, and so is every
 * exception of reading a jar, such as the {@link SecurityException} of a signed jar whose content was changed.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleRegistry
 */
public final class ModuleScanner {

    /**
     * Logs the outcome of every module.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ModuleScanner.class);

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ModuleScanner() {
    }

    /**
     * Scans a directory and loads its modules, without a shell manifest and with no module disabled.
     *
     * @param directory the modules directory; a missing directory means no modules
     * @return the registry with every jar and its outcome
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws IOException if the directory exists but cannot be listed
     * @see #scan(Path, ShellManifest, Set)
     */
    @NotNull
    public static ModuleRegistry scan(@NotNull final Path directory) throws IOException {
        return scan(directory, null, Set.of());
    }

    /**
     * Scans a directory and loads its modules.
     *
     * @param directory the modules directory; a missing directory means no modules
     * @param shell     the shell's manifest, against which module UIs are checked, or {@code null} if the server has
     *                  none; the version checks against the shell are then skipped and each UI gets a warning
     * @param disabled  the modules to keep installed but not load; each such jar is listed as failed with the reason
     * @return the registry with every jar and its outcome
     * @throws NullPointerException if {@code directory} or {@code disabled} is {@code null}
     * @throws IOException if the directory exists but cannot be listed
     */
    @NotNull
    public static ModuleRegistry scan(@NotNull final Path directory,
                                      @Nullable final ShellManifest shell,
                                      @NotNull final Set<ModuleId> disabled) throws IOException {
        Objects.requireNonNull(directory, "directory");
        final Set<ModuleId> off = Set.copyOf(Objects.requireNonNull(disabled, "disabled"));
        final ModulePluginManager pluginManager = new ModulePluginManager();
        final Map<String, InstalledModule> outcomes = new LinkedHashMap<>();
        final Map<ModuleId, Candidate> candidates = new LinkedHashMap<>();
        for (final Path jar : jars(directory)) {
            final String file = jar.getFileName().toString();
            outcomes.put(file, null);
            final Candidate candidate = read(jar, file, candidates, outcomes, shell, off);
            if (candidate != null) {
                candidates.put(candidate.manifest().id(), candidate);
            }
        }
        refuseBundledApis(candidates, outcomes);
        removeUnmetDependencies(candidates, outcomes);
        final List<Candidate> order = loadOrder(candidates, outcomes);
        for (final Candidate candidate : order) {
            outcomes.put(candidate.file(), load(candidate, pluginManager, outcomes));
        }
        final List<Contributed<?>> contributions = new ArrayList<>();
        final List<ContributedFormat<?>> formats = new ArrayList<>();
        final List<ContributedViewFormat<?>> viewFormats = new ArrayList<>();
        integrate(order, outcomes, contributions, formats, viewFormats);
        final List<InstalledModule> modules = outcomes.values().stream().map(Objects::requireNonNull).toList();
        for (final InstalledModule module : modules) {
            if (module.state() == InstalledModule.State.ACTIVE) {
                LOG.info("Module {} {} loaded from {}{}", Objects.requireNonNull(module.manifest()).id(),
                        module.manifest().version(), module.file(), module.ui() == null ? "" : " with its UI");
                for (final String warning : module.warnings()) {
                    LOG.warn("Module {}: {}", module.file(), warning);
                }
            } else {
                LOG.warn("Module {} failed: {}", module.file(), String.join(" ", module.problems()));
            }
        }
        for (final ModuleId id : off) {
            if (modules.stream().noneMatch(module -> module.manifest() != null && module.manifest().id().equals(id))) {
                LOG.warn("The disabled module {} is not installed", id);
            }
        }
        return new ModuleRegistry(modules, pluginManager, shell, contributions, formats, viewFormats);
    }

    /**
     * Lists the jar files directly in a directory.
     *
     * @param directory the directory
     * @return the jars in file-name order; empty if the directory does not exist
     * @throws IOException if the directory cannot be listed
     */
    @NotNull
    private static List<Path> jars(@NotNull final Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            LOG.info("No modules directory at {}; starting without modules", directory.toAbsolutePath());
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".jar"))
                    .sorted()
                    .toList();
        }
    }

    /**
     * Reads and checks one jar without loading its code.
     *
     * @param jar        the jar
     * @param file       the jar's file name
     * @param candidates the modules accepted so far, by id
     * @param outcomes   receives the failure, if any
     * @param shell      the shell's manifest, or {@code null}
     * @param disabled   the modules not to load
     * @return the candidate, or {@code null} if the jar failed
     */
    @Nullable
    private static Candidate read(@NotNull final Path jar,
                                  @NotNull final String file,
                                  @NotNull final Map<ModuleId, Candidate> candidates,
                                  @NotNull final Map<String, InstalledModule> outcomes,
                                  @Nullable final ShellManifest shell,
                                  @NotNull final Set<ModuleId> disabled) {
        final InstalledModule.Provenance provenance = provenance(jar);
        final ModuleManifest manifest;
        final Set<String> bundled;
        final Set<String> packages;
        try {
            manifest = ModuleJar.readManifest(jar);
            bundled = ModuleJar.bundledSharedPackages(jar);
            packages = ModuleJar.classPackages(jar);
        } catch (final IOException | RuntimeException exception) {
            outcomes.put(file, InstalledModule.failed(file, null, List.of("Cannot read the module: "
                    + exception.getMessage()), provenance));
            return null;
        }
        if (disabled.contains(manifest.id())) {
            outcomes.put(file, InstalledModule.failed(file, manifest, List.of("The module is disabled by the "
                    + "setting parison.modules.disabled; remove " + manifest.id() + " from it to load the module"),
                    provenance));
            return null;
        }
        final List<String> problems = new ArrayList<>();
        if (!bundled.isEmpty()) {
            problems.add("The jar contains classes of the shared packages " + String.join(", ", bundled.stream()
                    .map(prefix -> prefix.substring(0, prefix.length() - 1)).toList()) + ", which the server "
                    + "provides; mark these dependencies as provided in the module's build");
        }
        final SemanticVersion host = ModuleApi.compatibilityVersion();
        if (!manifest.requiresHost().matches(host)) {
            problems.add("The module requires the module API " + manifest.requiresHost() + ", but this server "
                    + "provides " + host);
        }
        final Candidate earlier = candidates.get(manifest.id());
        if (earlier != null) {
            problems.add("The module id " + manifest.id() + " is already provided by " + earlier.file());
        }
        UiBundle ui = null;
        List<String> warnings = List.of();
        final Optional<ModuleManifest.Ui> declaredUi = manifest.ui();
        if (problems.isEmpty() && declaredUi.isPresent()) {
            final UiBundle.Checked checked = checkUi(jar, manifest, declaredUi.get(), shell);
            problems.addAll(checked.problems());
            warnings = checked.warnings();
            ui = checked.bundle();
        }
        if (problems.isEmpty() && declaredUi.isEmpty() && hasUiFiles(jar, problems)) {
            problems.add("The jar contains files in " + ModuleManifest.UI_DIRECTORY + ", but its manifest declares "
                    + "no UI; rebuild the module");
        }
        ModuleIcon icon = null;
        if (problems.isEmpty()) {
            try {
                icon = ModuleJar.readIcon(jar);
            } catch (final IOException | RuntimeException exception) {
                problems.add("Cannot use the module's icon: " + exception.getMessage());
            }
        }
        if (!problems.isEmpty()) {
            outcomes.put(file, InstalledModule.failed(file, manifest, problems, provenance));
            return null;
        }
        return new Candidate(jar, file, manifest, ui, warnings, provenance, packages, icon);
    }

    /**
     * Reads and checks the browser UI a manifest declares.
     *
     * @param jar      the jar
     * @param manifest the manifest
     * @param ui       the manifest's UI section
     * @param shell    the shell's manifest, or {@code null}
     * @return the bundle and its warnings, or the problems
     */
    @NotNull
    private static UiBundle.Checked checkUi(@NotNull final Path jar,
                                            @NotNull final ModuleManifest manifest,
                                            @NotNull final ModuleManifest.Ui ui,
                                            @Nullable final ShellManifest shell) {
        final SortedMap<String, byte[]> files;
        try {
            files = ModuleJar.readUi(jar);
        } catch (final IOException | RuntimeException exception) {
            return new UiBundle.Checked(null, List.of("Cannot read the module's UI: " + exception.getMessage()),
                    List.of());
        }
        return UiBundle.check(manifest.id(), ui, files, shell, UiBundle.jarStamp(manifest.version(), ui), false);
    }

    /**
     * Tells whether a jar has files in the UI directory.
     *
     * @param jar      the jar
     * @param problems receives a reading failure
     * @return {@code true} if the jar has UI files
     */
    private static boolean hasUiFiles(@NotNull final Path jar, @NotNull final List<String> problems) {
        try {
            return ModuleJar.containsUi(jar);
        } catch (final IOException | RuntimeException exception) {
            problems.add("Cannot read the module's UI: " + exception.getMessage());
            return false;
        }
    }

    /**
     * Computes where a jar came from.
     *
     * @param jar the jar
     * @return its hash and modification time, or {@code null} if the file cannot be read
     */
    @Nullable
    private static InstalledModule.Provenance provenance(@NotNull final Path jar) {
        try {
            return new InstalledModule.Provenance(ModuleJar.sha256(jar),
                    Files.getLastModifiedTime(jar).toInstant());
        } catch (final IOException | RuntimeException exception) {
            LOG.debug("Cannot compute the provenance of {}", jar, exception);
            return null;
        }
    }

    /**
     * Removes candidates whose jar contains classes of another candidate's API packages.
     *
     * <p>An API package covers its sub-packages, so a jar that holds classes of any package at or below another
     * module's API package is refused. A module that bundles another module's API would load its own copy of the API
     * types, so its contributions would never fit the other module's extension points, and the other module could not
     * change its API without breaking it unseen.
     *
     * <p>Of two modules whose API packages are the same, or one inside the other, one is refused: the one whose jar has
     * no classes in the API package it lists, whatever the files are called. A jar that only names another module's
     * package can therefore not switch that module off, nor those that need it. If both jars have classes there, or
     * neither has, the later one in file order is refused.
     *
     * @param candidates the candidates by id; failed ones are removed
     * @param outcomes   receives the failures
     */
    private static void refuseBundledApis(@NotNull final Map<ModuleId, Candidate> candidates,
                                          @NotNull final Map<String, InstalledModule> outcomes) {
        final Map<String, ModuleId> owners = new LinkedHashMap<>();
        final Map<ModuleId, List<String>> problems = new LinkedHashMap<>();
        for (final boolean withClasses : List.of(true, false)) {
            for (final Candidate candidate : candidates.values()) {
                for (final String api : candidate.manifest().apiPackages().orElse(List.of())) {
                    if (withClasses == candidate.packages().stream().anyMatch(name -> covers(api, name))) {
                        claimApi(candidate.manifest().id(), api, owners, problems);
                    }
                }
            }
        }
        for (final Candidate candidate : candidates.values()) {
            final ModuleId id = candidate.manifest().id();
            for (final Map.Entry<String, ModuleId> api : owners.entrySet()) {
                if (api.getValue().equals(id)) {
                    continue;
                }
                for (final String bundled : candidate.packages().stream().filter(name -> covers(api.getKey(), name))
                        .sorted().toList()) {
                    problems.computeIfAbsent(id, key -> new ArrayList<>()).add("The jar contains classes of the "
                            + "package " + bundled + ", the API of " + api.getValue() + "; depend on the API of "
                            + api.getValue() + " with provided scope instead of bundling it");
                }
            }
        }
        for (final Map.Entry<ModuleId, List<String>> failed : problems.entrySet()) {
            final Candidate candidate = Objects.requireNonNull(candidates.remove(failed.getKey()));
            outcomes.put(candidate.file(), InstalledModule.failed(candidate.file(), candidate.manifest(),
                    failed.getValue(), candidate.provenance()));
        }
    }

    /**
     * Gives a module an API package it lists, unless the package overlaps the one of a module that came before it.
     *
     * @param id       the module
     * @param api      the API package it lists
     * @param owners   the modules by their API packages; receives this one
     * @param problems receives why the module is refused, if the package has an owner
     */
    private static void claimApi(@NotNull final ModuleId id,
                                 @NotNull final String api,
                                 @NotNull final Map<String, ModuleId> owners,
                                 @NotNull final Map<ModuleId, List<String>> problems) {
        final Map.Entry<String, ModuleId> claimed = owners.entrySet().stream()
                .filter(owner -> !owner.getValue().equals(id) && (covers(owner.getKey(), api)
                        || covers(api, owner.getKey()))).findFirst().orElse(null);
        if (claimed == null) {
            owners.putIfAbsent(api, id);
        } else if (claimed.getKey().equals(api)) {
            problems.computeIfAbsent(id, key -> new ArrayList<>()).add("The API package " + api
                    + " is already the API of " + claimed.getValue() + "; give the module an API package of its own");
        } else {
            problems.computeIfAbsent(id, key -> new ArrayList<>()).add("The API package " + api + " overlaps "
                    + claimed.getKey() + ", the API of " + claimed.getValue()
                    + "; give the module an API package of its own");
        }
    }

    /**
     * Returns whether an API package covers a package: it is the package itself or one of its parents.
     *
     * @param api  the API package
     * @param name the package to test
     * @return whether {@code name} is {@code api} or lies below it
     */
    private static boolean covers(@NotNull final String api, @NotNull final String name) {
        return name.equals(api) || name.startsWith(api + ".");
    }

    /**
     * Removes candidates whose required dependencies are missing or in a wrong version, repeating until nothing
     * changes.
     *
     * @param candidates the candidates by id; failed ones are removed
     * @param outcomes   receives the failures
     */
    private static void removeUnmetDependencies(@NotNull final Map<ModuleId, Candidate> candidates,
                                                @NotNull final Map<String, InstalledModule> outcomes) {
        boolean changed = true;
        while (changed) {
            changed = false;
            for (final Candidate candidate : List.copyOf(candidates.values())) {
                final List<String> problems = new ArrayList<>();
                for (final ModuleManifest.Dependency dependency : candidate.manifest().dependencies()) {
                    if (dependency.optional()) {
                        continue;
                    }
                    final Candidate target = candidates.get(dependency.module());
                    if (target == null) {
                        problems.add("The module needs " + dependency.module() + " " + dependency.range()
                                + ", which is not installed or cannot run");
                    } else if (!dependency.range().matches(ModuleApi.withoutSnapshot(target.manifest().version()))) {
                        problems.add("The module needs " + dependency.module() + " " + dependency.range()
                                + ", but version " + target.manifest().version() + " is installed");
                    }
                }
                if (!problems.isEmpty()) {
                    candidates.remove(candidate.manifest().id());
                    outcomes.put(candidate.file(), InstalledModule.failed(candidate.file(), candidate.manifest(),
                            problems, candidate.provenance()));
                    changed = true;
                }
            }
        }
    }

    /**
     * Orders the candidates so that every module comes after its dependencies, keeping file order otherwise.
     *
     * <p>An optional dependency on a candidate counts like a required one, so the other module is defined first and
     * a cycle through it fails like any cycle.
     *
     * @param candidates the candidates whose required dependencies are all candidates
     * @param outcomes   receives the failures of modules in a dependency cycle
     * @return the load order
     */
    @NotNull
    private static List<Candidate> loadOrder(@NotNull final Map<ModuleId, Candidate> candidates,
                                             @NotNull final Map<String, InstalledModule> outcomes) {
        final List<Candidate> order = new ArrayList<>();
        final Map<ModuleId, Candidate> remaining = new LinkedHashMap<>(candidates);
        boolean progress = true;
        while (!remaining.isEmpty() && progress) {
            progress = false;
            for (final Candidate candidate : List.copyOf(remaining.values())) {
                final boolean ready = candidate.manifest().dependencies().stream()
                        .noneMatch(dependency -> remaining.containsKey(dependency.module()));
                if (ready) {
                    order.add(candidate);
                    remaining.remove(candidate.manifest().id());
                    progress = true;
                }
            }
        }
        final String cycle = String.join(", ", remaining.keySet().stream().map(ModuleId::value).toList());
        final boolean optional = remaining.values().stream().anyMatch(candidate -> candidate.manifest()
                .dependencies().stream().anyMatch(dependency -> dependency.optional()
                        && remaining.containsKey(dependency.module())));
        final String problem = "The module is part of a dependency cycle among " + cycle
                + (optional ? "; optional dependencies count as well. Two modules that extend each other leave that "
                + "to a bridge module that depends on both and holds the integrations with each" : "");
        for (final Candidate candidate : remaining.values()) {
            outcomes.put(candidate.file(), InstalledModule.failed(candidate.file(), candidate.manifest(),
                    List.of(problem), candidate.provenance()));
        }
        return order;
    }

    /**
     * Loads one module and checks its declaration against its manifest.
     *
     * @param candidate     the module
     * @param pluginManager the PF4J manager
     * @param outcomes      the outcomes so far, to see whether dependencies are active
     * @return the outcome
     */
    @NotNull
    private static InstalledModule load(@NotNull final Candidate candidate,
                                        @NotNull final ModulePluginManager pluginManager,
                                        @NotNull final Map<String, InstalledModule> outcomes) {
        final ModuleManifest manifest = candidate.manifest();
        final Set<ModuleId> omitted = new LinkedHashSet<>();
        for (final ModuleManifest.Dependency dependency : manifest.dependencies()) {
            final InstalledModule target = activeModule(outcomes, dependency.module());
            final boolean usable = target != null && dependency.range().matches(ModuleApi.withoutSnapshot(
                    Objects.requireNonNull(target.manifest()).version()));
            if (dependency.optional() && !usable) {
                omitted.add(dependency.module());
            } else if (!dependency.optional() && target == null) {
                return InstalledModule.failed(candidate.file(), manifest, List.of("The module needs "
                        + dependency.module() + ", which failed to load"), candidate.provenance());
            }
        }
        final String pluginId = manifest.id().value();
        try {
            pluginManager.loadModule(candidate.jar(), omitted);
            final ParisonModule module = instantiate(manifest, pluginManager.getPluginClassLoader(pluginId));
            final ModuleDefinition definition = ModuleDefinition.of(module);
            final ModuleManifest declared = ModuleManifest.of(definition, module.getClass());
            if (!declared.equals(manifest.withUi(Optional.empty()))) {
                pluginManager.unloadPlugin(pluginId);
                return InstalledModule.failed(candidate.file(), manifest, List.of("The manifest in the jar does not "
                        + "match the module's declaration; rebuild the module"), candidate.provenance());
            }
            final Map<String, Illustration> illustrations;
            try {
                illustrations = ModuleJar.readIllustrations(candidate.jar(), definition);
            } catch (final IOException | IllegalArgumentException exception) {
                pluginManager.unloadPlugin(pluginId);
                return InstalledModule.failed(candidate.file(), manifest, List.of(exception.getMessage()),
                        candidate.provenance());
            }
            final Screenshot.Files screenshots;
            try {
                screenshots = ModuleJar.readScreenshots(candidate.jar(), definition);
            } catch (final IOException | IllegalArgumentException exception) {
                pluginManager.unloadPlugin(pluginId);
                return InstalledModule.failed(candidate.file(), manifest, List.of(exception.getMessage()),
                        candidate.provenance());
            }
            final Clip.Files clips;
            try {
                clips = ModuleJar.readClips(candidate.jar(), definition);
            } catch (final IOException | IllegalArgumentException exception) {
                pluginManager.unloadPlugin(pluginId);
                return InstalledModule.failed(candidate.file(), manifest, List.of(exception.getMessage()),
                        candidate.provenance());
            }
            final Map<String, FolderTemplateCheck> templates;
            try {
                templates = ModuleJar.readFolderTemplates(candidate.jar(), definition);
            } catch (final IOException | IllegalArgumentException exception) {
                pluginManager.unloadPlugin(pluginId);
                return InstalledModule.failed(candidate.file(), manifest, List.of(exception.getMessage()),
                        candidate.provenance());
            }
            final List<String> warnings = new ArrayList<>(candidate.warnings());
            warnings.addAll(definition.releaseNotes().warnings());
            warnings.addAll(screenshots.problems());
            warnings.addAll(clips.problems());
            warnings.addAll(ModuleJar.templateWarnings(templates));
            for (final String untranslated : definition.releaseNotes().untranslated()) {
                LOG.info("Module {}: {}", candidate.file(), untranslated);
            }
            return InstalledModule.active(candidate.file(), manifest, definition, warnings, candidate.ui(),
                    candidate.provenance(), candidate.icon(), illustrations, screenshots.checked(), templates,
                    clips.checked());
        } catch (final ModuleDefinitionException exception) {
            unloadQuietly(pluginManager, pluginId);
            return InstalledModule.failed(candidate.file(), manifest, exception.problems(), candidate.provenance());
        } catch (final RuntimeException | LinkageError exception) {
            unloadQuietly(pluginManager, pluginId);
            return InstalledModule.failed(candidate.file(), manifest, List.of("Loading the module failed: "
                    + exception), candidate.provenance());
        }
    }

    /**
     * Runs the integrations of the active modules whose targets loaded, in load order.
     *
     * <p>Each active module with integrations is replaced in {@code outcomes} by a copy that carries how each of its
     * integrations ended and a warning for each that failed, each refused contribution, and each target that is
     * installed but cannot be integrated with. A target that is not installed at all gives no warning: absence is
     * normal for an optional dependency. The copy's definition has the payload types the module's contributions brought
     * along, and the module's next integration finds them declared.
     *
     * <p>A format whose name another module already contributed to the same document type is refused for the later
     * module in load order, with a warning; its integration's other contributions are kept.
     *
     * @param order         the load order
     * @param outcomes      the outcomes so far; active modules with integrations are replaced
     * @param contributions receives the accepted contributions in load order
     * @param formats       receives the accepted formats in load order
     * @param viewFormats   receives the accepted formats for export views in load order
     */
    private static void integrate(@NotNull final List<Candidate> order,
                                  @NotNull final Map<String, InstalledModule> outcomes,
                                  @NotNull final List<Contributed<?>> contributions,
                                  @NotNull final List<ContributedFormat<?>> formats,
                                  @NotNull final List<ContributedViewFormat<?>> viewFormats) {
        for (final Candidate candidate : order) {
            final InstalledModule module = Objects.requireNonNull(outcomes.get(candidate.file()));
            ModuleDefinition definition = module.definition();
            if (definition == null || definition.integrations().isEmpty()) {
                continue;
            }
            final List<InstalledModule.Integration> states = new ArrayList<>();
            final List<String> warnings = new ArrayList<>();
            for (final IntegrationDefinition integration : definition.integrations()) {
                final ModuleId targetId = integration.target();
                final InstalledModule target = activeModule(outcomes, targetId);
                final ModuleDependency dependency = definition.dependencies().stream()
                        .filter(declared -> declared.module().equals(targetId)).findFirst().orElseThrow();
                final String inactive = inactiveReason(outcomes, target, dependency);
                if (inactive != null) {
                    states.add(new InstalledModule.Integration(targetId, InstalledModule.IntegrationState.INACTIVE,
                            Optional.of(inactive), 0));
                    if (target != null || installed(outcomes, targetId)) {
                        warnings.add(inactive);
                    }
                    continue;
                }
                final ModuleDefinition host = Objects.requireNonNull(Objects.requireNonNull(target).definition());
                final IntegrationOutcome outcome = integration.run(definition, ModulePresence.of(host));
                if (outcome.failed()) {
                    final String failure = "Its integration with " + host.displayName() + " failed: "
                            + outcome.failure().orElseThrow();
                    states.add(new InstalledModule.Integration(targetId, InstalledModule.IntegrationState.FAILED,
                            Optional.of(failure), 0));
                    warnings.add(failure);
                    continue;
                }
                definition = definition.withPayloads(outcome.payloads());
                contributions.addAll(outcome.contributions());
                final List<String> refused = new ArrayList<>(outcome.refused());
                int accepted = outcome.contributions().size();
                for (final ContributedFormat<?> format : outcome.formats()) {
                    final ContributedFormat<?> earlier = formats.stream().filter(other -> other.type()
                            .equals(format.type()) && other.name().equals(format.name()))
                            .findFirst().orElse(null);
                    if (earlier == null) {
                        formats.add(format);
                        accepted++;
                    } else {
                        refused.add("The format " + format.name() + " contributed to " + format.type().id()
                                + " was refused: " + earlier.contributor() + " contributes a format of that name "
                                + "already; give the contributed format another name");
                    }
                }
                for (final ContributedViewFormat<?> format : outcome.viewFormats()) {
                    final String name = format.format().name();
                    final ContributedViewFormat<?> earlier = viewFormats.stream().filter(other -> other.view()
                            .equals(format.view()) && other.format().name().equals(name)).findFirst().orElse(null);
                    if (earlier == null) {
                        viewFormats.add(format);
                        accepted++;
                    } else {
                        refused.add("The format " + name + " contributed to the export view " + format.view().id()
                                + " was refused: " + earlier.contributor() + " contributes a format of that name "
                                + "already; give the contributed format another name");
                    }
                }
                warnings.addAll(refused);
                states.add(new InstalledModule.Integration(targetId, InstalledModule.IntegrationState.ACTIVE,
                        refused.isEmpty() ? Optional.empty() : Optional.of(String.join(" ", refused)), accepted));
            }
            outcomes.put(candidate.file(), module.withIntegrations(definition, states, warnings));
        }
    }

    /**
     * Tells why an integration does not run.
     *
     * @param outcomes   the outcomes so far
     * @param target     the target if it is active, or {@code null}
     * @param dependency the contributor's dependency on the target
     * @return the reason, or {@code null} if the integration runs
     */
    @Nullable
    private static String inactiveReason(@NotNull final Map<String, InstalledModule> outcomes,
                                         @Nullable final InstalledModule target,
                                         @NotNull final ModuleDependency dependency) {
        final ModuleId id = dependency.module();
        if (target == null) {
            return installed(outcomes, id) ? id + " failed to load; the integration with it stays off"
                    : id + " is not installed; the integration with it stays off";
        }
        final SemanticVersion version = Objects.requireNonNull(target.manifest()).version();
        if (!dependency.range().matches(ModuleApi.withoutSnapshot(version))) {
            return id + " is installed in version " + version + ", outside " + dependency.range()
                    + "; the integration with it stays off";
        }
        return null;
    }

    /**
     * Returns the active module of an id.
     *
     * @param outcomes the outcomes so far
     * @param id       the module id
     * @return the module, or {@code null} if no active module has the id
     */
    @Nullable
    private static InstalledModule activeModule(@NotNull final Map<String, InstalledModule> outcomes,
                                                @NotNull final ModuleId id) {
        return outcomes.values().stream().filter(outcome -> outcome != null
                && outcome.state() == InstalledModule.State.ACTIVE
                && Objects.requireNonNull(outcome.manifest()).id().equals(id)).findFirst().orElse(null);
    }

    /**
     * Tells whether a jar of a module id is in the modules directory, whatever its outcome.
     *
     * @param outcomes the outcomes so far
     * @param id       the module id
     * @return {@code true} if a jar with a readable manifest of that id was found
     */
    private static boolean installed(@NotNull final Map<String, InstalledModule> outcomes,
                                     @NotNull final ModuleId id) {
        return outcomes.values().stream().anyMatch(outcome -> outcome != null && outcome.manifest() != null
                && outcome.manifest().id().equals(id));
    }

    /**
     * Creates the module's entry point with its public no-argument constructor.
     *
     * @param manifest    the manifest naming the entry point
     * @param classLoader the module's class loader
     * @return the module
     * @throws IllegalArgumentException if the class is missing, is not a {@link ParisonModule} or cannot be created
     */
    @NotNull
    private static ParisonModule instantiate(@NotNull final ModuleManifest manifest,
                                             @Nullable final ClassLoader classLoader) {
        final String name = manifest.entryPoint();
        final Class<?> type;
        try {
            type = Class.forName(name, true, Objects.requireNonNull(classLoader, "classLoader"));
        } catch (final ClassNotFoundException exception) {
            throw new IllegalArgumentException("The entry point " + name + " is not in the jar", exception);
        }
        if (!ParisonModule.class.isAssignableFrom(type)) {
            throw new IllegalArgumentException("The entry point " + name + " does not implement ParisonModule");
        }
        try {
            return type.asSubclass(ParisonModule.class).getConstructor().newInstance();
        } catch (final NoSuchMethodException | IllegalAccessException | InstantiationException exception) {
            throw new IllegalArgumentException("The entry point " + name + " needs a public no-argument constructor",
                    exception);
        } catch (final InvocationTargetException exception) {
            throw new IllegalArgumentException("The constructor of " + name + " failed: " + exception.getCause(),
                    exception.getCause());
        }
    }

    /**
     * Unloads a module PF4J may have loaded, ignoring that it was not loaded.
     *
     * @param pluginManager the PF4J manager
     * @param pluginId      the module id
     */
    private static void unloadQuietly(@NotNull final ModulePluginManager pluginManager,
                                      @NotNull final String pluginId) {
        if (pluginManager.getPlugin(pluginId) != null) {
            pluginManager.unloadPlugin(pluginId);
        }
    }

    /**
     * A module that passed the checks so far.
     *
     * @param jar        the jar
     * @param file       the jar's file name
     * @param manifest   the manifest
     * @param ui         the checked browser UI, or {@code null} if the module has none
     * @param warnings   the warnings of the checks so far
     * @param provenance the jar's hash and modification time, or {@code null}
     * @param packages   the packages the jar contains classes of
     * @param icon       the checked icon, or {@code null} if the jar has none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Candidate(@NotNull Path jar,
                             @NotNull String file,
                             @NotNull ModuleManifest manifest,
                             @Nullable UiBundle ui,
                             @NotNull List<String> warnings,
                             @Nullable InstalledModule.Provenance provenance,
                             @NotNull Set<String> packages,
                             @Nullable ModuleIcon icon) {
    }
}
