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
package de.splatgames.parison.dialog.play;

import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.TextNames;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.tool.ToolField;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Which ways the nodes of other modules have. They may depend on the data of each node, so only its module can tell.
 *
 * @param nodes every node of another module by its id, in the order of the conversation
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Ways(@NotNull @Unmodifiable @ToolField("The nodes by their ids") Map<String, Told> nodes) {

    /**
     * Copies the map.
     *
     * @throws NullPointerException if {@code nodes} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Ways {
        nodes = Collections.unmodifiableMap(new LinkedHashMap<>(nodes));
    }

    /**
     * Asks the module of each node, until the answer is as large as it may get.
     *
     * @param dialog the conversation
     * @param kinds  the kinds of nodes the modules add
     * @return the ways
     */
    @NotNull
    static Ways of(@NotNull final DialogDocument dialog, @NotNull final KnownNodes kinds) {
        final Map<String, Told> nodes = new LinkedHashMap<>();
        int letters = 0;
        for (final DialogNode node : dialog.nodes()) {
            if (node.body() instanceof NodeBody.Added(var payload)) {
                final Told told = letters > DialogLimits.MAX_WAY_LETTERS ? new Told("too-many", List.of())
                        : told(node.id(), payload, kinds);
                letters += told.ways().stream().mapToInt(Way::letters).sum();
                nodes.put(node.id(), letters > DialogLimits.MAX_WAY_LETTERS ? new Told("too-many", List.of()) : told);
            }
        }
        return new Ways(nodes);
    }

    /**
     * Asks the module of one node.
     *
     * @param id      the id of the node
     * @param payload what its module stored
     * @param kinds   the kinds of nodes the modules add
     * @return the ways of the node
     */
    @NotNull
    private static Told told(@NotNull final String id, @NotNull final ContributedPayload payload,
                             @NotNull final KnownNodes kinds) {
        return kinds.read(payload).map(meaning -> new Told("known", meaning.outcomes().stream().map(outcome ->
                        new Way(outcome.id(), outcome.title(), outcome.text().map(name -> TextNames.ofAdded(id, name))))
                        .toList()))
                .orElseGet(() -> new Told(kinds.isKnown(payload) ? "unreadable" : "module-off", List.of()));
    }

    /**
     * What is known about one node.
     *
     * @param state {@code known}, {@code module-off} when no enabled module has its kind, {@code unreadable} when its
     *              module cannot tell, or {@code too-many} when the ways before it already fill the answer
     * @param ways  its ways in the order of its module; none if nothing can lie inside or nobody knows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Told(@NotNull @ToolField("Whether the ways are known") String state,
                       @NotNull @Unmodifiable @ToolField("The ways") List<Way> ways) {

        /**
         * Copies the ways.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Told {
            Objects.requireNonNull(state, "state");
            ways = List.copyOf(ways);
        }
    }

    /**
     * One way of a node.
     *
     * @param outcome the id of the way, which the nodes inside name
     * @param title   what stands above the nodes inside, if its module names it
     * @param text    the name of its text in the conversation, if the player picks it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Way(@NotNull @ToolField("The id of the way") String outcome,
                      @NotNull @ToolField("Its title") Optional<LocalizedText> title,
                      @NotNull @ToolField("The name of its text") Optional<String> text) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Way {
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(text, "text");
        }

        /**
         * Returns how much this way adds to the answer.
         *
         * @return the letters of its id, its title in every language and its text's name, and some for the rest
         */
        private int letters() {
            return 32 + this.outcome.length() + this.text.map(String::length).orElse(0)
                    + this.title.map(named -> named.text().length() + named.translations().values().stream()
                            .mapToInt(String::length).sum()).orElse(0);
        }
    }
}
