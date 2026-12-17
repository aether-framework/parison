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
package de.splatgames.parison.cutscene.example;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.npc.api.speech.Participant;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Builds the example scene from its words: it plays on the example's map, and its two people are the example's
 * characters, each starting at the point of the map that carries its id as name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExampleScene {

    /**
     * Not instantiable.
     */
    private ExampleScene() {
    }

    /**
     * Builds the scene.
     *
     * @param words      the words of the example
     * @param key        the scene's export key
     * @param map        the map the scene plays on
     * @param characters the character of each person, by the person's id
     * @param places     the stable id of each object of the map, by the object's name
     * @return the scene
     * @throws IllegalStateException if a person has no character or the map no point named after a person
     */
    @NotNull
    static Scene build(@NotNull final ExampleWords words, @NotNull final String key, @NotNull final DocumentRef map,
                       @NotNull final Map<String, CharacterRef> characters,
                       @NotNull final Map<String, String> places) {
        final List<CastMember> cast = words.people().stream().map(person -> {
            final CharacterRef character = characters.get(person.id());
            final String place = places.get(person.id());
            if (character == null || place == null) {
                throw new IllegalStateException("The example has no character or place for " + person.id());
            }
            return CastMember.of(Participant.character(person.id(), character))
                    .from(CastStart.at(Spot.place(LocationRef.of(map.id(), place))));
        }).toList();
        return Scene.builder(key).map(map).cast(cast)
                .steps(words.steps().stream().map(ExampleScene::step).toList()).build();
    }

    /**
     * Makes one step.
     *
     * @param step the step in the words
     * @return the step
     * @throws IllegalStateException if the type is none the example knows
     */
    @NotNull
    private static SceneStep step(@NotNull final ExampleWords.Step step) {
        final ContributedPayload payload = switch (step.type()) {
            case "wait" -> CoreSteps.WAIT.step(new Wait(step.millis()));
            case "line" -> CoreSteps.LINE.step(Line.builder().speaker(step.who()).build());
            default -> throw new IllegalStateException("The example has no step of the type " + step.type());
        };
        return SceneStep.builder(step.id(), payload).build();
    }
}
