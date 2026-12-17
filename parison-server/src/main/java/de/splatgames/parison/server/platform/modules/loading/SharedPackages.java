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

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Names the packages the server shares with every module: the module API and the libraries its types expose.
 *
 * <p>Types of these packages cross the boundary between the server and a module, for example a {@code JsonNode} a
 * module's codec returns. They must therefore exist exactly once: a module's class loader always takes them from the
 * server ({@link ModuleClassLoader}), and a module jar that brings its own copy is refused
 * ({@link ModuleScanner}), because its classes would never be used and only hide version conflicts.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SharedPackages {

    /**
     * The shared package prefixes, each ending with a dot.
     */
    static final @Unmodifiable List<String> PREFIXES = List.of(
            "de.splatgames.parison.module.api.",
            "de.splatgames.aether.datafixers.",
            "tools.jackson.",
            "com.fasterxml.jackson.annotation.",
            "org.jetbrains.annotations.",
            "org.slf4j.",
            "org.snakeyaml.engine.",
            "com.google.common.",
            "org.pf4j.");

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private SharedPackages() {
    }

    /**
     * Tells whether a class belongs to a shared package.
     *
     * @param className the binary class name
     * @return {@code true} if the class must come from the server
     * @throws NullPointerException if {@code className} is {@code null}
     */
    static boolean isShared(@NotNull final String className) {
        Objects.requireNonNull(className, "className");
        for (final String prefix : PREFIXES) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the shared package a jar entry belongs to, if it is a class file.
     *
     * @param entryName the jar entry name, such as {@code tools/jackson/databind/JsonNode.class}
     * @return the shared prefix, for example {@code tools.jackson.}, or {@code null} if the entry is no class file of a
     *         shared package
     * @throws NullPointerException if {@code entryName} is {@code null}
     */
    @Nullable
    static String sharedPrefixOf(@NotNull final String entryName) {
        Objects.requireNonNull(entryName, "entryName");
        if (!entryName.endsWith(".class")) {
            return null;
        }
        final String className = entryName.substring(0, entryName.length() - ".class".length()).replace('/', '.');
        for (final String prefix : PREFIXES) {
            if (className.startsWith(prefix)) {
                return prefix;
            }
        }
        return null;
    }
}
