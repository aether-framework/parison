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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One resource in a list a client shows its person to pick from.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param uri         the resource's address
 * @param name        the name people see, such as the document's name
 * @param description a sentence about the resource, or {@code null}
 * @param mimeType    the media type of its content
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceProvider#list(ResourceCall)
 */
public record ResourceEntry(@NotNull ResourceUri uri,
                            @NotNull String name,
                            @Nullable String description,
                            @NotNull String mimeType) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code uri}, {@code name} or {@code mimeType} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ResourceEntry {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(mimeType, "mimeType");
    }
}
