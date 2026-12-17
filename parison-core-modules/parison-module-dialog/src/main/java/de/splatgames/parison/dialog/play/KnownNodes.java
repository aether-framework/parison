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

import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.api.NodeKind;
import de.splatgames.parison.dialog.api.NodeKinds;
import de.splatgames.parison.dialog.api.Outcome;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.npc.api.speech.TextSlot;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The kinds of nodes of other modules that can be understood in one project.
 *
 * <p>A node of any other kind stays in the conversation as it is. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class KnownNodes {

    /**
     * How many ways a node of another module can have. With more it is treated like one that cannot be read.
     */
    public static final int MAX_WAYS = 64;

    /**
     * The kinds by what their nodes are stored as.
     */
    @NotNull
    @Unmodifiable
    private final Map<PayloadType, NodeKind> kinds;

    /**
     * Creates the collection.
     *
     * @param kinds the kinds; the first of a type counts
     */
    private KnownNodes(@NotNull final Iterable<? extends NodeKind> kinds) {
        final Map<PayloadType, NodeKind> known = new LinkedHashMap<>();
        kinds.forEach(kind -> known.putIfAbsent(kind.type(), kind));
        this.kinds = Collections.unmodifiableMap(known);
    }

    /**
     * Returns the kinds of a project.
     *
     * @param extensions what the modules of the project contribute
     * @return the kinds
     * @throws NullPointerException if {@code extensions} is {@code null}
     */
    @NotNull
    public static KnownNodes of(@NotNull final Extensions extensions) {
        return new KnownNodes(extensions.of(DialogApi.NODE_KINDS).stream().map(Contributed::extension).toList());
    }

    /**
     * Returns the kinds a service of this module told.
     *
     * @param kinds the kinds
     * @return them, by their types
     * @throws NullPointerException if {@code kinds} is {@code null}
     */
    @NotNull
    public static KnownNodes of(@NotNull final NodeKinds kinds) {
        return new KnownNodes(kinds.all());
    }

    /**
     * Returns every kind.
     *
     * @return the kinds, in the order the modules contribute them
     */
    @NotNull
    @Unmodifiable
    public Collection<NodeKind> all() {
        return this.kinds.values();
    }

    /**
     * Tells whether an enabled module has the kind of a node.
     *
     * @param payload the data of the node
     * @return whether its kind is known, whatever the data holds
     */
    public boolean isKnown(@NotNull final ContributedPayload payload) {
        return this.kinds.containsKey(payload.type());
    }

    /**
     * Asks the module of a node what the node does.
     *
     * <p>A module that fails over the data of its own node is treated like one that cannot read it, so that one broken
     * node never takes the rest of the conversation along.
     *
     * @param payload the data of the node
     * @return what it does, or empty if no enabled module knows it, its data cannot be read or it has more than
     *         {@value #MAX_WAYS} ways
     */
    @NotNull
    public Optional<Meaning> read(@NotNull final ContributedPayload payload) {
        final NodeKind kind = this.kinds.get(payload.type());
        if (kind == null) {
            return Optional.empty();
        }
        try {
            if (kind.nodeType().read(payload).isEmpty()) {
                return Optional.empty();
            }
            final Map<String, Outcome> outcomes = new LinkedHashMap<>();
            final List<Outcome> ways = kind.outcomes(payload);
            if (ways.size() > MAX_WAYS) {
                return Optional.empty();
            }
            ways.forEach(outcome -> outcomes.putIfAbsent(outcome.id(), outcome));
            return Optional.of(new Meaning(List.copyOf(outcomes.values()), kind.changes(payload),
                    kind.whyUnknown(payload), kind.texts(payload)));
        } catch (final RuntimeException | LinkageError | StackOverflowError failure) {
            return Optional.empty();
        }
    }

    /**
     * Counts the kinds.
     *
     * @return {@code KnownNodes[n kinds]}
     */
    @NotNull
    @Override
    public String toString() {
        return "KnownNodes[" + this.kinds.size() + " kinds]";
    }

    /**
     * What a node of another module does.
     *
     * @param outcomes   the ways it can go, each id once; none if no nodes lie inside
     * @param changes    what it changes by itself, or empty if nobody knows
     * @param whyUnknown why nobody knows, in the words of the module
     * @param texts      the texts it has
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Meaning(@NotNull @Unmodifiable List<Outcome> outcomes,
                          @NotNull Optional<List<Effect>> changes,
                          @NotNull Optional<LocalizedText> whyUnknown,
                          @NotNull @Unmodifiable List<TextSlot> texts) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Meaning {
            outcomes = List.copyOf(outcomes);
            Objects.requireNonNull(changes, "changes");
            Objects.requireNonNull(whyUnknown, "whyUnknown");
            texts = List.copyOf(texts);
        }
    }
}
