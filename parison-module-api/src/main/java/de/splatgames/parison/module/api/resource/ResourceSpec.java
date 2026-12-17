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
package de.splatgames.parison.module.api.resource;

import de.splatgames.parison.module.api.ModuleSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one kind of resource, returned by
 * {@link ModuleSpec#resource(ResourceRef, ResourceProvider)}.
 *
 * <p>The title and the description are required, each declared once.
 *
 * <p>Instances are confined to the thread that runs {@code define}. Parison implements the interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceRef
 */
@ApiStatus.NonExtendable
public interface ResourceSpec {

    /**
     * Declares the name people see for this kind of resource.
     *
     * @param title the name, for example {@code Glossary as CSV}; not blank, at most 64 characters, no line breaks
     * @return this specification
     * @throws NullPointerException if {@code title} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ResourceSpec title(@NotNull final String title);

    /**
     * Declares what the resources hold, in a sentence.
     *
     * @param description the description; not blank, at most 1024 characters
     * @return this specification
     * @throws NullPointerException if {@code description} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ResourceSpec description(@NotNull final String description);
}
