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

package de.splatgames.parison.map.api.form;

import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The text a file wrote for a value where Tiled would write another, such as {@code 0.30} where Tiled writes
 * {@code 0.3}, or {@code 94.0} where it writes {@code 94}.
 *
 * <p>A writer uses {@link #written()} only while the value still gives the text {@link #canonical()}, the text Tiled
 * would have written for the value that was read. Once the value changes, its canonical text changes too and the kept
 * text is ignored, so code that changes a value never has to remove the kept text.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name      the attribute or JSON member the text belongs to
 * @param written   the text as the file wrote it
 * @param canonical the text Tiled would write for the value that was read
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceForm
 */
public record KeptText(@NotNull String name, @NotNull String written, @NotNull String canonical) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeptText {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(written, "written");
        Objects.requireNonNull(canonical, "canonical");
    }

    /**
     * Returns the text to write for a value whose canonical text is given.
     *
     * @param current the canonical text of the value as it is now
     * @return {@link #written()} if {@code current} equals {@link #canonical()}, else {@code current}
     * @throws NullPointerException if {@code current} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public String textFor(@NotNull final String current) {
        return Objects.requireNonNull(current, "current").equals(this.canonical) ? this.written : current;
    }
}
