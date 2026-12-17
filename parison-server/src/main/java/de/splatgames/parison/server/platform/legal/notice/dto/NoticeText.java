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
 * One distinct notice text, such as the {@code NOTICE} file Apache-licensed software must pass on, and the
 * components that carry it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key        the key of the text
 * @param components the ids of the components that carry it
 * @param text       the full text
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "One distinct notice text and the components that carry it.")
public record NoticeText(
        @Schema(description = "The key of the text.", example = "notice-0d2f4c6a8e1b3d5f")
        @NotNull String key,
        @Schema(description = "The ids of the components that carry the text.")
        @NotNull List<String> components,
        @Schema(description = "The full text, lines separated by a line feed.")
        @NotNull String text) {

    /**
     * Validates the components and copies the list.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public NoticeText {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(text, "text");
        components = List.copyOf(components);
    }

    /**
     * Returns this notice without its text, for lists.
     *
     * @return the summary
     */
    @NotNull
    public NoticeSummary summary() {
        return new NoticeSummary(this.key, this.components);
    }
}
