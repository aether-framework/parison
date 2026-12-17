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

package de.splatgames.parison.npc.api.speech;

import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The form of the ids that the parts of a conversation or a scene have: its participants, its answers, and the steps or
 * nodes of the module that stores it.
 *
 * <p>Such an id is stored for good, the texts of the part are named after it (see {@link TextSlot}), and other parts
 * point to it. So it has one form everywhere: 1 to {@value #MAX_LENGTH} lower-case letters, digits, underscores and
 * hyphens, starting with a letter or a digit.
 *
 * <p><b>A new part gets its id from {@link de.splatgames.parison.module.api.StableIds#next()}</b>, and in the browser
 * from {@code stableId()} of {@code @parison/module-sdk}. Never count the parts to name a new one: two people who add a
 * part at the same time would give both the same id, and the texts of one would become the texts of the other. Readable
 * ids such as {@code yes} are for what one person writes by hand, such as examples and test data.
 *
 * {@snippet lang=java id=checkedIds :
 * @NotNull
 * public static String partWithId(@NotNull final String id) {
 *     return PartId.require(id, "a node");
 * }
 * }
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PartId {

    /**
     * The longest id, as long as a stable id ({@link de.splatgames.parison.module.api.StableIds}). A text slot has room
     * for the ids of a part and of an answer in it.
     */
    public static final int MAX_LENGTH = 36;

    /**
     * The form of an id.
     */
    @NotNull
    private static final Pattern FORM = Pattern.compile("[a-z0-9][a-z0-9_-]{0," + (MAX_LENGTH - 1) + "}");

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private PartId() {
    }

    /**
     * Tells whether a text can be the id of a part.
     *
     * @param text the text
     * @return {@code true} if it has the form; {@code false} otherwise, including for {@code null}
     */
    public static boolean isValid(@Nullable final String text) {
        return text != null && FORM.matcher(text).matches();
    }

    /**
     * Refuses a text that cannot be the id of a part.
     *
     * @param id    the text
     * @param owner whose id it is, with its article, such as {@code "an answer"}; the message names it
     * @return the id
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the text does not have the form
     */
    @NotNull
    public static String require(@NotNull final String id, @NotNull final String owner) {
        Objects.requireNonNull(owner, "owner");
        if (!isValid(Objects.requireNonNull(id, "id"))) {
            throw new IllegalArgumentException("The id of " + owner + " has 1 to " + MAX_LENGTH
                    + " lower-case letters, digits, underscores and hyphens and starts with a letter or a digit, "
                    + "unlike \"" + id + "\"");
        }
        return id;
    }
}
