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

package de.splatgames.parison.dialog.example;

import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.Within;
import de.splatgames.parison.dialog.play.DialogLimits;
import de.splatgames.parison.npc.api.speech.Participant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One copy of an example added to a conversation: the conversation with the example's steps after its own, and the
 * example's words in one language.
 *
 * <p>The conversation's own steps, cast and key stay as they were. The example's steps get ids no step of the
 * conversation has or ever had, so copying twice gives two copies side by side, and a copy made after an earlier one
 * was deleted never takes over the words Translation keeps set aside for the deleted steps. Its speaker joins the
 * cast unless an extra of that name is already in it, and the player is the conversation's player if it has one.
 *
 * @param dialog the conversation with the copy
 * @param texts  the copy's words by text name, in the language asked for
 * @param added  the ids of the copied steps, in stored order
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ExampleCopy(@NotNull DialogDocument dialog,
                   @NotNull @Unmodifiable Map<String, String> texts,
                   @NotNull @Unmodifiable List<String> added) {

    /**
     * The number of letters and digits after the underscore of an ending made of chance: about two billion endings.
     */
    private static final int TAIL_LENGTH = 6;

    /**
     * Adds a copy of an example to a conversation.
     *
     * @param target   the conversation
     * @param example  the example
     * @param language the language tag of the words; English for a language the example is not written in
     * @param tails    the endings to try on the example's ids, in turn, until one gives ids the conversation does not
     *                 use; each is empty or an underscore followed by small letters and digits
     * @return the copy
     * @throws IllegalStateException if the conversation would have more steps than a conversation may have
     */
    @NotNull
    static ExampleCopy into(@NotNull final DialogDocument target, @NotNull final DialogExample example,
                            @NotNull final String language, @NotNull final Supplier<String> tails) {
        final List<DialogNode> nodes = example.nodes();
        if (target.nodes().size() + nodes.size() > DialogLimits.MAX_NODES) {
            throw new IllegalStateException("The conversation has too many steps for the example");
        }
        final Set<String> taken = new HashSet<>();
        // A step lying in a step that is gone, or a jump to one, must not end up in the copy.
        target.nodes().forEach(node -> {
            taken.add(node.id());
            node.in().ifPresent(in -> taken.add(in.node()));
            if (node.body() instanceof NodeBody.Jump(var to)) {
                taken.add(to);
            }
        });
        final String suffix = Stream.generate(tails).filter(tail -> nodes.stream()
                .noneMatch(node -> taken.contains(node.id() + tail))).findFirst().orElseThrow();
        final List<Participant> cast = new ArrayList<>(target.cast());
        final Set<String> people = new HashSet<>();
        cast.forEach(participant -> people.add(participant.id()));
        final String name = example.speaker().in(language);
        final String speaker = cast.stream().filter(each -> each.extra().filter(name::equals).isPresent())
                .findFirst().map(Participant::id).orElseGet(() -> {
                    final String id = free(DialogExample.SPEAKER, Predicate.not(people::contains));
                    cast.add(Participant.extra(id, name));
                    people.add(id);
                    return id;
                });
        final String player = cast.stream().filter(Participant::isPlayer).findFirst().map(Participant::id)
                .orElseGet(() -> {
                    final String id = free(DialogExample.PLAYER, Predicate.not(people::contains));
                    cast.add(Participant.player(id));
                    return id;
                });
        final List<DialogNode> all = new ArrayList<>(target.nodes());
        final List<String> added = new ArrayList<>();
        for (final DialogNode node : nodes) {
            final NodeBody body = switch (node.body()) {
                case NodeBody.Said(var line) -> new NodeBody.Said(line.toBuilder().speaker(line.speaker()
                        .filter(DialogExample.PLAYER::equals).map(ignored -> player).orElse(speaker)).build());
                case NodeBody.Jump(var to) -> new NodeBody.Jump(to + suffix);
                default -> node.body();
            };
            all.add(new DialogNode(node.id() + suffix, node.in().map(in -> Within.of(in.node() + suffix,
                    in.outcome())), node.name(), body, node.unknown()));
            added.add(node.id() + suffix);
        }
        final Map<String, String> texts = new LinkedHashMap<>();
        example.texts().forEach((slot, words) -> {
            final int end = slot.indexOf('.', 2);
            texts.put(end < 0 ? slot + suffix : slot.substring(0, end) + suffix + slot.substring(end),
                    words.in(language));
        });
        return new ExampleCopy(new DialogDocument(target.key(), target.note(), cast, target.unread(), all,
                target.unknown()), Map.copyOf(texts), List.copyOf(added));
    }

    /**
     * Returns endings made of chance, so that the steps of a copy are named unlike those of every earlier copy, even
     * of one that was deleted and whose words Translation still keeps set aside under the old names.
     *
     * @param random the source of chance
     * @return a supplier of endings such as {@code _k3x9qa}
     */
    @NotNull
    static Supplier<String> randomTails(@NotNull final RandomGenerator random) {
        return () -> {
            final StringBuilder tail = new StringBuilder("_");
            for (int i = 0; i < TAIL_LENGTH; i++) {
                tail.append(Character.forDigit(random.nextInt(Character.MAX_RADIX), Character.MAX_RADIX));
            }
            return tail.toString();
        };
    }

    /**
     * Returns the first of {@code base}, {@code base_2}, {@code base_3} and so on that is free.
     *
     * @param base the start
     * @param free whether a candidate is free
     * @return the first free candidate
     */
    @NotNull
    private static String free(@NotNull final String base, @NotNull final Predicate<String> free) {
        if (free.test(base)) {
            return base;
        }
        int number = 2;
        while (!free.test(base + "_" + number)) {
            number++;
        }
        return base + "_" + number;
    }
}
