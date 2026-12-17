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

package de.splatgames.parison.server.platform.modules.agent.tool;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.tool.ToolDefinition;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Every tool the active modules offer agents, loaded once when the server starts.
 *
 * <p>Each module's declaration check has already refused tools whose records cannot be described, so loading derives
 * every schema and codec without failing. The tools are listed in module order, as the registry orders modules, and
 * in each module in declaration order; names are unique, since a module id is unique and a module declares each tool
 * once.
 *
 * <p>Which tools a connection may see and call is not this class's concern: the agents' endpoint filters these by the
 * connection's grant and the person's rights, and turns a module that is off for a project into tools that are not
 * there.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleTool
 */
@Component
public final class ModuleTools {

    /**
     * The tools by published name, in listing order.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, ModuleTool<?, ?>> tools;

    /**
     * Loads the tools of the active modules.
     *
     * @param registry the loaded modules
     */
    @Autowired
    public ModuleTools(@NotNull final ModuleRegistry registry) {
        this(registry.active().stream().map(InstalledModule::definition).filter(Objects::nonNull).toList());
    }

    /**
     * Loads the tools of the given modules.
     *
     * @param modules the modules' definitions, in listing order
     * @throws NullPointerException     if {@code modules} or one of them is {@code null}
     * @throws IllegalArgumentException if two tools have the same published name
     */
    public ModuleTools(@NotNull final Collection<ModuleDefinition> modules) {
        final SequencedMap<String, ModuleTool<?, ?>> loaded = new LinkedHashMap<>();
        for (final ModuleDefinition module : modules) {
            for (final ToolDefinition<?, ?> definition : Objects.requireNonNull(module, "module").tools()) {
                final ModuleTool<?, ?> tool = load(module, definition);
                if (loaded.putIfAbsent(tool.registered().name(), tool) != null) {
                    throw new IllegalArgumentException("Two modules offer a tool named " + tool.registered().name());
                }
            }
        }
        this.tools = Collections.unmodifiableSequencedMap(loaded);
    }

    /**
     * Loads one tool.
     *
     * @param <I>        the input record
     * @param <O>        the output record
     * @param module     the module
     * @param definition the tool's declaration
     * @return the tool
     */
    @NotNull
    private static <I extends Record, O extends Record> ModuleTool<I, O> load(
            @NotNull final ModuleDefinition module,
            @NotNull final ToolDefinition<I, O> definition) {
        return new ModuleTool<>(module, definition);
    }

    /**
     * Returns every module tool.
     *
     * @return the tools in module order, each module's in declaration order
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<ModuleTool<?, ?>> all() {
        return List.copyOf(this.tools.values());
    }

    /**
     * Returns the tools of one module.
     *
     * @param moduleId the module's id
     * @return its tools in declaration order; empty for a module without tools or that is not active
     * @throws NullPointerException if {@code moduleId} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ModuleTool<?, ?>> of(@NotNull final String moduleId) {
        Objects.requireNonNull(moduleId, "moduleId");
        final List<ModuleTool<?, ?>> found = new ArrayList<>();
        for (final ModuleTool<?, ?> tool : this.tools.values()) {
            if (tool.module().id().value().equals(moduleId)) {
                found.add(tool);
            }
        }
        return List.copyOf(found);
    }

    /**
     * Returns a tool by its published name.
     *
     * @param name the name, {@code <module>.<tool>}
     * @return the tool, or empty if no active module offers it
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public Optional<ModuleTool<?, ?>> find(@NotNull final String name) {
        return Optional.ofNullable(this.tools.get(Objects.requireNonNull(name, "name")));
    }
}
