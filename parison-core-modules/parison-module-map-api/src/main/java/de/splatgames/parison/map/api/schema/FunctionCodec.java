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

package de.splatgames.parison.map.api.schema;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;

/**
 * A {@link ValueCodec} of a check function, as {@link ValueCodec#of(String, Function)} makes it.
 *
 * <p>Instances are immutable; they are as thread-safe as the function.
 *
 * @param id    the codec's id
 * @param check the check
 * @author Erik Pförtner
 * @since 0.1.0
 */
record FunctionCodec(@NotNull String id, @NotNull Function<? super String, Optional<LocalizedText>> check)
        implements ValueCodec {

    /**
     * Checks a text with the function.
     *
     * @param text the text
     * @return why the text breaks the grammar, or empty
     * @throws NullPointerException if {@code text} is {@code null} or the function returns {@code null}
     */
    @NotNull
    @Override
    public Optional<LocalizedText> check(@NotNull final String text) {
        return Objects.requireNonNull(this.check.apply(Objects.requireNonNull(text, "text")),
                "the check of codec " + this.id + " returned null");
    }

    /**
     * Names the codec.
     *
     * @return for example {@code ValueCodec[acme.weather:range]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ValueCodec[" + this.id + "]";
    }
}
