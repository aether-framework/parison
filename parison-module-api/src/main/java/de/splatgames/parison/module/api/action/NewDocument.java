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

import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What an agent asks for when it creates a document of a type whose module makes such documents with an action:
 * the name and the folder, as the generic creation tool received them.
 *
 * <p>A module turns it into its creation action's input with the function it gives
 * {@link ActionSpec#creates(de.splatgames.parison.module.api.document.DocumentType, java.util.function.Function)}, so
 * a document an agent creates is made by the same code as one a person creates in the module's editor.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name   the name of the new document, as typed; not blank
 * @param folder the id of the folder to create it in, or empty for the top level of the explorer
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record NewDocument(@NotNull String name, @NotNull Optional<String> folder) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public NewDocument {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(folder, "folder");
    }
}
