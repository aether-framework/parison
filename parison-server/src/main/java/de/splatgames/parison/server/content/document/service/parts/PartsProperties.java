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

package de.splatgames.parison.server.content.document.service.parts;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The bounds of documents stored in parts, under {@code parison.documents.parts}.
 *
 * <p>{@code max-whole-size} bounds what is handled whole: a whole read, an export, a whole replace and a whole
 * restore load every part at once, so they are refused once the parts hold more. The default of 48 MB stays below
 * the 64 MiB an archive import reads of one document's own data, so whatever exports also imports again.
 *
 * @param maxWholeSize the most part content a document handled whole may hold
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ConfigurationProperties(prefix = "parison.documents.parts")
public record PartsProperties(@NotNull @DefaultValue("48MB") DataSize maxWholeSize) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code maxWholeSize} is {@code null}
     * @throws IllegalArgumentException if the bound is not positive
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PartsProperties {
        Objects.requireNonNull(maxWholeSize, "maxWholeSize");
        if (maxWholeSize.toBytes() <= 0) {
            throw new IllegalArgumentException("parison.documents.parts.max-whole-size must be positive; it is "
                    + maxWholeSize);
        }
    }
}
