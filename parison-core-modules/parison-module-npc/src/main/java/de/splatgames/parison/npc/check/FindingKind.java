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

package de.splatgames.parison.npc.check;

import de.splatgames.parison.module.api.check.Severity;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * What a simulated day shows to be wrong with a character's schedule, each kind with its problem code and severity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum FindingKind {

    /**
     * No way leads to a stop under the day's variant values; the character skips it.
     */
    UNREACHABLE("schedule-stop-unreachable", Severity.WARNING),

    /**
     * The way to a stop is so long that the character would arrive after the game day ends; it skips the stop.
     */
    TOO_FAR("schedule-stop-too-far", Severity.WARNING),

    /**
     * The place of a stop is gone, so the character skips the stop; or, with no stop named, the place of the home that
     * applies is gone, so the day starts at the first stop instead.
     */
    PLACE_MISSING("schedule-place-missing", Severity.WARNING),

    /**
     * The object of a stop still exists but is no longer a place, so the character skips the stop; or, with no stop
     * named, that is so for the home that applies.
     */
    NOT_A_PLACE("schedule-place-unusable", Severity.WARNING),

    /**
     * The character arrives at the previous place after it should already leave for a stop, so it sets out late.
     */
    OVERLAP("schedule-walk-overlap", Severity.WARNING),

    /**
     * The character should be at home, but no home applies, or its place is gone or no longer a place, so it is
     * nowhere.
     */
    NO_HOME("schedule-no-home", Severity.WARNING),

    /**
     * No plan applies on the day; the character stays at home or is away, as its plan set says.
     */
    NO_PLAN("schedule-no-plan", Severity.INFO),

    /**
     * The chosen plan reuses a plan that is gone or leads back to itself, so it has no stops.
     */
    REUSE_BROKEN("schedule-reuse-broken", Severity.WARNING),

    /**
     * The plan has stops, but no way leads to any of them in time, so the character stays where it starts the whole
     * day; reported for the plan, next to the problem of each stop.
     */
    STOPS_ALL_MISSED("schedule-stops-all-missed", Severity.WARNING);

    /**
     * The problem code.
     */
    @NotNull
    private final String code;

    /**
     * The severity.
     */
    @NotNull
    private final Severity severity;

    /**
     * Creates the kind.
     *
     * @param code     the problem code
     * @param severity the severity
     */
    FindingKind(@NotNull final String code, @NotNull final Severity severity) {
        this.code = code;
        this.severity = severity;
    }

    /**
     * Returns the problem code.
     *
     * @return the code, such as {@code schedule-stop-unreachable}
     */
    @NotNull
    @Contract(pure = true)
    public String code() {
        return this.code;
    }

    /**
     * Returns the severity.
     *
     * @return the severity
     */
    @NotNull
    @Contract(pure = true)
    public Severity severity() {
        return this.severity;
    }
}
