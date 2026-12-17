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
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One notice file a component carries, by the key of its text and the file it came from.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key  the key of the text, to be loaded from {@code GET /api/v1/legal/notices/notices/{key}}
 * @param file the path of the file in the jar or npm package
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "One notice file a component carries.")
public record ComponentNotice(
        @Schema(description = "The key of the notice text.", example = "notice-5e1f0c2a9b7d4e31")
        @NotNull String key,
        @Schema(description = "The path of the file the text came from, inside the jar or the npm package.",
                example = "META-INF/NOTICE")
        @NotNull String file) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code key} or {@code file} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ComponentNotice {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(file, "file");
    }
}
