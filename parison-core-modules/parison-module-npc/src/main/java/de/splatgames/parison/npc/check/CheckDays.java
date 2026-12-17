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

import de.splatgames.parison.npc.api.schedule.day.Assumptions;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.settings.VariantBinding;
import de.splatgames.parison.world.api.settings.VariantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Chooses the days the schedule checks simulate, so that every variant value a character's day can meet is met.
 *
 * <p>The days are one full turn of the calendar - until weekday and period line up again - first with the world's
 * start values, then once more for every flag a variant dimension follows, with that flag the other way round. A
 * turn longer than the budget allows is cut short, so a very long calendar is checked on its first days only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CheckDays {

    /**
     * The most days one check run simulates, across all assumptions.
     */
    public static final int MAX_DAYS = 400;

    /**
     * Not instantiable.
     */
    private CheckDays() {
    }

    /**
     * Returns the days to simulate for a world.
     *
     * @param world the world
     * @return the days, those with the start values first
     * @throws NullPointerException if {@code world} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public static List<CheckDay> of(@NotNull final World world) {
        final List<Assumptions> assumptions = new ArrayList<>();
        assumptions.add(Assumptions.NONE);
        for (final VariantBinding binding : Objects.requireNonNull(world, "world").settings().bindings()) {
            if (binding.source() != VariantSource.FLAG) {
                continue;
            }
            final Optional<FlagDeclaration> flag = binding.name().flatMap(world.settings()::flag);
            flag.ifPresent(declared -> assumptions.add(new Assumptions(Map.of(declared.id(), !declared.start()),
                    Map.of(), Map.of())));
        }
        final long turn = turn(world.settings().calendar());
        final long perAssumption = Math.max(1, Math.min(turn, MAX_DAYS / assumptions.size()));
        final List<CheckDay> days = new ArrayList<>();
        for (final Assumptions assumed : assumptions) {
            for (long day = 0; day < perAssumption; day++) {
                days.add(new CheckDay(day, assumed));
            }
        }
        return List.copyOf(days);
    }

    /**
     * Returns after how many days weekday and period line up again.
     *
     * @param calendar the calendar
     * @return the length of one turn, at least 1
     */
    static long turn(@NotNull final Calendar calendar) {
        final long week = calendar.weekdays().size();
        final long year = Math.max(1, calendar.daysPerYear());
        long a = week;
        long b = year;
        while (b != 0) {
            final long rest = a % b;
            a = b;
            b = rest;
        }
        return week / a * year;
    }
}
