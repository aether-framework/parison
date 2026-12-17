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

import de.splatgames.parison.server.content.document.patch.JsonPaths;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * What an undo does with one unit, decided from the unit's recorded writes and its current value.
 *
 * <h2>The rule</h2>
 * Let the agent's writes be those its connection made for its person within the window. When the unit has none, it is
 * {@link Skip skipped}. Otherwise take the agent's newest write and the run of the agent's writes that ends there
 * with nobody else's write in between; the value before that run is the <em>target</em>.
 * <ul>
 *   <li>A unit that holds the target already is skipped: there is nothing to undo, which is what makes a second undo
 *       change nothing.</li>
 *   <li>A unit nobody wrote after the agent's newest write and that still holds what the agent wrote is
 *       {@link Undo undone} to the target.</li>
 *   <li>Any other unit is {@link Leave left alone}: someone built on the agent's work, and the newest such write names
 *       them. A unit whose value before the run was too large to be kept is left alone as well, naming the agent's
 *       own write, since it cannot be put back.</li>
 * </ul>
 * Writes of the agent before an interleaved write of someone else are not undone: their values are gone already,
 * replaced by that write, which stays.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface UnitDecision {

    /**
     * Decides what to do with one unit.
     *
     * @param writes       the unit's writes, oldest first
     * @param current      the unit's value now, or {@code null} if it holds none
     * @param connectionId the agent's connection
     * @param personId     the person behind it
     * @param since        the start of the window
     * @return the decision
     * @throws NullPointerException if an argument other than {@code current} is {@code null}
     */
    @NotNull
    static UnitDecision decide(@NotNull final List<UnitWrite> writes,
                               @Nullable final JsonNode current,
                               @NotNull final UUID connectionId,
                               @NotNull final UUID personId,
                               @NotNull final Instant since) {
        Objects.requireNonNull(writes, "writes");
        Objects.requireNonNull(connectionId, "connectionId");
        Objects.requireNonNull(personId, "personId");
        Objects.requireNonNull(since, "since");
        int newest = -1;
        for (int index = writes.size() - 1; index >= 0; index--) {
            if (writes.get(index).by(connectionId, personId, since)) {
                newest = index;
                break;
            }
        }
        if (newest < 0) {
            return Skip.INSTANCE;
        }
        int first = newest;
        while (first > 0 && writes.get(first - 1).by(connectionId, personId, since)) {
            first--;
        }
        final UnitWrite start = writes.get(first);
        final UnitWrite last = writes.get(newest);
        if (start.beforeUnknown()) {
            return new Leave(newest == writes.size() - 1 ? last : writes.getLast());
        }
        if (JsonPaths.same(current, start.before())) {
            return Skip.INSTANCE;
        }
        if (newest == writes.size() - 1 && JsonPaths.same(current, last.after())) {
            return new Undo(start.before(), last.after());
        }
        return new Leave(newest == writes.size() - 1 ? last : writes.getLast());
    }

    /**
     * Nothing to do.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Skip implements UnitDecision {

        /**
         * The only instance.
         */
        INSTANCE
    }

    /**
     * Puts the value before the agent's run back.
     *
     * @param target the value to put back, or {@code null} to remove the unit
     * @param agents the value the agent left, which the unit must still hold
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Undo(@Nullable JsonNode target, @Nullable JsonNode agents) implements UnitDecision {
    }

    /**
     * Leaves the unit as it is.
     *
     * @param by     the newest write that keeps the unit from being undone
     * @param reason why that write keeps it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Leave(@NotNull UnitWrite by, @NotNull LeftAlone.Reason reason) implements UnitDecision {

        /**
         * Leaves a unit because someone wrote it after the agent.
         *
         * @param by the newest write that keeps the unit from being undone
         */
        Leave(@NotNull final UnitWrite by) {
            this(by, LeftAlone.Reason.CHANGED_SINCE);
        }

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Leave {
            Objects.requireNonNull(by, "by");
            Objects.requireNonNull(reason, "reason");
        }
    }
}
