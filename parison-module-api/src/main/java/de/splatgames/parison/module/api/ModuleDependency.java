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

package de.splatgames.parison.module.api;

import de.splatgames.parison.module.api.version.VersionRange;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * States that a module needs another module, or can use it when it is there, in a range of versions.
 *
 * <p>A required dependency must be installed in a matching version, or the module does not load, and a project
 * enables the module only together with it. An optional dependency may be missing: the module loads without it, and
 * its integration with it runs only when it is installed and loaded in a matching version.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param module   the id of the other module
 * @param range    the versions of that module that are accepted
 * @param optional whether the module also loads without the other module
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleSpec#dependsOn(ModuleId, String)
 * @see ModuleSpec#optionalDependency(ModuleId, String)
 */
public record ModuleDependency(@NotNull ModuleId module, @NotNull VersionRange range, boolean optional) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleDependency {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(range, "range");
    }

    /**
     * Creates a required dependency.
     *
     * @param module the id of the module that is needed
     * @param range  the versions of that module that are accepted
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModuleDependency(@NotNull final ModuleId module, @NotNull final VersionRange range) {
        this(module, range, false);
    }
}
