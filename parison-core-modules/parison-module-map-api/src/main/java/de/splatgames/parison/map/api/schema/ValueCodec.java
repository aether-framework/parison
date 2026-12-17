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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A grammar for a field's text: a gradient, a dice roll, a time of day, anything a game keeps as a string.
 *
 * <p>A field with a codec is written to Tiled as a {@code string}, so the file keeps the game's text byte for byte,
 * while {@link PropertySchema#check(java.util.List)} reports text that breaks the grammar. The browser cannot run
 * Java: it shows the field as text and names the codec's {@link #id()}, and the server's checks report the problems.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=valueCodec :
 * final ValueCodec range = ValueCodec.of("acme.weather:range", text ->
 *         text.matches("\\d+-\\d+") ? Optional.empty()
 *                 : Optional.of(LocalizedText.of("Write a range such as 2-5")));
 * final PropertySchema schema = PropertySchema.builder()
 *         .text("rain").codec(range)
 *         .build();
 * }
 *
 * <p>Implementations are thread-safe and quick: a check runs for every property of every object a map check reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SchemaField#codec()
 */
@ApiStatus.OverrideOnly
public interface ValueCodec {

    /**
     * Returns the codec's id, which the JSON form of a schema names; by convention the contributor's module id, a
     * colon and a name.
     *
     * @return the id, not blank
     */
    @NotNull
    String id();

    /**
     * Checks a text.
     *
     * @param text the text, never {@code null}
     * @return why the text breaks the grammar, or empty if it follows it
     */
    @NotNull
    Optional<LocalizedText> check(@NotNull final String text);

    /**
     * Returns the canonical form of a text that follows the grammar, which
     * {@link PropertySchema#normalized(java.util.List)} writes; by default the text as it is.
     *
     * @param text a text the grammar accepts
     * @return the canonical text
     */
    @NotNull
    default String normalize(@NotNull final String text) {
        return text;
    }

    /**
     * Returns a codec of a check, whose texts are canonical as they are.
     *
     * @param id    the codec's id, not blank
     * @param check returns why a text breaks the grammar, or empty; it must not return {@code null}
     * @return the codec
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code id} is blank
     */
    @NotNull
    @Contract("_, _ -> new")
    static ValueCodec of(@NotNull final String id,
                         @NotNull final Function<? super String, Optional<LocalizedText>> check) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(check, "check");
        if (id.isBlank()) {
            throw new IllegalArgumentException("A value codec's id is not blank");
        }
        return new FunctionCodec(id, check);
    }
}
