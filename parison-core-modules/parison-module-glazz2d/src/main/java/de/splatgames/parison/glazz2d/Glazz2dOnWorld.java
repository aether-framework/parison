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
package de.splatgames.parison.glazz2d;

import de.splatgames.parison.glazz2d.calendar.Glazz2dCalendar;
import de.splatgames.parison.glazz2d.calendar.WeatherTerm;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.world.api.WorldApi;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What the Glazz2D module adds to the World module: the engine's calendar as a preset, the weather as an input of the
 * time control, and the condition term {@code core.glazz2d/weather}.
 *
 * <p>The World module is an optional dependency: without it the Glazz2D module loads as before, and this class is
 * never loaded.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see Glazz2dCalendar
 * @see WeatherTerm
 */
public final class Glazz2dOnWorld implements ModuleIntegration {

    /**
     * Creates the integration.
     */
    public Glazz2dOnWorld() {
        // Stateless.
    }

    /**
     * Contributes the calendar preset, the weather input and the weather term.
     *
     * @param spec the integration's declaration
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        Objects.requireNonNull(spec, "spec");
        spec.contribute(WorldApi.CALENDAR_PRESETS, Glazz2dCalendar.PRESET);
        spec.contribute(WorldApi.SITUATION_INPUTS, WeatherTerm.INPUT);
        spec.contribute(WorldApi.CONDITION_TERMS, new WeatherTerm());
    }

    /**
     * Names the integration.
     *
     * @return {@code Glazz2dOnWorld}
     */
    @NotNull
    @Override
    public String toString() {
        return "Glazz2dOnWorld";
    }
}
