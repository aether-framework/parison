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

package de.splatgames.parison.server.platform.mcp.content;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A family of resources agents can read, named by an address template such as
 * {@code parison://projects/{project}/documents/{document}}.
 *
 * @param uriTemplate the address template, with variables in braces
 * @param name        the template's name
 * @param mimeType    the media type of its resources
 * @param moduleId    the module that declares it, or {@code null} for a core template
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceRegistry
 */
public record RegisteredResourceTemplate(@NotNull String uriTemplate,
                                         @NotNull String name,
                                         @NotNull String mimeType,
                                         @Nullable String moduleId) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component that is not nullable is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RegisteredResourceTemplate {
        Objects.requireNonNull(uriTemplate, "uriTemplate");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(mimeType, "mimeType");
    }
}
