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

package de.splatgames.parison.cutscene.step;

import static de.splatgames.parison.cutscene.step.StepWords.field;
import static de.splatgames.parison.cutscene.step.StepWords.words;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Place;
import de.splatgames.parison.cutscene.api.core.Turn;
import de.splatgames.parison.cutscene.api.step.CutsceneFields;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepLength;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The steps in which somebody of the cast does something but walk and speak.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PeopleStepKinds {

    /**
     * Not instantiable.
     */
    private PeopleStepKinds() {
    }

    /**
     * Returns the kinds.
     *
     * @return the kinds, in the order in which a person is offered them
     */
    @NotNull
    @Unmodifiable
    static List<StepKind> all() {
        return List.of(place(), leave(), turn(), act());
    }

    /**
     * Describes standing somewhere at once.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind place() {
        return StepKind.of(CoreSteps.PLACE, words("Put somebody somewhere", "Jemanden hinstellen", "立たせる"))
                .sentence(words("{who} stands at {at}", "{who} steht bei {at}", "{who}が{at}に立つ"))
                .fields(FieldSchema.of(
                        field("who", words("Who", "Wer", "誰が"), CutsceneFields.CAST_MEMBER)
                                .asMandatory(),
                        field("at", words("Where", "Wo", "場所"), CutsceneFields.SPOT).asMandatory(),
                        field("facing", words("Looks", "Blickrichtung", "向き"), StepWords.FACING)))
                .changes(PeopleStepKinds::placed);
    }

    /**
     * Describes leaving.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind leave() {
        return StepKind.of(CoreSteps.LEAVE, words("Let somebody leave", "Jemanden verschwinden lassen", "退場させる"))
                .sentence(words("{who} is gone", "{who} ist weg", "{who}がいなくなる"))
                .fields(FieldSchema.of(field("who", words("Who", "Wer", "誰が"), CutsceneFields.CAST_MEMBER)
                        .asMandatory()))
                .changes(leave -> List.of(SceneChange.left(leave.who())));
    }

    /**
     * Describes turning.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind turn() {
        return StepKind.of(CoreSteps.TURN, words("Turn", "Umdrehen", "向きを変える"))
                .sentence(words("{who} turns", "{who} dreht sich", "{who}が向きを変える"))
                .fields(FieldSchema.of(
                        field("who", words("Who turns", "Wer sich dreht", "向きを変える人"), CutsceneFields.CAST_MEMBER)
                                .asMandatory(),
                        field("facing", words("In which direction", "In welche Richtung", "向き"), StepWords.FACING),
                        field("toward", words("Or toward", "Oder zu", "または相手・場所"), CutsceneFields.SPOT)))
                .changes(PeopleStepKinds::turned);
    }

    /**
     * Describes an action.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind act() {
        return StepKind.of(CoreSteps.ACT, words("Do something", "Etwas tun", "動作をする"))
                .sentence(words("{who} does {action}", "{who} macht {action}", "{who}が{action}をする"))
                .fields(FieldSchema.of(
                        field("who", words("Who", "Wer", "誰が"), CutsceneFields.CAST_MEMBER)
                                .asMandatory(),
                        field("action", words("What", "Was", "動作"), StepWords.ACTION).asMandatory(),
                        field("times", words("How often", "Wie oft", "回数"), FieldType.INT).withBounds(1, 100)))
                .length(StepLength.unknown())
                .changesNothing();
    }

    /**
     * Returns what standing somewhere changes.
     *
     * @param place the step
     * @return the change
     */
    @NotNull
    @Unmodifiable
    private static List<SceneChange> placed(@NotNull final Place place) {
        return List.of(place.facing().map(facing -> SceneChange.placed(place.who(), place.at(), facing))
                .orElseGet(() -> SceneChange.placed(place.who(), place.at())));
    }

    /**
     * Returns what turning changes.
     *
     * @param turn the step
     * @return the change; none if it says nowhere to
     */
    @NotNull
    @Unmodifiable
    private static List<SceneChange> turned(@NotNull final Turn turn) {
        return turn.facing().map(facing -> SceneChange.turned(turn.who(), facing))
                .or(() -> turn.toward().map(spot -> SceneChange.turned(turn.who(), spot))).stream().toList();
    }
}
