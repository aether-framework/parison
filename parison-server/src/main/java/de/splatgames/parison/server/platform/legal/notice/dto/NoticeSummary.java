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
package de.splatgames.parison.server.platform.legal.notice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A distinct notice text without the text itself, as the overview lists it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key        the key of the text
 * @param components the ids of the components that carry it
 * @author Erik Pförtner
 * @since 0.1.0
 * @see NoticeText
 */
@Schema(description = "A distinct notice text without the text; load it by its key.")
public record NoticeSummary(
        @Schema(description = "The key of the text.", example = "notice-0d2f4c6a8e1b3d5f")
        @NotNull String key,
        @Schema(description = "The ids of the components that carry the text.")
        @NotNull List<String> components) {

    /**
     * Validates the components and copies the list.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public NoticeSummary {
        Objects.requireNonNull(key, "key");
        components = List.copyOf(components);
    }
}
