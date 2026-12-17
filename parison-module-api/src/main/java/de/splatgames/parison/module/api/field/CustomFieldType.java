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


package de.splatgames.parison.module.api.field;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * A field type a module defines for other modules' field schemas, such as a condition: contributed at
 * {@link FieldTypes#POINT} and named in a schema with {@link FieldType#custom(String)} as
 * {@code <contributor's module id>/<name>}.
 *
 * <p>The value of a custom field is plain JSON in the form the contributing module chooses. Its check follows the
 * rule of every field check: it reports what does not fit and never changes the value. The check is given a copy, so
 * an implementation that changes its argument changes nothing stored; one that throws is reported as
 * {@link FieldViolation#CUSTOM_FAILED} and stops nothing else. When the contributing module is not active, values of
 * its type are kept as they are and accepted.
 *
 * <p>Implementations are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FieldTypes
 */
public interface CustomFieldType {

    /**
     * Returns the type's name within its module: a lower-case letter, then lower-case letters, digits and single
     * inner hyphens, for example {@code condition}.
     *
     * @return the name
     */
    @NotNull
    String name();

    /**
     * Returns what a person calls the type, for example "Condition".
     *
     * @return the title
     */
    @NotNull
    LocalizedText title();

    /**
     * Checks one value of the type without changing it.
     *
     * <p>A violation's path is relative to the value: empty for the value itself, {@code when} or {@code [2]} for a
     * part of it. The check places it below the field.
     *
     * @param value the value, never JSON {@code null}; a copy of what is stored
     * @return the violations, empty if the value fits
     */
    @NotNull
    @Unmodifiable
    List<FieldViolation> check(@NotNull final JsonNode value);
}
