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
package de.splatgames.parison.server.platform.modules.agent;

import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Module code that serves agents failed: a scope resolver, a prompt, a completer or a resource provider threw
 * something other than the failure it may answer with, or returned nothing.
 *
 * <p>The failure is already logged against the module when it is thrown. The protocol layer answers the client with
 * a short error that names the module, never with the exception's details.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleCodeFailure extends RuntimeException {

    /**
     * The serialization version of the exception.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * The module whose code failed.
     */
    @NotNull
    private final String moduleId;

    /**
     * Creates the failure.
     *
     * @param moduleId the module whose code failed
     * @param message  what failed, for the log and for people
     * @param cause    the exception the module's code threw, or {@code null} if it returned nothing
     * @throws NullPointerException if {@code moduleId} or {@code message} is {@code null}
     */
    public ModuleCodeFailure(@NotNull final String moduleId,
                             @NotNull final String message,
                             @Nullable final Throwable cause) {
        super(Objects.requireNonNull(message, "message"), cause);
        this.moduleId = Objects.requireNonNull(moduleId, "moduleId");
    }

    /**
     * Returns the module whose code failed.
     *
     * @return the module's id
     */
    @NotNull
    public String moduleId() {
        return this.moduleId;
    }
}
