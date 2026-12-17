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

package de.splatgames.parison.server.platform.mcp.content.cursor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.testing.AgentFixtures;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * A sealed cursor opens for exactly the person, connection and kind of list it was sealed for, by the server run that
 * sealed it, and for nothing else: not for another agent of the same person, another person, another list, a changed
 * position or a changed seal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CursorSealTest {

    /**
     * Returns the seeds of the property.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return LongStream.rangeClosed(1, 200);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a cursor opens for its own agent and kind only, and any change to it is refused")
    void bound(final long seed) {
        final Random random = new Random(seed);
        final CursorSeal seal = new CursorSeal();
        final UserEntity aiko = AgentFixtures.person("aiko");
        final UserEntity jonas = AgentFixtures.person("jonas");
        final Actor agent = AgentFixtures.actor(aiko, AgentFixtures.agent("Claude"));
        final Actor sibling = AgentFixtures.actor(aiko, AgentFixtures.agent("Lektor-Bot"));
        final Actor stranger = AgentFixtures.actor(jonas, AgentFixtures.agent("Claude"));
        final String position = Integer.toString(random.nextInt(100_000)) + (random.nextBoolean() ? "|ja|ü" : "");
        final String cursor = seal.seal(agent, "resources", position);

        assertThat(seal.open(agent, "resources", cursor)).contains(position);
        assertThat(seal.open(agent, "resources", null)).isEmpty();
        assertThatThrownBy(() -> seal.open(sibling, "resources", cursor)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> seal.open(stranger, "resources", cursor))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> seal.open(agent, "documents", cursor)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CursorSeal().open(agent, "resources", cursor))
                .as("a restart forgets every cursor").isInstanceOf(IllegalArgumentException.class);
        final char[] changed = cursor.toCharArray();
        final int at = random.nextInt(changed.length);
        changed[at] = changed[at] == 'A' ? 'B' : 'A';
        final String tampered = new String(changed);
        if (!tampered.equals(cursor)) {
            assertThatThrownBy(() -> seal.open(agent, "resources", tampered))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName("malformed cursors are refused without a hint of why")
    void malformed() {
        final CursorSeal seal = new CursorSeal();
        final Actor agent = AgentFixtures.actor(AgentFixtures.person("aiko"), AgentFixtures.agent("Claude"));
        for (final String cursor : new String[] {"", ".", "abc", "a.b.c", "%%.%%", "x".repeat(2000)}) {
            assertThatThrownBy(() -> seal.open(agent, "resources", cursor)).as(cursor)
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("Unknown cursor; start again without one");
        }
        assertThatThrownBy(() -> seal.seal(Actor.of(AgentFixtures.person("aiko")), "resources", "0"))
                .as("only agents get cursors").isInstanceOf(IllegalArgumentException.class);
    }
}
