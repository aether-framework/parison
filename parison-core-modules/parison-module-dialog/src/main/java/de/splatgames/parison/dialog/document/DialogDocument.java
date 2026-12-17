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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.api.document.DialogAnswer;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.npc.api.speech.TextSlot;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * One conversation. What is said is not part of it: the texts lie in Translation, under names made from the ids.
 *
 * <p>Refused is only what has no meaning at all: a malformed id or one used twice, and a name, a note, a place or a
 * list that is something else. A node or a participant this version cannot read is kept as it is. A node in a
 * container that is gone, a jump to nowhere or a line of somebody who left the cast is a finding for a check and never
 * blocks a save.
 *
 * @param key     the name the game knows the conversation by; empty until somebody gives one
 * @param note    where and when the conversation happens, for translators
 * @param cast    who takes part
 * @param unread  who else takes part, but cannot be read by this version, in the order of their places
 * @param nodes   the nodes; the order in the list is the order inside each container
 * @param unknown the fields this version does not know, which are kept
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DialogDocument(@NotNull String key,
                             @NotNull Optional<String> note,
                             @NotNull @Unmodifiable List<Participant> cast,
                             @NotNull @Unmodifiable List<UnreadParticipant> unread,
                             @NotNull @Unmodifiable List<DialogNode> nodes,
                             @NotNull @Unmodifiable Map<String, JsonNode> unknown) implements Dialog {

    /**
     * The codec. Fields and kinds of nodes this version does not know are read and written back.
     */
    @NotNull
    public static final Codec<DialogDocument> CODEC = new DocumentJson();

    /**
     * Creates a conversation.
     *
     * @param key     the name the game knows the conversation by; empty until somebody gives one
     * @param note    where and when the conversation happens, for translators
     * @param cast    who takes part
     * @param unread  who else takes part, but cannot be read by this version, in the order of their places
     * @param nodes   the nodes; the order in the list is the order inside each container
     * @param unknown the fields this version does not know, which are kept
     * @throws NullPointerException     if an argument is or holds {@code null}
     * @throws IllegalArgumentException if two participants or two nodes have the same id
     */
    public DialogDocument {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(note, "note");
        cast = List.copyOf(cast);
        unread = List.copyOf(unread);
        nodes = List.copyOf(nodes);
        unknown = DocumentJson.copy(unknown);
        requireUnique("participants", Stream.concat(cast.stream().map(Participant::id),
                unread.stream().map(UnreadParticipant::id)).toList());
        requireUnique("nodes", nodes.stream().map(DialogNode::id).toList());
    }

    /**
     * Returns who says at least one line.
     *
     * @return those participants in the order of the cast, each once
     */
    @NotNull
    @Override
    @Unmodifiable
    public List<Participant> speakers() {
        final Set<String> speaking = new HashSet<>();
        for (final DialogNode node : this.nodes) {
            if (node.body() instanceof NodeBody.Said(final Line line)) {
                line.speaker().ifPresent(speaking::add);
            }
        }
        return this.cast.stream().filter(participant -> speaking.contains(participant.id())).toList();
    }

    /**
     * Returns everything the player can answer.
     *
     * @return the answers of every choice, in the order of the nodes and the answers; of a choice that cannot be read
     *         as a whole those that can
     */
    @NotNull
    @Override
    @Unmodifiable
    public List<DialogAnswer> answers() {
        final Optional<String> player = this.cast.stream().filter(Participant::isPlayer).map(Participant::id)
                .findFirst();
        final List<DialogAnswer> answers = new ArrayList<>();
        for (final DialogNode node : this.nodes) {
            final List<Answer> offered = switch (node.body()) {
                case NodeBody.Asked(final Choice choice) -> choice.answers();
                case NodeBody.Unknown(final ObjectNode raw) -> DocumentJson.readableAnswers(raw);
                default -> List.of();
            };
            for (final Answer answer : offered) {
                final TextSlot.Builder text = TextSlot.builder(TextNames.ofAnswer(node.id(), answer.id()));
                player.ifPresent(text::speaker);
                answers.add(DialogAnswer.of(node.id(), answer, text.build()));
            }
        }
        return List.copyOf(answers);
    }

    /**
     * Makes the content of a new conversation.
     *
     * @return a conversation without a name, a cast or nodes
     */
    @NotNull
    static DialogDocument fresh() {
        return new DialogDocument("", Optional.empty(), List.of(), List.of(), List.of(), Map.of());
    }

    /**
     * Refuses ids that repeat.
     *
     * @param what what the ids belong to, for the message
     * @param ids  the ids
     * @throws IllegalArgumentException if an id is used twice
     */
    private static void requireUnique(@NotNull final String what, @NotNull final List<String> ids) {
        final Set<String> seen = new HashSet<>();
        for (final String id : ids) {
            if (!seen.add(id)) {
                throw new IllegalArgumentException("Two " + what + " have the id \"" + id + "\"");
            }
        }
    }
}
