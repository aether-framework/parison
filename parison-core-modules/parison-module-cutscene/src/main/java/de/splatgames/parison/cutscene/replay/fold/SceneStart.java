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
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.Whereabout;
import de.splatgames.parison.npc.api.Whereabouts;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.schedule.day.Assumptions;
import de.splatgames.parison.npc.api.schedule.day.Position;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.effect.WorldMoment;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Says what is true just before a scene starts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SceneStart {

    /**
     * Not instantiable.
     */
    private SceneStart() {
    }

    /**
     * Returns the moment before the scene, without what the scene itself says about the world.
     *
     * @param setting the scene and what it is played on
     * @return the moment
     */
    @NotNull
    static SceneMoment of(@NotNull final SceneSetting setting) {
        final Situation first = setting.world().start();
        final WorldMoment world = WorldMoment.of(new GameTime(0, first.minute()), first).under(setting.asIf());
        final Map<String, Standing> people = new LinkedHashMap<>();
        setting.scene().cast().forEach(member -> people.put(member.id(), standing(setting, member, world)));
        SceneMoment moment = new SceneMoment(world, setting.scene().map(), people, SceneMoment.CameraView.USUAL,
                Map.of(), Map.of(), VariantValues.BASE, Set.of(), Set.of());
        // Whoever starts near somebody needs the others in their places first.
        for (final CastMember member : setting.scene().cast()) {
            final Optional<Spot> near = spot(setting, member).filter(spot -> spot.as(Spot.NEAR).isPresent());
            if (near.isPresent()) {
                moment = moment.withPerson(member.id(), Places.resolve(setting, near.get(), moment)
                        .map(spot -> Standing.at(spot, Optional.empty())).orElse(Standing.UNKNOWN));
            }
        }
        return moment;
    }

    /**
     * Returns the place somebody is told to start at.
     *
     * @param setting the scene and what it is played on
     * @param member  the member of the cast
     * @return the place, or empty when none is told
     */
    @NotNull
    private static Optional<Spot> spot(@NotNull final SceneSetting setting, @NotNull final CastMember member) {
        return Optional.ofNullable(setting.places().get(member.id()))
                .or(() -> member.from().flatMap(CastStart::spot));
    }

    /**
     * Returns where somebody is before the scene.
     *
     * @param setting the scene and what it is played on
     * @param member  the member of the cast
     * @param world   the world before the scene
     * @return where they are; unknown for somebody who starts near somebody else
     */
    @NotNull
    private static Standing standing(@NotNull final SceneSetting setting, @NotNull final CastMember member,
                                     @NotNull final WorldMoment world) {
        final Optional<Spot> told = spot(setting, member);
        if (told.isPresent()) {
            return told.get().as(Spot.NEAR).isPresent() ? Standing.UNKNOWN
                    : Standing.at(told.get(), Optional.empty());
        }
        if (member.from().isEmpty()) {
            return Standing.AWAY;
        }
        if (member.from().get().isWherever()) {
            return Standing.ANYWHERE;
        }
        if (!member.from().get().isByDay()) {
            return Standing.UNKNOWN;
        }
        final Optional<Whereabouts> days = setting.services().find(NpcApi.WHEREABOUTS);
        return member.participant().flatMap(Participant::character).filter(who -> days.isPresent())
                .map(who -> byDay(setting.ground(), days.orElseThrow(), who, world)).orElse(Standing.UNKNOWN);
    }

    /**
     * Returns where somebody is by the plan of their day.
     *
     * @param ground the maps the person may see
     * @param days   who is where when
     * @param who    the character
     * @param world  the world before the scene
     * @return where they are, or unknown when their plan does not say or names a map that is hidden from the person
     */
    @NotNull
    private static Standing byDay(@NotNull final Ground ground, @NotNull final Whereabouts days,
                                  @NotNull final CharacterRef who, @NotNull final WorldMoment world) {
        final Situation now = world.situation();
        if (days.at(who, world.time(), new Assumptions(now.flags(), now.variables(), now.inputs()))
                instanceof Whereabout.Here here) {
            final Position position = here.position();
            // Nobody learns from a scene who is on a map they may not see, not even that somebody is there.
            if (!ground.knows(position.map())) {
                return Standing.UNKNOWN;
            }
            return Standing.at(position.place().map(Spot::place).orElseGet(() -> Spot.cell(position.map(),
                    position.cell().x(), position.cell().y())), position.facing());
        }
        return Standing.UNKNOWN;
    }
}
