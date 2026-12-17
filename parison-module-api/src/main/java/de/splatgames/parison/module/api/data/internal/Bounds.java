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

package de.splatgames.parison.module.api.data.internal;

import java.math.BigDecimal;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The bounds a record component declares with {@code @ToolField}: the range of a number, the most characters of a
 * text, the most elements of a list or entries of a map.
 *
 * <p>On a list or a map component, {@code min}, {@code max} and {@code maxLength} bound each element, and
 * {@code maxItems} the collection itself. A text is measured in Unicode code points, as JSON Schema measures it.
 *
 * @param min       the smallest number, inclusive, or {@code null} for none
 * @param max       the largest number, inclusive, or {@code null} for none
 * @param maxLength the most code points of a text, or {@code -1} for none
 * @param maxItems  the most elements of a list or entries of a map, or {@code -1} for none
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record Bounds(@Nullable BigDecimal min, @Nullable BigDecimal max, long maxLength, long maxItems) {

    /**
     * No bounds.
     */
    @NotNull
    public static final Bounds NONE = new Bounds(null, null, -1, -1);

    /**
     * Returns the bounds that apply to each element of a list or a map: these bounds without {@code maxItems}.
     *
     * @return the element bounds
     */
    @NotNull
    @Contract(pure = true)
    public Bounds elements() {
        return this.maxItems < 0 ? this : new Bounds(this.min, this.max, this.maxLength, -1);
    }

    /**
     * Returns whether a text is longer than the bound allows.
     *
     * @param text the text
     * @return {@code true} if a bound applies and the text has more code points
     */
    @Contract(pure = true)
    public boolean tooLong(@NotNull final String text) {
        return this.maxLength >= 0 && text.codePointCount(0, text.length()) > this.maxLength;
    }

    /**
     * Returns whether a collection is larger than the bound allows.
     *
     * @param size the number of elements or entries
     * @return {@code true} if a bound applies and the collection has more
     */
    @Contract(pure = true)
    public boolean tooMany(final int size) {
        return this.maxItems >= 0 && size > this.maxItems;
    }
}
