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
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.version.VersionRange;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.pf4j.DefaultPluginDescriptor;
import org.pf4j.JarPluginLoader;
import org.pf4j.JarPluginManager;
import org.pf4j.PluginClassLoader;
import org.pf4j.PluginDependency;
import org.pf4j.PluginDescriptor;
import org.pf4j.PluginDescriptorFinder;
import org.pf4j.PluginLoader;
import org.pf4j.PluginManager;
import org.pf4j.RuntimeMode;
import org.pf4j.VersionManager;

/**
 * Loads module jars with PF4J, configured for Parison.
 *
 * <p>The manager is used for class loading and dependency wiring only; Parison decides itself which modules to load
 * and in which order ({@link ModuleScanner}), and creates module instances itself. The PF4J parts are replaced so
 * that a module has one manifest and one set of rules:
 * <ul>
 *   <li>descriptors come from the module manifest {@value ModuleManifest#RESOURCE}, not from a second file;</li>
 *   <li>versions and ranges follow {@link SemanticVersion} and {@link VersionRange}, and the system version is the
 *       module API's {@linkplain ModuleApi#compatibilityVersion() compatibility version};</li>
 *   <li>classes load through {@link ModuleClassLoader};</li>
 *   <li>the runtime mode is always deployment: a module is a built jar;</li>
 *   <li>an optional dependency reaches PF4J in its {@code id?@range} form, and only when the scanner found the other
 *       module loaded in a matching version; otherwise the descriptor leaves it out, so the module's class loader
 *       never sees classes of a module its integration does not run with.</li>
 * </ul>
 *
 * <p>Instances are thread-safe as far as PF4J's manager is; Parison loads all modules from one thread at start-up.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModulePluginManager extends JarPluginManager {

    /**
     * The optional dependencies to leave out of the descriptor of the jar being loaded; set only during
     * {@link #loadModule(Path, Set)}.
     */
    @NotNull
    private Set<ModuleId> omitted = Set.of();

    /**
     * Creates a manager whose system version is the module API's compatibility version.
     */
    ModulePluginManager() {
        super();
        this.setSystemVersion(ModuleApi.compatibilityVersion().toString());
    }

    /**
     * Loads a module jar, leaving some of its optional dependencies out of its descriptor.
     *
     * @param jar     the jar
     * @param omitted the optional dependencies whose module is not loaded in a matching version
     * @return the plugin id, the module id
     * @throws org.pf4j.PluginRuntimeException if PF4J cannot load the jar
     */
    @NotNull
    String loadModule(@NotNull final Path jar, @NotNull final Set<ModuleId> omitted) {
        this.omitted = Set.copyOf(omitted);
        try {
            return this.loadPlugin(jar);
        } finally {
            this.omitted = Set.of();
        }
    }

    /**
     * Returns deployment mode, regardless of PF4J's system property.
     *
     * @return {@link RuntimeMode#DEPLOYMENT}
     */
    @NotNull
    @Override
    public RuntimeMode getRuntimeMode() {
        return RuntimeMode.DEPLOYMENT;
    }

    /**
     * Returns the finder that reads descriptors from module manifests.
     *
     * @return the descriptor finder
     */
    @NotNull
    @Override
    protected PluginDescriptorFinder createPluginDescriptorFinder() {
        return new ManifestDescriptorFinder(this);
    }

    /**
     * Returns the loader that creates {@link ModuleClassLoader}s.
     *
     * @return the plugin loader
     */
    @NotNull
    @Override
    protected PluginLoader createPluginLoader() {
        return new ModuleJarLoader(this);
    }

    /**
     * Returns the version manager that applies Parison's version rules.
     *
     * @return the version manager
     */
    @NotNull
    @Override
    protected VersionManager createVersionManager() {
        return new RangeVersionManager();
    }

    /**
     * Turns a module manifest into a PF4J descriptor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ManifestDescriptorFinder implements PluginDescriptorFinder {

        /**
         * The manager, read for the optional dependencies to leave out when a descriptor is made; PF4J creates the
         * finder while the manager is still being constructed, so the finder reads the field only later.
         */
        @NotNull
        private final ModulePluginManager manager;

        /**
         * Creates the finder.
         *
         * @param manager the manager the finder belongs to
         */
        ManifestDescriptorFinder(@NotNull final ModulePluginManager manager) {
            this.manager = manager;
        }

        /**
         * Tells whether a path is a jar file.
         *
         * @param pluginPath the path
         * @return {@code true} for regular files whose name ends with {@code .jar}
         */
        @Override
        public boolean isApplicable(@NotNull final Path pluginPath) {
            return Files.isRegularFile(pluginPath) && pluginPath.getFileName().toString().endsWith(".jar");
        }

        /**
         * Reads the manifest of a jar into a descriptor.
         *
         * <p>The descriptor names no plugin class: Parison creates the module from the manifest's entry point
         * itself and never asks PF4J for a plugin instance.
         *
         * @param pluginPath the jar
         * @return the descriptor with id, version, display name, host range and the dependencies that apply
         * @throws UncheckedIOException if the jar cannot be read
         * @throws IllegalArgumentException if the manifest is missing or invalid
         */
        @NotNull
        @Override
        public PluginDescriptor find(@NotNull final Path pluginPath) {
            final ModuleManifest manifest;
            try {
                manifest = ModuleJar.readManifest(pluginPath);
            } catch (final IOException exception) {
                throw new UncheckedIOException(exception);
            }
            final DefaultPluginDescriptor descriptor = new DefaultPluginDescriptor(manifest.id().value(),
                    manifest.displayName(), "", manifest.version().toString(), manifest.requiresHost().text(), "", "");
            for (final ModuleManifest.Dependency dependency : manifest.dependencies()) {
                if (dependency.optional() && this.manager.omitted.contains(dependency.module())) {
                    continue;
                }
                descriptor.addDependency(new PluginDependency(dependency.module().value()
                        + (dependency.optional() ? "?" : "") + "@" + dependency.range().text()));
            }
            return descriptor;
        }
    }

    /**
     * Loads a module jar into a {@link ModuleClassLoader}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ModuleJarLoader extends JarPluginLoader {

        /**
         * Creates the loader.
         *
         * @param pluginManager the manager
         */
        ModuleJarLoader(@NotNull final PluginManager pluginManager) {
            super(pluginManager);
        }

        /**
         * Creates the class loader of one module.
         *
         * @param pluginPath       the jar
         * @param pluginDescriptor the descriptor
         * @return a {@link ModuleClassLoader} whose parent is the server's class loader
         */
        @NotNull
        @Override
        protected PluginClassLoader createPluginClassLoader(@NotNull final Path pluginPath,
                                                           @NotNull final PluginDescriptor pluginDescriptor) {
            return new ModuleClassLoader(this.pluginManager, pluginDescriptor, ModulePluginManager.class
                    .getClassLoader());
        }
    }

    /**
     * Applies Parison's version rules inside PF4J.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RangeVersionManager implements VersionManager {

        /**
         * Creates the version manager.
         */
        RangeVersionManager() {
        }

        /**
         * Tells whether a version lies in a range; a blank range accepts everything.
         *
         * @param version    the version text
         * @param constraint the range text
         * @return {@code true} if the snapshot-free version matches the range
         * @throws IllegalArgumentException if a text is malformed
         */
        @Override
        public boolean checkVersionConstraint(@NotNull final String version, @NotNull final String constraint) {
            if (Objects.requireNonNull(constraint, "constraint").isBlank()) {
                return true;
            }
            return VersionRange.parse(constraint).matches(ModuleApi.withoutSnapshot(SemanticVersion.parse(version)));
        }

        /**
         * Compares two versions.
         *
         * @param first  the first version text
         * @param second the second version text
         * @return the result of {@link SemanticVersion#compareTo(SemanticVersion)}
         * @throws IllegalArgumentException if a text is malformed
         */
        @Override
        public int compareVersions(@NotNull final String first, @NotNull final String second) {
            return SemanticVersion.parse(first).compareTo(SemanticVersion.parse(second));
        }
    }
}
