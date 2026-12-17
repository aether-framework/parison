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


package de.splatgames.parison.module.api.check;

import de.splatgames.parison.module.api.document.DocumentType;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The checked declaration of a project check, as
 * {@link de.splatgames.parison.module.api.ModuleDefinition#checks()} lists it.
 *
 * <p>Instances are immutable and thread-safe as far as the check is.
 *
 * @param check   the check
 * @param watched the document types whose stored changes run the check, in declaration order; the module's own types
 *                when the module named none
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ProjectCheckDefinition(@NotNull ProjectCheck check,
                                     @NotNull @Unmodifiable List<DocumentType<?>> watched) {

    /**
     * Validates the components and copies the list.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProjectCheckDefinition {
        Objects.requireNonNull(check, "check");
        watched = List.copyOf(watched);
    }
}
