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

import de.splatgames.parison.npc.api.speech.PartId;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * One node of a conversation.
 *
 * @param id      the id, made when the node is created and never changed: 1 to 36 lower-case letters, digits,
 *                underscores and hyphens, starting with a letter or a digit
 * @param in      the place inside another node; empty for a node at the top
 * @param name    a readable name, by which people find the target of a jump
 * @param body    what the node does
 * @param unknown the fields this version does not know, which are kept; a {@link NodeBody.Unknown} holds its
 *                own
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DialogNode(@NotNull String id,
                         @NotNull Optional<Within> in,
                         @NotNull Optional<String> name,
                         @NotNull NodeBody body,
                         @NotNull @Unmodifiable Map<String, JsonNode> unknown) {

    /**
     * Creates a node.
     *
     * @param id      the id, made when the node is created and never changed: 1 to 36 lower-case letters, digits,
     *                underscores and hyphens, starting with a letter or a digit
     * @param in      the place inside another node; empty for a node at the top
     * @param name    a readable name, by which people find the target of a jump
     * @param body    what the node does
     * @param unknown the fields this version does not know, which are kept; a {@link NodeBody.Unknown} holds its
     *                own
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the id has another form
     */
    public DialogNode {
        PartId.require(Objects.requireNonNull(id, "id"), "a node");
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(body, "body");
        unknown = DocumentJson.copy(unknown);
    }

    /**
     * Creates a node at the top, without a name.
     *
     * @param id   the id
     * @param body what the node does
     * @return the node
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the id has another form
     */
    @NotNull
    @Contract("_, _ -> new")
    public static DialogNode of(@NotNull final String id, @NotNull final NodeBody body) {
        return new DialogNode(id, Optional.empty(), Optional.empty(), body, Map.of());
    }

    /**
     * Returns this node at another place.
     *
     * @param place the place inside another node
     * @return the moved node, with the same id and everything else it holds
     * @throws NullPointerException if {@code place} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public DialogNode within(@NotNull final Within place) {
        return new DialogNode(this.id, Optional.of(place), this.name, this.body, this.unknown);
    }
}
