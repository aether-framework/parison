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

import de.splatgames.parison.dialog.api.NodeKind;
import de.splatgames.parison.npc.api.speech.PartId;
import de.splatgames.parison.npc.api.speech.TextSlot;
import org.jetbrains.annotations.NotNull;

/**
 * The names under which Translation keeps the texts of a conversation. They are made from ids, so a text stays with its
 * line when the line is moved, named or said by somebody else.
 *
 * <p>Every name has at most {@value TextSlot#MAX_NAME_LENGTH} characters: {@code n.<node>} for a line,
 * {@code n.<node>.a.<answer>} for an answer, and {@code n.<node>.x.<name>} for a text of a node another module brought.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TextNames {

    /**
     * The longest id of a node or an answer, the length of a UUID.
     */
    public static final int MAX_ID_LENGTH = PartId.MAX_LENGTH;

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private TextNames() {
    }

    /**
     * Names the text of a line.
     *
     * @param node the id of the node that says it
     * @return the name
     */
    @NotNull
    public static String ofLine(@NotNull final String node) {
        return "n." + node;
    }

    /**
     * Names the text of an answer.
     *
     * @param node   the id of the node that offers it
     * @param answer the id of the answer
     * @return the name
     */
    @NotNull
    public static String ofAnswer(@NotNull final String node, @NotNull final String answer) {
        return ofLine(node) + ".a." + answer;
    }

    /**
     * Names a text of a node another module brought.
     *
     * @param node the id of the node
     * @param name the name of the text inside the node, at most {@value NodeKind#MAX_TEXT_NAME_LENGTH} characters
     * @return the name
     */
    @NotNull
    public static String ofAdded(@NotNull final String node, @NotNull final String name) {
        return ofLine(node) + ".x." + name;
    }
}
