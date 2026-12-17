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

package de.splatgames.parison.npc.schedule;

import de.splatgames.parison.npc.api.reference.PlanRef;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.api.schedule.day.NoPlanReason;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Follows plans that reuse other plans to the stops they end at, and refuses a change that would make a plan reuse its
 * way into a loop.
 *
 * <p>A reuse names a plan by document and plan id; the document may be a character or an archetype, and its schedule
 * is the one it has after inheritance. Every plan on the way is remembered by its target ({@code <document>#<plan>}):
 * reaching one again is a loop, and the walk ends there. A walk never takes more than {@value #MAX_REUSES} steps, so
 * it ends even when a lookup answers differently each time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PlanReuse {

    /**
     * The most reuses one walk follows; a longer chain counts as a loop.
     */
    public static final int MAX_REUSES = 64;

    /**
     * Not instantiable.
     */
    private PlanReuse() {
    }

    /**
     * Follows a plan's reuses to its stops.
     *
     * @param document  the id of the document whose schedule holds the plan
     * @param plan      the plan
     * @param schedules each document's schedule after inheritance, by document id; empty for a document that does
     *                  not exist
     * @return where the walk ends
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Expansion expand(@NotNull final String document, @NotNull final Plan plan,
                                   @NotNull final Function<String, Optional<Schedule>> schedules) {
        Objects.requireNonNull(schedules, "schedules");
        final Set<String> seen = new HashSet<>();
        seen.add(Objects.requireNonNull(document, "document") + "#" + plan.id());
        final List<PlanRef> reused = new ArrayList<>();
        PlanBody body = plan.body();
        while (body instanceof PlanBody.Reuse(final PlanRef ref)) {
            if (reused.size() >= MAX_REUSES || !seen.add(ref.target())) {
                return new Expansion(List.of(), reused, Optional.of(NoPlanReason.REUSE_CYCLE));
            }
            final Optional<Plan> next = find(schedules.apply(ref.character().id()), ref.plan());
            if (next.isEmpty()) {
                return new Expansion(List.of(), reused, Optional.of(NoPlanReason.REUSE_MISSING));
            }
            reused.add(ref);
            body = next.get().body();
        }
        return new Expansion(((PlanBody.Stops) body).stops(), reused, Optional.empty());
    }

    /**
     * Tells why a change to a document's schedule is refused: a plan whose body the change sets or alters reuses its
     * way into a loop. A loop the change does not lead into is not the change's doing and does not refuse it.
     *
     * @param document  the id of the document changed
     * @param before    its schedule before the change, after inheritance
     * @param after     its schedule after the change, after inheritance
     * @param schedules every document's schedule after the change, by document id; the changed document's is taken
     *                  from {@code after}
     * @return the reason, or empty if the change is fine
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Optional<String> refusal(@NotNull final String document, @NotNull final Schedule before,
                                           @NotNull final Schedule after,
                                           @NotNull final Function<String, Optional<Schedule>> schedules) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(schedules, "schedules");
        final Function<String, Optional<Schedule>> view = id -> id.equals(document) ? Optional.of(after)
                : schedules.apply(id);
        for (final PlanSet set : after.planSets()) {
            for (final Plan plan : set.plans()) {
                if (!(plan.body() instanceof PlanBody.Reuse)
                        || find(Optional.of(before), plan.id()).map(Plan::body).equals(Optional.of(plan.body()))) {
                    continue;
                }
                final Expansion expansion = expand(document, plan, view);
                if (expansion.failure().equals(Optional.of(NoPlanReason.REUSE_CYCLE))) {
                    return Optional.of("The plan \"" + plan.name() + "\" would reuse plans in a loop: "
                            + expansion.reused().stream().map(PlanRef::target).toList() + " leads back to a plan "
                            + "already on the way");
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Finds a plan in a schedule by id: the first plan with the id, plan set by plan set.
     *
     * @param schedule the schedule, or empty
     * @param plan     the plan id
     * @return the plan, or empty
     */
    @NotNull
    static Optional<Plan> find(@NotNull final Optional<Schedule> schedule, @NotNull final String plan) {
        return schedule.stream()
                .flatMap(s -> s.planSets().stream())
                .flatMap(s -> s.plans().stream())
                .filter(p -> p.id().equals(plan))
                .findFirst();
    }

    /**
     * Where following a plan's reuses ends.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param stops   the stops reached; empty when the walk fails
     * @param reused  the plans reused, in the order followed
     * @param failure why the walk reaches no stops, or empty if it does
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Expansion(@NotNull @Unmodifiable List<Stop> stops, @NotNull @Unmodifiable List<PlanRef> reused,
                            @NotNull Optional<NoPlanReason> failure) {

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Expansion {
            stops = List.copyOf(stops);
            reused = List.copyOf(reused);
            Objects.requireNonNull(failure, "failure");
        }

        /**
         * Tells whether the walk reaches stops.
         *
         * @return whether it does not fail
         */
        @Contract(pure = true)
        public boolean reached() {
            return this.failure.isEmpty();
        }
    }
}
