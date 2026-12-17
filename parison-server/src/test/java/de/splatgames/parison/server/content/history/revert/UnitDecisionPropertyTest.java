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

package de.splatgames.parison.server.content.history.revert;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Checks the rule that decides each unit of an agent undo against a model that replays the unit's history.
 *
 * <p>Random histories of one unit are written by the agent inside and outside the window, by its own person, by
 * another person and by another agent of the same person. The model replays them and states what an undo must leave:
 * the value before the agent's last uninterrupted run when the agent wrote last within the window, and the current
 * value otherwise. The decision must agree, must never change a unit someone else wrote last, and a second decision
 * after the undo was written must change nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitDecisionPropertyTest {

    /**
     * The node factory.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The person behind the agent.
     */
    private static final UUID PERSON = UUID.nameUUIDFromBytes("person".getBytes(StandardCharsets.UTF_8));

    /**
     * Another person.
     */
    private static final UUID OTHER = UUID.nameUUIDFromBytes("other".getBytes(StandardCharsets.UTF_8));

    /**
     * The agent's connection.
     */
    private static final Attribution AGENT = new Attribution(UUID.nameUUIDFromBytes(
            "agent".getBytes(StandardCharsets.UTF_8)), "Bot", UUID.randomUUID());

    /**
     * Another agent of the same person.
     */
    private static final Attribution SECOND = new Attribution(UUID.nameUUIDFromBytes(
            "second".getBytes(StandardCharsets.UTF_8)), "Other", UUID.randomUUID());

    /**
     * The start of the time line.
     */
    private static final Instant START = Instant.parse("2026-12-05T08:00:00Z");

    /**
     * Returns the seeds: the first four in the gate, all in the long run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(4, LongStream.rangeClosed(1, 40).toArray());
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("an undo puts back exactly the agent's untouched run and nothing anyone wrote later")
    void decisionsAgreeWithTheModel(final long seed) {
        final ChaosRun run = new ChaosRun("unit decisions", seed);
        for (int unit = 0; unit < 300; unit++) {
            final List<UnitWrite> writes = new ArrayList<>();
            JsonNode value = run.chance(0.3) ? null : NODES.numberNode(run.below(4));
            Instant at = START;
            final int length = run.below(8);
            for (int index = 0; index < length; index++) {
                at = at.plus(Duration.ofMinutes(run.below(30)));
                final JsonNode next = run.chance(0.15) ? null : NODES.numberNode(run.below(5));
                if (same(value, next)) {
                    continue;
                }
                final int who = run.below(4);
                writes.add(new UnitWrite(who == 1 ? OTHER : PERSON, who == 0 ? AGENT : who == 3 ? SECOND
                        : Attribution.NONE, at, value, next, false));
                value = next;
            }
            final Instant since = START.plus(Duration.ofMinutes(run.below(120)));
            final JsonNode current = value;
            final UnitDecision decision = UnitDecision.decide(writes, current, AGENT.connectionId(), PERSON, since);
            final JsonNode expected = model(writes, current, since);
            final JsonNode after = decision instanceof final UnitDecision.Undo undo ? undo.target() : current;
            final int number = unit;
            run.step("unit " + unit + " " + writes + " since " + since + " decided " + decision);
            run.require(same(after, expected), () -> "unit " + number + " ends as " + after + ", the model says "
                    + expected);
            run.require(writes.isEmpty() || writes.getLast().by(AGENT.connectionId(), PERSON, since)
                    || !(decision instanceof UnitDecision.Undo), () -> "someone else wrote last, yet it is undone");
            if (decision instanceof final UnitDecision.Undo undo) {
                assertThat(same(undo.agents(), current)).isTrue();
                final List<UnitWrite> undone = new ArrayList<>(writes);
                undone.add(new UnitWrite(PERSON, Attribution.NONE, at.plusSeconds(1), current, undo.target(),
                        false));
                run.require(UnitDecision.decide(undone, undo.target(), AGENT.connectionId(), PERSON, since)
                        == UnitDecision.Skip.INSTANCE, () -> "a second undo changes something");
            }
        }
    }

    @Test
    @DisplayName("a value too large to keep is never put back, and the agent's write is named")
    void unknownValueIsLeft() {
        final UnitWrite write = new UnitWrite(PERSON, AGENT, START, null, NODES.numberNode(1), true);
        assertThat(UnitDecision.decide(List.of(write), NODES.numberNode(1), AGENT.connectionId(), PERSON, START))
                .isEqualTo(new UnitDecision.Leave(write));
    }

    @Test
    @DisplayName("another person's request finds nothing of the agent to undo")
    void otherPersonFindsNothing() {
        final UnitWrite write = new UnitWrite(PERSON, AGENT, START, null, NODES.numberNode(1), false);
        assertThat(UnitDecision.decide(List.of(write), NODES.numberNode(1), AGENT.connectionId(), OTHER, START))
                .isEqualTo(UnitDecision.Skip.INSTANCE);
    }

    /**
     * Replays a history and says what the unit must hold after an undo.
     *
     * @param writes  the writes, oldest first
     * @param current the value now
     * @param since   the start of the window
     * @return the value after the undo
     */
    @Nullable
    private static JsonNode model(@NotNull final List<UnitWrite> writes,
                                  @Nullable final JsonNode current,
                                  @NotNull final Instant since) {
        // Walk back from the end over the agent's writes in the window; the first other write stops the walk.
        JsonNode before = current;
        boolean agentLast = false;
        for (int index = writes.size() - 1; index >= 0; index--) {
            final UnitWrite write = writes.get(index);
            final boolean agents = AGENT.connectionId().equals(write.attribution().connectionId())
                    && PERSON.equals(write.person()) && !write.at().isBefore(since);
            if (!agents) {
                break;
            }
            agentLast = true;
            before = write.before();
        }
        return agentLast ? before : current;
    }

    /**
     * Compares two values, absent included.
     *
     * @param left  one value
     * @param right the other
     * @return {@code true} if both are absent or equal
     */
    private static boolean same(@Nullable final JsonNode left, @Nullable final JsonNode right) {
        return left == null ? right == null : left.equals(right);
    }
}
