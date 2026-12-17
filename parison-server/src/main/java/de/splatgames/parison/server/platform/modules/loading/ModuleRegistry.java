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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.ActionDefinition;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.ContributionFailure;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.view.ContributedViewFormat;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.server.platform.modules.ui.ShellManifest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.pf4j.PluginWrapper;

/**
 * The modules of a running server: every jar of the modules directory with the outcome of loading it.
 *
 * <p>{@link ModuleScanner#scan(java.nio.file.Path)} creates the registry at start-up. It holds the class loaders of the
 * active modules; {@link #close()} releases them when the server stops. Modules are not added or removed while the
 * server runs: installing a module means placing its jar into the directory and restarting.
 *
 * <p>It also holds the contributions the integrations of the active modules made to each other's extension points;
 * {@link #extensions(Collection, Consumer)} gives a host the ones of the modules enabled in a project.
 *
 * <p>Instances are thread-safe: the module list and the contributions never change after creation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleRegistry implements AutoCloseable {

    /**
     * Every module jar in file-name order.
     */
    @NotNull
    private final List<InstalledModule> modules;

    /**
     * The PF4J manager holding the class loaders of the active modules.
     */
    @NotNull
    private final ModulePluginManager pluginManager;

    /**
     * The shell's manifest the module UIs were checked against, or {@code null} if the server has none.
     */
    @Nullable
    private final ShellManifest shell;

    /**
     * The accepted contributions of every active module's integrations, in load order.
     */
    @NotNull
    private final List<Contributed<?>> contributions;

    /**
     * The formats the active modules' integrations contribute to other modules' document types, in load order.
     */
    @NotNull
    private final List<ContributedFormat<?>> formats;

    /**
     * The formats the active modules' integrations contribute for other modules' export views, in load order.
     */
    @NotNull
    private final List<ContributedViewFormat<?>> viewFormats;

    /**
     * Set by {@link #close()}.
     */
    private volatile boolean closed;

    /**
     * Creates a registry.
     *
     * @param modules       every module jar in file-name order
     * @param pluginManager the manager holding the active modules' class loaders
     * @param shell         the shell's manifest the module UIs were checked against, or {@code null}
     * @param contributions the accepted contributions of the active modules' integrations, in load order
     * @param formats       the accepted formats of the active modules' integrations, in load order
     * @param viewFormats   the accepted formats for export views of the active modules' integrations, in load order
     */
    ModuleRegistry(@NotNull final List<InstalledModule> modules,
                   @NotNull final ModulePluginManager pluginManager,
                   @Nullable final ShellManifest shell,
                   @NotNull final List<Contributed<?>> contributions,
                   @NotNull final List<ContributedFormat<?>> formats,
                   @NotNull final List<ContributedViewFormat<?>> viewFormats) {
        this.modules = List.copyOf(modules);
        this.pluginManager = pluginManager;
        this.shell = shell;
        this.contributions = List.copyOf(contributions);
        this.formats = List.copyOf(formats);
        this.viewFormats = List.copyOf(viewFormats);
    }

    /**
     * Returns the shell's manifest the module UIs were checked against.
     *
     * @return the manifest, or {@code null} if the server has none
     */
    @Nullable
    public ShellManifest shell() {
        return this.shell;
    }

    /**
     * Returns every module jar, active or failed.
     *
     * @return the modules in file-name order
     */
    @NotNull
    @Unmodifiable
    public List<InstalledModule> modules() {
        return this.modules;
    }

    /**
     * Returns the active modules.
     *
     * @return the active modules in file-name order
     */
    @NotNull
    @Unmodifiable
    public List<InstalledModule> active() {
        return this.modules.stream().filter(module -> module.state() == InstalledModule.State.ACTIVE).toList();
    }

    /**
     * Returns the active module with the given id.
     *
     * @param id the module id
     * @return the module, or empty if no active module has that id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<InstalledModule> find(@NotNull final ModuleId id) {
        Objects.requireNonNull(id, "id");
        return this.active().stream().filter(module -> Objects.requireNonNull(module.manifest()).id().equals(id))
                .findFirst();
    }

    /**
     * Returns the declaration of a payload type, as its contributing module declared it.
     *
     * @param type the payload type
     * @return the definition, or empty if the contributing module is not active or declares no such type
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    public Optional<PayloadDefinition> payload(@NotNull final PayloadType type) {
        Objects.requireNonNull(type, "type");
        return this.find(type.module()).flatMap(module -> Objects.requireNonNull(module.definition()).payloads()
                .stream().filter(payload -> payload.type().equals(type)).findFirst());
    }

    /**
     * Returns the class loader of a loaded module, for checks of what the module can see.
     *
     * @param id the module id
     * @return the module's class loader, or {@code null} if no module of that id is loaded
     */
    @Nullable
    ClassLoader classLoader(@NotNull final ModuleId id) {
        return this.pluginManager.getPluginClassLoader(Objects.requireNonNull(id, "id").value());
    }

    /**
     * Reads a license text from the jar of an active module.
     *
     * <p>The caller passes a file the module's manifest declares as a license text; the registry does not check that.
     * The text is read from the jar on every call and not kept; a caller who is asked often keeps it.
     *
     * @param id       the module id
     * @param resource the file in the jar
     * @return the text with lines separated by a line feed, or empty if the module is not loaded, its jar has no such
     *         file or the file is too large to show
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if the jar cannot be read
     * @throws IllegalStateException if the jar was changed after it was signed
     */
    @NotNull
    public Optional<String> legalText(@NotNull final ModuleId id, @NotNull final String resource) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(resource, "resource");
        final PluginWrapper plugin = this.pluginManager.getPlugin(id.value());
        if (plugin == null) {
            return Optional.empty();
        }
        try {
            return ModuleJar.readLegalText(plugin.getPluginPath(), resource);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final IllegalArgumentException exception) {
            throw new IllegalStateException(exception.getMessage(), exception);
        }
    }

    /**
     * Returns every accepted contribution, whatever project it is used in.
     *
     * @return the contributions in load order of their contributors, each contributor's in the order its integration
     *         made them
     */
    @NotNull
    @Unmodifiable
    public List<Contributed<?>> contributions() {
        return this.contributions;
    }

    /**
     * Returns the formats the active modules' integrations contribute to other modules' document types.
     *
     * <p>A format is here once its integration accepted it; whether a project uses the contributing module is for the
     * caller to check.
     *
     * @return the formats in load order
     */
    @NotNull
    @Unmodifiable
    public List<ContributedFormat<?>> contributedFormats() {
        return this.formats;
    }

    /**
     * Returns the formats other modules contribute to one document type.
     *
     * @param <T>  the content type
     * @param type the document type
     * @return the formats in load order, each name once; empty if none is contributed
     */
    @NotNull
    @Unmodifiable
    @SuppressWarnings("unchecked")
    public <T> List<ContributedFormat<T>> contributedFormats(@NotNull final DocumentType<T> type) {
        Objects.requireNonNull(type, "type");
        return this.formats.stream().filter(format -> format.type().equals(type))
                .map(format -> (ContributedFormat<T>) format).toList();
    }

    /**
     * Returns the formats the active modules' integrations contribute for other modules' export views.
     *
     * <p>A format is here once its integration accepted it; whether a project uses the contributing module is for the
     * caller to check.
     *
     * @return the view formats in load order
     */
    @NotNull
    @Unmodifiable
    public List<ContributedViewFormat<?>> contributedViewFormats() {
        return this.viewFormats;
    }

    /**
     * Returns the formats other modules contribute for one export view.
     *
     * <p>A format is here once its integration accepted it; whether a project uses the contributing module is for the
     * caller to check.
     *
     * @param <V>  the view record
     * @param view the export view
     * @return the formats in load order, each name once; empty if none is contributed
     * @throws NullPointerException if {@code view} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @SuppressWarnings("unchecked")
    public <V extends Record> List<ContributedViewFormat<V>> contributedViewFormats(
            @NotNull final ExportViewRef<?, V> view) {
        Objects.requireNonNull(view, "view");
        return this.viewFormats.stream().filter(format -> format.view().equals(view))
                .map(format -> (ContributedViewFormat<V>) format).toList();
    }

    /**
     * Returns the declaration of an action, as its module declared it.
     *
     * @param <I> the input record
     * @param <O> the output record
     * @param ref the action
     * @return the declaration, or empty if the module is not active or declares no such action
     * @throws NullPointerException if {@code ref} is {@code null}
     */
    @NotNull
    public <I extends Record, O extends Record> Optional<ActionDefinition<I, O>> action(
            @NotNull final ActionRef<I, O> ref) {
        Objects.requireNonNull(ref, "ref");
        return this.find(ref.module()).flatMap(module -> Objects.requireNonNull(module.definition()).action(ref));
    }

    /**
     * Returns the contributions a host may use in a project: those of the modules enabled there.
     *
     * <p>The answer is computed from {@code enabled} on every call and not kept, so a caller passes the project's
     * modules as they are at the time of use. The contributions report their failures to {@code failures} on the
     * calling thread.
     *
     * @param enabled  the ids of the modules enabled in the project
     * @param failures receives every failure of a contribution called through
     *                 {@link Contributed#call(java.util.function.Function)}; it must not throw
     * @return the extensions, ordered as {@link Extensions} describes
     * @throws NullPointerException if an argument is {@code null} or {@code enabled} contains {@code null}
     */
    @NotNull
    public Extensions extensions(@NotNull final Collection<ModuleId> enabled,
                                 @NotNull final Consumer<? super ContributionFailure> failures) {
        final Set<ModuleId> on = Set.copyOf(Objects.requireNonNull(enabled, "enabled"));
        Objects.requireNonNull(failures, "failures");
        return Extensions.from(this.contributions.stream().filter(contribution -> on.contains(
                contribution.contributor())).map(contribution -> contribution.reportingTo(failures)).toList());
    }

    /**
     * Returns the modules that contribute to the extension points of a module.
     *
     * @param owner the module that declares the extension points
     * @return the ids of the active modules with at least one contribution to one of them
     * @throws NullPointerException if {@code owner} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Set<ModuleId> contributorsTo(@NotNull final ModuleId owner) {
        Objects.requireNonNull(owner, "owner");
        return this.contributions.stream().filter(contribution -> contribution.point().owner().equals(owner))
                .map(Contributed::contributor).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Releases the class loaders of the active modules; calling it again does nothing.
     */
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.pluginManager.unloadPlugins();
    }

    /**
     * Lists the modules by file and state.
     *
     * @return for example {@code ModuleRegistry[translation.jar ACTIVE, broken.jar FAILED]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ModuleRegistry" + this.modules.stream().map(module -> module.file() + " " + module.state()).toList();
    }
}
