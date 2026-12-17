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

import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The place of a node inside another node. It may name a node that is gone, which is no fault: a colleague can delete
 * a choice while someone adds a line to it, and that line is kept.
 *
 * @param node    the id of the node that holds it
 * @param outcome the way through that node: the id of an answer, or {@link #THEN} or {@link #OTHERWISE} of a condition
 * @param unknown the fields this version does not know, which are kept
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Within(@NotNull String node,
                     @NotNull String outcome,
                     @NotNull @Unmodifiable Map<String, JsonNode> unknown) {

    /**
     * The outcome of a condition that holds.
     */
    @NotNull
    public static final String THEN = "then";

    /**
     * The outcome of a condition that does not hold.
     */
    @NotNull
    public static final String OTHERWISE = "otherwise";

    /**
     * Creates a place.
     *
     * @param node    the id of the node that holds it
     * @param outcome the way through that node: the id of an answer, {@link #THEN} or {@link #OTHERWISE}
     * @param unknown the fields this version does not know, which are kept
     * @throws NullPointerException if an argument is {@code null}
     */
    public Within {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(outcome, "outcome");
        unknown = DocumentJson.copy(unknown);
    }

    /**
     * Creates a place without further fields.
     *
     * @param node    the id of the node that holds it
     * @param outcome the way through that node
     * @return the place
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Within of(@NotNull final String node, @NotNull final String outcome) {
        return new Within(node, outcome, Map.of());
    }
}
