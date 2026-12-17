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
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;

/**
 * Makes up conversations: nested, with jumps anywhere, kinds nobody knows, and nodes whose container is gone or lies in
 * them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RandomTalk {

    /**
     * Where the numbers come from.
     */
    @NotNull
    private final Random random;

    /**
     * Whether a condition is never certain and no answer is given only once, so that each way can be taken each time.
     */
    private final boolean open;

    /**
     * Creates a source of conversations.
     *
     * @param random where the numbers come from
     * @param open   whether each way shall be possible each time
     */
    public RandomTalk(@NotNull final Random random, final boolean open) {
        this.random = random;
        this.open = open;
    }

    /**
     * Makes up a conversation.
     *
     * @param most how many nodes it has at most
     * @return the conversation
     */
    @NotNull
    public DialogDocument dialog(final int most) {
        final int size = 1 + this.random.nextInt(most);
        final List<DialogNode> nodes = new ArrayList<>(IntStream.range(0, size)
                .mapToObj(number -> this.node("n" + number, size)).toList());
        for (int index = 0; index < size; index++) {
            if (this.random.nextInt(10) < 6) {
                // Mostly inside an earlier one, sometimes inside any, itself and one that is gone included.
                final int around = this.random.nextInt(8) > 0 ? this.random.nextInt(Math.max(1, index))
                        : this.random.nextInt(size + 1);
                final String way = List.of("then", "otherwise", "a", "b", "c", "w0", "w1").get(this.random.nextInt(7));
                nodes.set(index, nodes.get(index).within(Talk.in("n" + around, way)));
            }
        }
        if (this.random.nextInt(3) == 0) {
            Collections.shuffle(nodes, this.random);
        }
        return Talk.dialog(nodes);
    }

    /**
     * Makes up a node.
     *
     * @param id   its id
     * @param size how many nodes there are
     * @return the node
     */
    @NotNull
    private DialogNode node(@NotNull final String id, final int size) {
        return switch (this.random.nextInt(16)) {
            case 0, 1, 2, 3 -> Talk.line(id);
            case 4, 5, 6 -> Talk.choice(id, List.of("a", "b", "c").subList(0, this.random.nextInt(4)).stream()
                    .map(this::answer).toArray(Answer[]::new));
            case 7, 8, 9 -> Talk.when(id, this.condition(2));
            case 10, 11 -> Talk.jump(id, "n" + this.random.nextInt(size + 1));
            case 12 -> this.random.nextBoolean() ? Talk.changes(id, Talk.set(this.random.nextInt(3),
                    this.random.nextBoolean())) : Talk.changes(id, Talk.earn(1));
            case 13 -> this.random.nextBoolean() ? Talk.end(id) : Talk.call(id);
            case 14 -> Talk.gate(id, this.random.nextInt(4) - 1, this.random.nextBoolean());
            default -> switch (this.random.nextInt(3)) {
                case 0 -> Talk.script(id);
                case 1 -> Talk.gone(id);
                default -> Talk.unknown(id);
            };
        };
    }

    /**
     * Makes up an answer.
     *
     * @param id its id
     * @return the answer
     */
    @NotNull
    private Answer answer(@NotNull final String id) {
        final Answer.Builder answer = Answer.builder(id).once(!this.open && this.random.nextInt(4) == 0);
        if (this.random.nextInt(3) == 0) {
            answer.when(this.condition(1));
        }
        if (this.random.nextInt(3) == 0) {
            answer.effects(List.of(Talk.set(this.random.nextInt(3), this.random.nextBoolean())));
        }
        return answer.build();
    }

    /**
     * Makes up a condition.
     *
     * @param depth how deep it may be
     * @return the condition
     */
    @NotNull
    private Condition condition(final int depth) {
        if (this.open) {
            return switch (this.random.nextInt(6)) {
                case 0 -> Condition.ALWAYS;
                case 1 -> new Condition.Not(Condition.ALWAYS);
                default -> Talk.MAYBE;
            };
        }
        if (depth == 0 || this.random.nextInt(3) > 0) {
            return this.random.nextInt(5) == 0 ? Talk.MAYBE : Talk.is(this.random.nextInt(3));
        }
        final List<Condition> parts = IntStream.range(0, this.random.nextInt(3))
                .mapToObj(part -> this.condition(depth - 1)).toList();
        return switch (this.random.nextInt(3)) {
            case 0 -> new Condition.All(parts);
            case 1 -> new Condition.Any(parts);
            default -> new Condition.Not(this.condition(depth - 1));
        };
    }
}
