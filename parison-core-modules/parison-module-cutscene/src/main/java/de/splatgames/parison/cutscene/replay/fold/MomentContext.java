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

package de.splatgames.parison.cutscene.replay.fold;

import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.StepContext;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.extension.TermContext;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * What a kind of step may ask about the moment it plays in, and what it did ask.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MomentContext implements StepContext {

    /**
     * The scene and what it is played on.
     */
    @NotNull
    private final SceneSetting setting;

    /**
     * The moment.
     */
    @NotNull
    private final SceneMoment moment;

    /**
     * The people whose place was asked for.
     */
    @NotNull
    private final Set<String> asked = new HashSet<>();

    /**
     * Whether the world was asked for.
     */
    private boolean worldAsked;

    /**
     * Creates a context.
     *
     * @param setting the scene and what it is played on
     * @param moment  the moment
     */
    MomentContext(@NotNull final SceneSetting setting, @NotNull final SceneMoment moment) {
        this.setting = setting;
        this.moment = moment;
    }

    /**
     * Returns who a member of the cast is.
     *
     * @param who the id in the cast
     * @return the member, or empty
     */
    @NotNull
    @Override
    public Optional<CastMember> member(@NotNull final String who) {
        return this.setting.scene().cast(who);
    }

    /**
     * Returns where somebody is.
     *
     * @param who the id in the cast
     * @return the place, or empty when it is not known or they are not to be seen
     */
    @NotNull
    @Override
    public Optional<Spot> spot(@NotNull final String who) {
        this.asked.add(who);
        return this.moment.person(who).spot();
    }

    /**
     * Returns the world.
     *
     * @return the world as it is at the moment
     */
    @NotNull
    @Override
    public TermContext world() {
        this.worldAsked = true;
        return TermContext.of(this.moment.world(), this.setting.world().settings(), Subject.PLAYER, Map.of(),
                scope(this.setting, this.moment), this.setting.services());
    }

    /**
     * Returns the people whose place was asked for.
     *
     * @return their ids in the cast
     */
    @NotNull
    Set<String> asked() {
        return this.asked;
    }

    /**
     * Tells whether the world was asked for.
     *
     * @return whether the answer may depend on anything in it
     */
    boolean isWorldAsked() {
        return this.worldAsked;
    }

    /**
     * Returns who stands where, for conditions that ask.
     *
     * @param setting the scene
     * @param moment  the moment
     * @return the places of the people who stand at a place with a name
     */
    @NotNull
    static ConditionScope scope(@NotNull final SceneSetting setting, @NotNull final SceneMoment moment) {
        ConditionScope scope = ConditionScope.EMPTY;
        for (final CastMember member : setting.scene().cast()) {
            final Optional<LocationRef> place = moment.person(member.id()).spot().flatMap(spot -> spot.as(Spot.PLACE));
            final Optional<Participant> who = member.participant();
            if (place.isPresent() && who.isPresent()) {
                if (who.get().isPlayer()) {
                    scope = scope.withPlayerAt(place.get());
                }
                if (who.get().character().isPresent()) {
                    scope = scope.withCharacterAt(who.get().character().get().character(), place.get());
                }
            }
        }
        return scope;
    }
}
