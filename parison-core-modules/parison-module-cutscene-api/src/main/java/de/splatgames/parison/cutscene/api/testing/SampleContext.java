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

package de.splatgames.parison.cutscene.api.testing;

import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.StepContext;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What a step of a sample scene may ask: the cast stands on one cell, and nothing has happened in the world yet.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param scene the scene
 * @author Erik Pförtner
 * @since 0.1.0
 */
record SampleContext(@NotNull Scene scene) implements StepContext {

    /**
     * Returns somebody of the cast.
     *
     * @param who the id
     * @return the cast member, or empty if nobody has the id
     */
    @NotNull
    @Override
    public Optional<CastMember> member(@NotNull final String who) {
        return this.scene.cast(who);
    }

    /**
     * Returns where somebody stands.
     *
     * @param who the id of the cast member
     * @return a cell of the map, or empty if nobody has the id
     */
    @NotNull
    @Override
    public Optional<Spot> spot(@NotNull final String who) {
        return this.member(who).map(member -> Spot.cell(SampleScene.MAP, 1, 1));
    }

    /**
     * Returns the world.
     *
     * @return eight in the morning of a plain day
     */
    @NotNull
    @Override
    public TermContext world() {
        final String weekday = WorldSettings.EMPTY.calendar().weekdays().getFirst().key();
        return TermContext.of(new Situation(480, weekday, Optional.empty(), 1, Map.of(), Map.of(), Map.of()),
                WorldSettings.EMPTY, Subject.PLAYER, Map.of(), ConditionScope.EMPTY);
    }
}
