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
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * How large a conversation may be.
 *
 * <p>What is sent is measured before any of it is read, so that nothing too large is ever worked on.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogLimits {

    /**
     * How many nodes a conversation may have.
     */
    public static final int MAX_NODES = 2_000;

    /**
     * How many answers a choice may have.
     */
    public static final int MAX_ANSWERS = 8;

    /**
     * How deep nodes may lie in each other, the top being 1.
     */
    public static final int MAX_DEPTH = 8;

    /**
     * How many changes a node or an answer may have.
     */
    public static final int MAX_CHANGES = 100;

    /**
     * How many picks may be sent.
     */
    static final int MAX_PICKS = 1_000;

    /**
     * How many values may be sent in one thing.
     */
    static final int MAX_VALUES = 200_000;

    /**
     * How much may be assumed about the world.
     */
    static final int MAX_ASSUMED = 2_000;

    /**
     * How many letters the ways of the nodes of other modules may fill in one answer.
     */
    static final int MAX_WAY_LETTERS = 2_000_000;

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private DialogLimits() {
    }

    /**
     * Checks how much was picked.
     *
     * @param picks how many picks were sent
     * @throws TooLargeException if it is too much
     */
    static void checkPicks(final int picks) {
        if (picks > MAX_PICKS) {
            throw new TooLargeException("This play has " + number(picks) + " picks. Up to " + number(MAX_PICKS)
                    + " can be played; start again, or start further down");
        }
    }

    /**
     * Checks something that was sent before it is read.
     *
     * @param sent the JSON of the conversation or of what is assumed
     * @throws TooLargeException if it is too much
     */
    static void checkSent(@NotNull final JsonNode sent) {
        checkNodes(sent.path("nodes").size());
        final Deque<JsonNode> open = new ArrayDeque<>();
        open.add(sent);
        int values = 0;
        // Not by recursion, which something deep enough would break.
        while (!open.isEmpty()) {
            values += 1 + open.getLast().size();
            if (values > MAX_VALUES) {
                throw new TooLargeException("This dialog holds more than " + number(MAX_VALUES)
                        + " values. Split it into several dialogs");
            }
            open.removeLast().forEach(open::add);
        }
    }

    /**
     * Checks what is assumed about the world.
     *
     * @param world what is assumed
     * @throws TooLargeException if it is too much
     */
    static void check(@NotNull final WorldOverride world) {
        final int assumed = world.flags().size() + world.variables().size() + world.inputs().size()
                + world.facts().size();
        if (assumed > MAX_ASSUMED) {
            throw new TooLargeException("These are " + number(assumed) + " assumptions about the world. Up to "
                    + number(MAX_ASSUMED) + " can be played with");
        }
    }

    /**
     * Checks how many nodes a conversation has, how many answers its choices, and how much each changes.
     *
     * @param dialog the conversation
     * @throws TooLargeException if it is too large
     */
    static void check(@NotNull final DialogDocument dialog) {
        checkNodes(dialog.nodes().size());
        for (final DialogNode node : dialog.nodes()) {
            if (node.body() instanceof NodeBody.Asked(var choice)) {
                if (choice.answers().size() > MAX_ANSWERS) {
                    throw new TooLargeException("A choice of this dialog has " + number(choice.answers().size())
                            + " answers. Up to " + MAX_ANSWERS + " can be played; move some into a second choice");
                }
                choice.answers().forEach(answer -> checkChanges(answer.effects().size()));
            } else if (node.body() instanceof NodeBody.Changes(var effects)) {
                checkChanges(effects.size());
            }
        }
    }

    /**
     * Checks how much one node or one answer changes.
     *
     * @param changes how many changes it has
     * @throws TooLargeException if there are too many
     */
    private static void checkChanges(final int changes) {
        if (changes > MAX_CHANGES) {
            throw new TooLargeException("One node of this dialog changes " + number(changes) + " things. Up to "
                    + MAX_CHANGES + " can be played; spread them over several nodes");
        }
    }

    /**
     * Checks how deep the nodes of a conversation lie in each other.
     *
     * @param nodes the nodes that have a place
     * @throws TooLargeException if one lies too deep
     */
    static void checkDepth(@NotNull final Collection<Outline.Node> nodes) {
        if (nodes.stream().anyMatch(node -> node.depth() > MAX_DEPTH)) {
            throw new TooLargeException("The nodes of this dialog lie more than " + MAX_DEPTH
                    + " levels deep. Move the inner ones up, or behind a jump");
        }
    }

    /**
     * Checks how many nodes a conversation has.
     *
     * @param nodes how many there are
     * @throws TooLargeException if there are too many
     */
    private static void checkNodes(final int nodes) {
        if (nodes > MAX_NODES) {
            throw new TooLargeException("This dialog has " + number(nodes) + " nodes. Up to " + number(MAX_NODES)
                    + " can be played; split it into several dialogs");
        }
    }

    /**
     * Writes a number for a person.
     *
     * @param value the number
     * @return its digits in groups, the same on every server
     */
    @NotNull
    private static String number(final long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }
}
