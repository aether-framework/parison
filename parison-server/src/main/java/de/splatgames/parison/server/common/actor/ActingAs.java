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

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Binds an actor to a piece of work, and answers which agent acts for a person right now.
 *
 * <p>Within a request the actor comes from the sign-in. Work that runs elsewhere, or that must be written in someone
 * else's name, binds the actor explicitly: the live hub applying an agent's operation on its own thread, or accepting
 * a suggestion, which stores the agent's change for the agent's person. While a binding is in effect it wins over the
 * sign-in, for the bound work and everything it calls on the same thread, and ends with it.
 *
 * <p>Every store that writes a row naming a person asks {@link #agentFor(UUID)} for the agent to write next to that
 * person, so no write path has to pass the agent along by hand.
 *
 * <pre>{@code
 * Actor agentForPerson = new Actor(person, agent.withCall(callId));
 * ActingAs.run(agentForPerson, () -> parts.save(document, ops));   // the rows name person and agent
 * }</pre>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Actors
 */
public final class ActingAs {

    /**
     * The actor bound to the current work, if any.
     */
    @NotNull
    private static final ScopedValue<Actor> BOUND = ScopedValue.newInstance();

    /**
     * Not instantiable.
     */
    private ActingAs() {
    }

    /**
     * Runs a task with an actor bound.
     *
     * @param actor the actor the task works as
     * @param task  the task
     * @throws NullPointerException if an argument is {@code null}
     */
    public static void run(@NotNull final Actor actor, @NotNull final Runnable task) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(task, "task");
        ScopedValue.where(BOUND, actor).run(task);
    }

    /**
     * Runs a task with an actor bound and returns its result.
     *
     * @param actor the actor the task works as
     * @param task  the task
     * @param <T>   the type of the result
     * @param <X>   the type of exception the task may throw
     * @return the task's result
     * @throws X                    if the task throws it
     * @throws NullPointerException if an argument is {@code null} or the task returns {@code null}
     */
    @NotNull
    public static <T, X extends Throwable> T call(@NotNull final Actor actor,
                                                  @NotNull final ScopedValue.CallableOp<T, X> task) throws X {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(task, "task");
        return Objects.requireNonNull(ScopedValue.where(BOUND, actor).call(task), "result");
    }

    /**
     * Returns the actor bound to the current work.
     *
     * @return the bound actor, or empty when none is bound
     */
    @NotNull
    public static Optional<Actor> bound() {
        return BOUND.isBound() ? Optional.of(BOUND.get()) : Optional.empty();
    }

    /**
     * Returns the agent that acts for a person right now: the bound actor's agent if the bound actor is that person,
     * otherwise the agent the sign-in carries if it is that person's.
     *
     * <p>A store calls this with the person it writes into a row; the answer goes into the row's agent columns. The
     * answer is {@code null} for rows without a person, for a person acting themselves and for a person other than the
     * one who acts.
     *
     * @param person the account id written into the row, or {@code null} for a row without a person
     * @return the agent acting for that person, or {@code null}
     */
    @Nullable
    public static AgentRef agentFor(@Nullable final UUID person) {
        if (person == null) {
            return null;
        }
        if (BOUND.isBound()) {
            final Actor actor = BOUND.get();
            return person.equals(actor.person().id()) ? actor.agent() : null;
        }
        return carried().filter(carrier -> person.equals(carrier.personId())).map(AgentCarrier::agent).orElse(null);
    }

    /**
     * Returns the agent the current sign-in carries.
     *
     * @return the carrier, or empty for a sign-in without an agent or no sign-in
     */
    @NotNull
    static Optional<AgentCarrier> carried() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return Optional.empty();
        }
        if (authentication instanceof final AgentCarrier carrier) {
            return Optional.of(carrier);
        }
        if (authentication.getDetails() instanceof final AgentCarrier carrier) {
            return Optional.of(carrier);
        }
        return authentication.getPrincipal() instanceof final AgentCarrier carrier
                ? Optional.of(carrier) : Optional.empty();
    }
}
