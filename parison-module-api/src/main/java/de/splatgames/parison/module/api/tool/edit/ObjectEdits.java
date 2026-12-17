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
package de.splatgames.parison.module.api.tool.edit;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.ObjectNode;

/**
 * Adds edits of the objects of one layer of an object set to a call's {@link ToolEdits}.
 *
 * <p>The arguments are those of the live object operations the editors send, so an agent's edit behaves like a
 * person's: an update or move names the old value of every property it sets ({@code null} for one that was not set),
 * a deletion the whole object as the tool read it. Where a property holds a value now that is neither the base nor the
 * new value, the edit is refused with the name of whoever changed it.
 *
 * <p>Instances are confined to the call's thread. Parison implements the interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Edit.ObjectEdit
 */
@ApiStatus.NonExtendable
public interface ObjectEdits {

    /**
     * Creates an object.
     *
     * @param id     the new object's id, unique in its layer
     * @param object the object as JSON, in the kind's encoding
     * @return these object edits
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ObjectEdits create(@NotNull final String id, @NotNull final ObjectNode object);

    /**
     * Sets or removes properties of an object.
     *
     * @param id      the object's id
     * @param changes the properties to set; a {@code null} value removes one
     * @param base    the old value of every property in {@code changes}, as the tool read it; {@code null} for one
     *                that was not set
     * @return these object edits
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code base} does not name a property of {@code changes}
     */
    @NotNull
    @Contract("_, _, _ -> this")
    ObjectEdits update(@NotNull final String id, @NotNull final ObjectNode changes, @NotNull final ObjectNode base);

    /**
     * Moves an object's anchor.
     *
     * @param id   the object's id
     * @param x    the new horizontal position
     * @param y    the new vertical position
     * @param base the old {@code x} and {@code y}, as the tool read them
     * @return these object edits
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code base} does not name {@code x} and {@code y}
     */
    @NotNull
    @Contract("_, _, _, _ -> this")
    ObjectEdits move(@NotNull final String id, final double x, final double y, @NotNull final ObjectNode base);

    /**
     * Deletes an object.
     *
     * @param id   the object's id
     * @param base the whole object, as the tool read it
     * @return these object edits
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ObjectEdits delete(@NotNull final String id, @NotNull final ObjectNode base);
}
