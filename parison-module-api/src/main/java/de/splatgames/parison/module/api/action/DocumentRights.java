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


package de.splatgames.parison.module.api.action;

import de.splatgames.parison.module.api.ModuleId;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * What the one who runs an action may do with a document, as {@link ActionCall#rights} answers it.
 *
 * <p>The answer names the module whose type the document is of, so an action that acts on behalf of a document of its
 * caller can check that the document really is one of the caller's, and whether the person, or the agent, may change
 * it. A document that does not exist, lies in the trash or may not be read has no rights at all:
 * {@link ActionCall#rights} returns empty for it.
 * {@snippet lang=java :
 * final ModuleId caller = call.callingModule().orElseThrow(() -> new ActionFailure("Run me from your module."));
 * final Optional<DocumentRights> rights = call.rights(owner);
 * if (rights.isEmpty() || !rights.get().module().equals(caller) || !rights.get().mayChange()) {
 *     throw new ActionFailure("You may not change this document, so nothing was changed.");
 * }
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param module    the module whose document type the document is of
 * @param mayChange whether the one who runs the action may change the document
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DocumentRights(@NotNull ModuleId module, boolean mayChange) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentRights {
        Objects.requireNonNull(module, "module");
    }

    /**
     * Returns the rights on a document of a module that may be changed.
     *
     * @param module the module whose document type the document is of
     * @return the rights
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static DocumentRights change(@NotNull final ModuleId module) {
        return new DocumentRights(module, true);
    }

    /**
     * Returns the rights on a document of a module that may only be read.
     *
     * @param module the module whose document type the document is of
     * @return the rights
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static DocumentRights read(@NotNull final ModuleId module) {
        return new DocumentRights(module, false);
    }
}
