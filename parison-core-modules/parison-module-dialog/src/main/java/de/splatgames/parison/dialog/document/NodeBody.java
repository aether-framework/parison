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

import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.node.ObjectNode;

/**
 * What a node of a conversation does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface NodeBody {

    /**
     * Someone says something. The text lies in Translation, under a name made from the node's id.
     *
     * @param line who says it, and how
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Said(@NotNull Line line) implements NodeBody {

        /**
         * Creates a spoken line.
         *
         * @param line who says it, and how
         * @throws NullPointerException if {@code line} is {@code null}
         */
        public Said {
            Objects.requireNonNull(line, "line");
        }
    }

    /**
     * The player chooses an answer. What follows an answer are the nodes that lie in it.
     *
     * @param choice the answers
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Asked(@NotNull Choice choice) implements NodeBody {

        /**
         * Creates a choice.
         *
         * @param choice the answers
         * @throws NullPointerException if {@code choice} is {@code null}
         */
        public Asked {
            Objects.requireNonNull(choice, "choice");
        }
    }

    /**
     * Part of the conversation happens only under a condition. The nodes lie in {@link Within#THEN} or
     * {@link Within#OTHERWISE}.
     *
     * @param when the condition
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record IfBlock(@NotNull Condition when) implements NodeBody {

        /**
         * Creates a conditional block.
         *
         * @param when the condition
         * @throws NullPointerException if {@code when} is {@code null}
         */
        public IfBlock {
            Objects.requireNonNull(when, "when");
        }
    }

    /**
     * The game remembers something.
     *
     * @param effects the changes, in the order they are applied
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Changes(@NotNull @Unmodifiable List<Effect> effects) implements NodeBody {

        /**
         * Creates the changes.
         *
         * @param effects the changes, in the order they are applied
         * @throws NullPointerException if {@code effects} is or holds {@code null}
         */
        public Changes {
            effects = List.copyOf(effects);
        }
    }

    /**
     * The conversation goes on at another node, which may come earlier.
     *
     * @param target the id of that node; one that is gone is no fault of the document
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Jump(@NotNull String target) implements NodeBody {

        /**
         * Creates a jump.
         *
         * @param target the id of that node; one that is gone is no fault of the document
         * @throws NullPointerException if {@code target} is {@code null}
         */
        public Jump {
            Objects.requireNonNull(target, "target");
        }
    }

    /**
     * The conversation starts a document of another module, such as a cutscene.
     *
     * @param scene the document
     * @param waits whether the conversation waits until it is over
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Calls(@NotNull DocumentRef scene, boolean waits) implements NodeBody {

        /**
         * Creates a call.
         *
         * @param scene the document
         * @param waits whether the conversation waits until it is over
         * @throws NullPointerException if {@code scene} is {@code null}
         */
        public Calls {
            Objects.requireNonNull(scene, "scene");
        }
    }

    /**
     * Something another module brought, described by the {@link de.splatgames.parison.dialog.api.NodeKind} with the
     * same type. The payload is kept as it is when that module is missing.
     *
     * @param payload the node's data, which belongs to that module
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Added(@NotNull ContributedPayload payload) implements NodeBody {

        /**
         * Creates a node of another module.
         *
         * @param payload the node's data, which belongs to that module
         * @throws NullPointerException if {@code payload} is {@code null}
         */
        public Added {
            Objects.requireNonNull(payload, "payload");
        }
    }

    /**
     * The conversation ends here.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record End() implements NodeBody {
    }

    /**
     * A body this version cannot read, because its kind is newer or its fields have another form. It is written back
     * as it was read.
     *
     * @param raw every field of the node except its id, its place and its name; the kind included, if there is one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Unknown(@NotNull ObjectNode raw) implements NodeBody {

        /**
         * Creates an unknown body from a copy of its fields.
         *
         * @param raw every field of the node except its id, its place and its name; the kind included, if there is one
         * @throws NullPointerException if {@code raw} is {@code null}
         */
        public Unknown {
            raw = raw.deepCopy();
        }

        /**
         * Returns the fields.
         *
         * @return a copy, which the caller may change
         */
        @NotNull
        @Override
        public ObjectNode raw() {
            return this.raw.deepCopy();
        }
    }
}
