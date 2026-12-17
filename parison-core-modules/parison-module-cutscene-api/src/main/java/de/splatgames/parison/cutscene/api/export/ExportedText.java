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

package de.splatgames.parison.cutscene.api.export;

import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A text of a scene, in every language it has.
 *
 * @param key   the name for the engine, unique in the project and the same in every export
 * @param texts the words by language tag, such as {@code en}; a language without a translation is missing
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExportedText(@NotNull String key, @NotNull @Unmodifiable Map<String, String> texts) {

    /**
     * Copies the texts.
     *
     * @throws NullPointerException if a component, a tag or a text is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExportedText {
        Objects.requireNonNull(key, "key");
        texts = Map.copyOf(texts);
    }
}
