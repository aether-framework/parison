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

package de.splatgames.parison.dialog.document;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.ObjectNode;

/**
 * Somebody in the cast of a conversation whom this version cannot read, such as one who is the player and a character
 * at once. It is written back as it was read, at the same place: refusing it would lock everybody out of the whole
 * conversation.
 *
 * @param index the place in the stored cast
 * @param id    the id, which nobody else in the cast has
 * @param raw   everything that is stored, the id included
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record UnreadParticipant(int index, @NotNull String id, @NotNull ObjectNode raw) {

    /**
     * Keeps a copy of what is stored.
     *
     * @param index the place in the stored cast
     * @param id    the id, which nobody else in the cast has
     * @param raw   everything that is stored, the id included
     * @throws NullPointerException if an argument is {@code null}
     */
    public UnreadParticipant {
        Objects.requireNonNull(id, "id");
        raw = raw.deepCopy();
    }

    /**
     * Returns what is stored.
     *
     * @return a copy, which the caller may change
     */
    @NotNull
    @Override
    public ObjectNode raw() {
        return this.raw.deepCopy();
    }
}
