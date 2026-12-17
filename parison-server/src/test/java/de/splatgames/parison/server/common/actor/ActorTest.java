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

package de.splatgames.parison.server.common.actor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.testing.AgentFixtures;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks who an actor is: a person alone, or an agent acting for them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ActorTest {

    @Test
    @DisplayName("a person alone is their own participant; an agent is its connection")
    void participants() {
        final UserEntity ada = AgentFixtures.person("ada");
        final AgentRef claude = AgentFixtures.agent("Claude");

        assertThat(Actor.of(ada).isAgent()).isFalse();
        assertThat(Actor.of(ada).participant()).isEqualTo(ada.id());
        assertThat(AgentFixtures.actor(ada, claude).isAgent()).isTrue();
        assertThat(AgentFixtures.actor(ada, claude).participant()).isEqualTo(claude.connectionId());
    }

    @Test
    @DisplayName("an agent reference takes a call and refuses a blank name")
    void agentReference() {
        final UUID call = UUID.randomUUID();
        final AgentRef claude = AgentFixtures.agent("Claude");

        assertThat(claude.callId()).isNull();
        assertThat(claude.withCall(call).callId()).isEqualTo(call);
        assertThat(claude.withCall(call).connectionId()).isEqualTo(claude.connectionId());
        assertThatThrownBy(() -> new AgentRef(UUID.randomUUID(), " ", false, "c", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Actor(null, claude)).isInstanceOf(NullPointerException.class);
    }
}
