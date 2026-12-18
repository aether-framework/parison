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

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.testing.AgentFixtures;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Checks which agent a write names: the bound actor's, else the sign-in's, and only for the person who acts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ActingAsTest {

    /**
     * The person who acts.
     */
    private static final UserEntity ADA = AgentFixtures.person("ada");

    /**
     * Another person.
     */
    private static final UserEntity BEN = AgentFixtures.person("ben");

    /**
     * Clears the sign-in after each test.
     */
    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("without a binding or a sign-in no row names an agent")
    void nothingWithoutActor() {
        assertThat(ActingAs.bound()).isEmpty();
        assertThat(ActingAs.agentFor(ADA.id())).isNull();
        assertThat(ActingAs.agentFor(null)).isNull();
        assertThat(Attribution.forPerson(ADA.id())).isEqualTo(Attribution.NONE);
    }

    @Test
    @DisplayName("a bound agent names itself on its person's rows only, and ends with the binding")
    void boundAgent() {
        final AgentRef claude = AgentFixtures.agent("Claude").withCall(UUID.randomUUID());
        ActingAs.run(new Actor(ADA, claude), () -> {
            assertThat(ActingAs.agentFor(ADA.id())).isEqualTo(claude);
            assertThat(ActingAs.agentFor(BEN.id())).isNull();
            assertThat(ActingAs.agentFor(null)).isNull();
            assertThat(Attribution.forPerson(ADA.id())).isEqualTo(Attribution.of(claude));
        });
        assertThat(ActingAs.agentFor(ADA.id())).isNull();
        assertThat(ActingAs.call(new Actor(ADA, claude), () -> ActingAs.agentFor(ADA.id()))).isEqualTo(claude);
    }

    @Test
    @DisplayName("a binding wins over the sign-in, even a person alone over a signed-in agent")
    void bindingWins() {
        final AgentRef claude = AgentFixtures.agent("Claude");
        signIn(ADA, carrier(ADA, claude));
        assertThat(ActingAs.agentFor(ADA.id())).isEqualTo(claude);
        ActingAs.run(Actor.of(ADA), () -> assertThat(ActingAs.agentFor(ADA.id())).isNull());
        final AgentRef lektor = AgentFixtures.agent("Lektor");
        ActingAs.run(new Actor(ADA, lektor), () -> assertThat(ActingAs.agentFor(ADA.id())).isEqualTo(lektor));
    }

    @Test
    @DisplayName("the sign-in carries the agent on the authentication, its details or its principal")
    void carrierPlaces() {
        final AgentRef claude = AgentFixtures.agent("Claude");
        final AgentCarrier carrier = carrier(ADA, claude);
        for (final Authentication authentication : List.of(new CarryingToken(ADA, carrier), details(ADA, carrier),
                UsernamePasswordAuthenticationToken.authenticated(carrier, null, List.of()))) {
            SecurityContextHolder.getContext().setAuthentication(authentication);
            assertThat(ActingAs.agentFor(ADA.id())).as(authentication.getClass().getSimpleName()).isEqualTo(claude);
            assertThat(ActingAs.agentFor(BEN.id())).isNull();
        }
    }

    @Test
    @DisplayName("a carrier that names another person than the one in the row lends no agent")
    void carrierOfAnotherPerson() {
        signIn(ADA, carrier(BEN, AgentFixtures.agent("Claude")));
        assertThat(ActingAs.agentFor(ADA.id())).isNull();
    }

    @Test
    @DisplayName("a binding does not leak to another thread, which carries the actor explicitly instead")
    void bindingStaysOnItsThread() throws Exception {
        final AgentRef claude = AgentFixtures.agent("Claude");
        final AgentRef elsewhere = ActingAs.call(new Actor(ADA, claude), () -> CompletableFuture
                .supplyAsync(() -> ActingAs.agentFor(ADA.id())).get(Patience.seconds(10), TimeUnit.SECONDS)
                == null ? claude : null);
        assertThat(elsewhere).as("the other thread saw no agent").isEqualTo(claude);
    }

    @Test
    @DisplayName("an attribution keeps its parts together, cuts long names and compares authors by connection and call")
    void attribution() {
        final UUID call = UUID.randomUUID();
        final AgentRef claude = AgentFixtures.agent("Claude");
        assertThat(Attribution.of(null)).isSameAs(Attribution.NONE);
        assertThat(Attribution.NONE.isNone()).isTrue();
        assertThat(Attribution.of(claude).isNone()).isFalse();
        assertThat(Attribution.of(claude.withCall(call)).callId()).isEqualTo(call);
        assertThat(Attribution.of(new AgentRef(UUID.randomUUID(), "x".repeat(300), false, "c", null)).name())
                .hasSize(Attribution.NAME_LENGTH);
        assertThat(Attribution.NONE.sameAuthor(Attribution.NONE)).isTrue();
        assertThat(Attribution.NONE.sameAuthor(Attribution.of(claude))).isFalse();
        assertThat(Attribution.of(claude).sameAuthor(Attribution.of(claude.withCall(call)))).isFalse();
        assertThat(Attribution.of(claude.withCall(call)).sameAuthor(Attribution.of(new AgentRef(
                claude.connectionId(), "Renamed", false, "c", call)))).isTrue();
        assertThat(Attribution.of(claude).sameAuthor(Attribution.of(AgentFixtures.agent("Lektor")))).isFalse();
        assertThatThrownBy(() -> new Attribution(null, "x", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Attribution(null, null, call)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Attribution(UUID.randomUUID(), null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Signs a person in with details.
     *
     * @param person  the person
     * @param carrier the details
     */
    private static void signIn(@NotNull final UserEntity person, @NotNull final AgentCarrier carrier) {
        SecurityContextHolder.getContext().setAuthentication(details(person, carrier));
    }

    /**
     * Returns a sign-in of a person with details.
     *
     * @param person  the person
     * @param carrier the details
     * @return the authentication
     */
    @NotNull
    private static Authentication details(@NotNull final UserEntity person, @NotNull final AgentCarrier carrier) {
        final UsernamePasswordAuthenticationToken token = UsernamePasswordAuthenticationToken.authenticated(
                person.username(), null, List.of());
        token.setDetails(carrier);
        return token;
    }

    /**
     * Returns a carrier.
     *
     * @param person the person it names
     * @param agent  the agent
     * @return the carrier
     */
    @NotNull
    private static AgentCarrier carrier(@NotNull final UserEntity person, @NotNull final AgentRef agent) {
        return new Carrier(person.id(), agent);
    }

    /**
     * Details that carry an agent.
     *
     * @param personId the person the agent acts for
     * @param agent    the agent
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Carrier(@NotNull UUID personId, @NotNull AgentRef agent) implements AgentCarrier {
    }

    /**
     * An authentication that is a carrier itself, as the agents' endpoint's sign-in is.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CarryingToken extends UsernamePasswordAuthenticationToken implements AgentCarrier {

        /**
         * The version of the serialized form.
         */
        private static final long serialVersionUID = 1L;

        /**
         * The carrier it delegates to.
         */
        @NotNull
        private final transient AgentCarrier carrier;

        /**
         * Creates the token.
         *
         * @param person  the signed-in person
         * @param carrier the carrier
         */
        CarryingToken(@NotNull final UserEntity person, @NotNull final AgentCarrier carrier) {
            super(person.username(), null, List.of());
            this.carrier = carrier;
        }

        /**
         * {@inheritDoc}
         *
         * @return the person's id
         */
        @NotNull
        @Override
        public UUID personId() {
            return this.carrier.personId();
        }

        /**
         * {@inheritDoc}
         *
         * @return the agent
         */
        @NotNull
        @Override
        public AgentRef agent() {
            return this.carrier.agent();
        }
    }
}
