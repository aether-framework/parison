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
package de.splatgames.parison.module.api.scope;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one scope, returned by {@link ModuleSpec#scope(ScopeRef)}.
 *
 * <p>The title and the values are required, each declared once; {@link ModuleDefinition#of} reports a missing or
 * repeated one as a problem of the declaration. See {@link ScopeValues} for an example.
 *
 * <p>Instances are confined to the thread that runs {@code define}. Parison implements the interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScopeRef
 */
@ApiStatus.NonExtendable
public interface ScopeSpec {

    /**
     * Declares the name people see for the scope.
     *
     * @param title the name, for example {@code Language}; not blank, at most 64 characters, no line breaks
     * @return this specification
     * @throws NullPointerException if {@code title} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ScopeSpec title(@NotNull final String title);

    /**
     * Declares how the values a project offers are listed.
     *
     * @param values lists the values
     * @return this specification
     * @throws NullPointerException if {@code values} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ScopeSpec values(@NotNull final ScopeValues values);
}
