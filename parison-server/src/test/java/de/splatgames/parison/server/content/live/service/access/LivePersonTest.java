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

package de.splatgames.parison.server.content.live.service.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks how a live person tells a person from an agent acting for them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LivePersonTest {

    @Test
    @DisplayName("a person is their own participant, without an agent")
    void person() {
        final UUID id = UUID.randomUUID();
        final LivePerson person = new LivePerson(id, "ada", "Ada");

        assertThat(person.participant()).isEqualTo(id);
        assertThat(person.agent()).isNull();
    }

    @Test
    @DisplayName("an agent is its connection, never the person's second tab")
    void agent() {
        final UUID id = UUID.randomUUID();
        final LiveAgent agent = new LiveAgent(UUID.randomUUID(), "Claude", false);
        final LivePerson viaAgent = new LivePerson(id, "ada", "Ada", agent.connectionId(), agent);

        assertThat(viaAgent.participant()).isNotEqualTo(id).isEqualTo(agent.connectionId());
        assertThatThrownBy(() -> new LivePerson(id, "ada", "Ada", id, agent))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LivePerson(id, "ada", "Ada", UUID.randomUUID(), null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
