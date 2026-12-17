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

import org.jetbrains.annotations.NotNull;
import org.pf4j.ClassLoadingStrategy;
import org.pf4j.PluginClassLoader;
import org.pf4j.PluginDescriptor;
import org.pf4j.PluginManager;

/**
 * Loads the classes of one module: shared packages from the server, everything else from the module jar first.
 *
 * <p>PF4J's own class loader looks into the module jar before the server for every class outside PF4J itself. That
 * would let a module see a second copy of a shared type, such as Jackson's {@code JsonNode}, which the server could not
 * accept. This loader asks the server first for every class of {@link SharedPackages}, and keeps PF4J's order
 * (module, its dependencies, server) for all other classes.
 *
 * <p>Instances are thread-safe, as {@link ClassLoader}s are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleClassLoader extends PluginClassLoader {

    /**
     * Creates the class loader of one module.
     *
     * @param pluginManager the manager that resolves the module's dependencies
     * @param descriptor    the descriptor of the module
     * @param parent        the server's class loader
     */
    ModuleClassLoader(@NotNull final PluginManager pluginManager,
                      @NotNull final PluginDescriptor descriptor,
                      @NotNull final ClassLoader parent) {
        super(pluginManager, descriptor, parent, ClassLoadingStrategy.PDA);
    }

    /**
     * Tells whether a class must come from the server.
     *
     * @param className the binary class name
     * @return {@code true} for PF4J's own classes and every class of {@link SharedPackages}
     */
    @Override
    protected boolean shouldDelegateToParent(@NotNull final String className) {
        return super.shouldDelegateToParent(className) || SharedPackages.isShared(className);
    }
}
