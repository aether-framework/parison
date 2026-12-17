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
import java.util.OptionalDouble;
import org.jetbrains.annotations.NotNull;

/**
 * A property that breaks its {@link PropertySchema}, as {@link PropertySchema#check(java.util.List)} reports it.
 *
 * <p>Codes, with the {@link #limit()} each one carries:
 * <ul>
 *   <li>{@code unknown}: a property the closed schema has no field for;</li>
 *   <li>{@code required}: a required field without a value and without a default;</li>
 *   <li>{@code type}: the property has another Tiled type than the field writes;</li>
 *   <li>{@code integer}, {@code number}, {@code bool}, {@code color}, {@code object}, {@code location}: the text is
 *       not a value of the field's type, named by the type it should have been;</li>
 *   <li>{@code vector}: a text that is not as many numbers as the field's arity, which is the limit;</li>
 *   <li>{@code enum}: an enum value, index or bit mask the field does not name;</li>
 *   <li>{@code min}, {@code max}: a number below the minimum or above the maximum, which is the limit;</li>
 *   <li>{@code step}: a number off the field's steps from its minimum, with the step as the limit;</li>
 *   <li>{@code pattern}: text that does not match the field's pattern;</li>
 *   <li>{@code max-length}: text longer than the field's maximum, which is the limit;</li>
 *   <li>{@code format}: text the field's {@link ValueCodec} refuses, with the codec's message.</li>
 * </ul>
 *
 * <p>Every code but {@code unknown}, {@code type}, {@code location} and {@code format} is the code the browser's
 * inspector reports for the same value, with the same limit, so a problem reads the same before and after a save.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param field   the field's path: its name, {@code light.radius} for a member of a class, {@code tags[2]} for an item
 *                of a list
 * @param code    what is wrong, one of the codes above
 * @param message the explanation people read, in English, German and Japanese
 * @param limit   the number the value breaks, for the codes that name one above; empty for the others
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PropertySchema#check(java.util.List)
 */
public record SchemaProblem(@NotNull String field,
                            @NotNull String code,
                            @NotNull LocalizedText message,
                            @NotNull OptionalDouble limit) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SchemaProblem {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(limit, "limit");
    }

    /**
     * Creates a problem that names no limit.
     *
     * @param field   the field's path
     * @param code    what is wrong
     * @param message the explanation people read
     * @throws NullPointerException if an argument is {@code null}
     */
    public SchemaProblem(@NotNull final String field,
                         @NotNull final String code,
                         @NotNull final LocalizedText message) {
        this(field, code, message, OptionalDouble.empty());
    }
}
