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
package de.splatgames.parison.server.platform.modules.agent.content;

import de.splatgames.parison.module.api.resource.ResourceDefinition;
import de.splatgames.parison.module.api.resource.ResourceUri;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A kind of resource a module offers, as a client lists its template.
 *
 * @param name        the published name, {@code <module>.<name>}
 * @param title       the title people read
 * @param description what the resources hold
 * @param uriTemplate the full address template, such as
 *                    {@code parison://projects/{project}/modules/acme.glossary/glossaries/{glossary}.csv}
 * @param mimeType    the media type of the content
 * @param moduleId    the module that offers it
 * @param definition  the module's checked declaration
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleResources
 */
public record ModuleResource(@NotNull String name,
                             @NotNull String title,
                             @NotNull String description,
                             @NotNull String uriTemplate,
                             @NotNull String mimeType,
                             @NotNull String moduleId,
                             @NotNull ResourceDefinition definition) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleResource {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(uriTemplate, "uriTemplate");
        Objects.requireNonNull(mimeType, "mimeType");
        Objects.requireNonNull(moduleId, "moduleId");
        Objects.requireNonNull(definition, "definition");
    }

    /**
     * Returns the resource kind of a checked declaration.
     *
     * @param definition the declaration
     * @return the resource kind
     * @throws NullPointerException if {@code definition} is {@code null}
     */
    @NotNull
    public static ModuleResource of(@NotNull final ResourceDefinition definition) {
        Objects.requireNonNull(definition, "definition");
        final String module = definition.ref().module().value();
        return new ModuleResource(definition.ref().id(), definition.title(), definition.description(),
                ResourceUri.SCHEME + "://projects/{project}/modules/" + module + "/" + definition.ref().uriTemplate(),
                definition.ref().mimeType(), module, definition);
    }
}
