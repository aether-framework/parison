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

package de.splatgames.parison.module.api.tool;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What a tool does to a project's documents, as the tool declares it.
 *
 * <p>The intent is a promise the host holds the tool to, and what an agent's client shows its person before a call:
 * <ul>
 *   <li>A {@link #READ} tool returns {@linkplain ToolResult results} and no edits; the host refuses a call of a reading
 *       tool that returns edits, so clients may run reading tools without asking.</li>
 *   <li>An {@link #ADD} tool only creates: new documents, new objects, new elements or values where none were. It never
 *       replaces or removes a value someone wrote.</li>
 *   <li>A {@link #CHANGE} tool may also replace values, each against the value it read.</li>
 *   <li>A {@link #DELETE} tool may also remove values, objects and documents. Deleting is a permission of its own, off
 *       for an agent until its person allows it.</li>
 * </ul>
 * Each intent includes those before it: a {@code CHANGE} tool may add, a {@code DELETE} tool may add and change. The
 * host classifies every edit a tool returns by itself; an edit beyond the declared intent is refused, and the call
 * applies nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolSpec#intent(ToolIntent)
 */
public enum ToolIntent {

    /**
     * Reads only and returns no edits.
     */
    READ,

    /**
     * Creates documents, objects and values, and replaces nothing.
     */
    ADD,

    /**
     * Adds, and replaces values against the value the tool read.
     */
    CHANGE,

    /**
     * Adds, changes, and removes values, objects and documents.
     */
    DELETE;

    /**
     * Tells whether this intent includes another: whether a tool of this intent may do what a tool of the other may.
     *
     * @param other the other intent
     * @return {@code true} if {@code other} is this intent or comes before it
     * @throws NullPointerException if {@code other} is {@code null}
     */
    public boolean includes(@NotNull final ToolIntent other) {
        return this.compareTo(Objects.requireNonNull(other, "other")) >= 0;
    }
}
