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
import de.splatgames.parison.cutscene.api.step.CutsceneFields;
import de.splatgames.parison.cutscene.api.step.Outcome;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepLength;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.npc.api.speech.TextSlot;
import java.util.List;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * The kinds of steps every scene knows: how they are called, filled in and timed, and what they change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CoreStepKinds {

    /**
     * The start of the name of an answer's text; the id of the answer follows.
     */
    @NotNull
    private static final String ANSWER = "answer.";

    /**
     * The name of what somebody says.
     */
    @NotNull
    private static final String SAID = "text";

    /**
     * Every kind, in the order in which a person is offered them.
     */
    @NotNull
    @Unmodifiable
    private static final List<StepKind> ALL = Stream.of(List.of(line(), choice(), walk()),
            PeopleStepKinds.all(), WayStepKinds.all(), List.of(pause(), change()), PictureStepKinds.all(),
            SoundStepKinds.all(), List.of(end())).flatMap(List::stream).toList();

    /**
     * Not instantiable.
     */
    private CoreStepKinds() {
    }

    /**
     * Returns every kind Parison brings.
     *
     * @return the kinds, in the order in which a person is offered them
     */
    @NotNull
    @Unmodifiable
    public static List<StepKind> all() {
        return ALL;
    }

    /**
     * Describes a line.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind line() {
        return StepKind.of(CoreSteps.LINE, words("Say something", "Etwas sagen", "話す"))
                .sentence(words("{speaker} speaks", "{speaker} spricht", "{speaker}が話す"))
                .fields(FieldSchema.of(
                        field("speaker", words("Who speaks", "Wer spricht", "話す人"), CutsceneFields.CAST_MEMBER),
                        field("expression", words("Expression", "Gesichtsausdruck", "表情"), StepWords.EXPRESSION),
                        field("voice", words("Voice recording", "Sprachaufnahme", "ボイス"), FieldType.FILE)))
                .length(StepLength.untilPlayer(SAID))
                .texts(CoreStepKinds::said)
                .changesNothing();
    }

    /**
     * Returns the text of a line.
     *
     * @param line the line
     * @return its text, with who says it
     */
    @NotNull
    @Unmodifiable
    private static List<TextSlot> said(@NotNull final Line line) {
        return List.of(TextSlot.builder(SAID).speaker(line.speaker().orElse(null)).build());
    }

    /**
     * Describes a choice.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind choice() {
        return StepKind.of(CoreSteps.CHOICE, words("Let the player answer", "Den Spieler antworten lassen", "選択肢"))
                .sentence(words("The player answers", "Der Spieler antwortet", "プレイヤーが答える"))
                .fields(FieldSchema.of(field("answers", words("Answers", "Antworten", "選択肢"), StepWords.ANSWERS)
                        .asMandatory()))
                .length(StepLength.untilPlayer())
                .texts(choice -> choice.answers().stream()
                        .map(answer -> TextSlot.builder(ANSWER + answer.id()).build()).toList())
                .outcomes(CoreStepKinds::answers);
    }

    /**
     * Returns where a choice can go.
     *
     * @param choice the choice
     * @return an outcome for each answer
     */
    @NotNull
    @Unmodifiable
    private static List<Outcome> answers(@NotNull final Choice choice) {
        return choice.answers().stream().map(CoreStepKinds::answer).toList();
    }

    /**
     * Returns what an answer leads to.
     *
     * @param answer the answer
     * @return its outcome
     */
    @NotNull
    private static Outcome answer(@NotNull final Answer answer) {
        return Outcome.of(answer.id()).when(answer.when()).text(ANSWER + answer.id())
                .changes(answer.effects().stream().map(SceneChange::world).toList());
    }

    /**
     * Describes a walk.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind walk() {
        return StepKind.of(CoreSteps.WALK, words("Walk somewhere", "Irgendwohin gehen", "歩く"))
                .sentence(words("{who} walks to {to}", "{who} geht nach {to}", "{who}が{to}へ歩く"))
                .fields(FieldSchema.of(
                        field("who", words("Who walks", "Wer geht", "歩く人"), CutsceneFields.CAST_MEMBER)
                                .asMandatory(),
                        field("to", words("Where to", "Wohin", "行き先"), CutsceneFields.SPOT).asMandatory(),
                        field("pace", words("Pace", "Tempo", "速さ"), FieldType.FLOAT).withUnit("px/s")
                                .withBounds(1, 2_000),
                        field("blocked", words("If the way is blocked", "Wenn der Weg versperrt ist", "道がふさがれた時"),
                                FieldType.choice("around-or-appear", "stop"))
                                .withDefault(JsonNodeFactory.instance.stringNode("around-or-appear"))))
                .length(StepLength.way("who", "to", "pace"))
                .changes(walk -> List.of(SceneChange.placed(walk.who(), walk.to())));
    }

    /**
     * Describes a wait.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind pause() {
        return StepKind.of(CoreSteps.WAIT, words("Wait", "Warten", "待つ"))
                .sentence(words("Nothing happens for {millis} ms", "{millis} ms lang geschieht nichts",
                        "{millis}ミリ秒待つ"))
                .fields(FieldSchema.of(field("millis", words("How long", "Wie lange", "長さ"), FieldType.INT)
                        .withUnit("ms").withBounds(0, StepWords.LONGEST)
                        .withDefault(JsonNodeFactory.instance.numberNode(1_000))))
                .length(StepLength.field("millis"))
                .changesNothing();
    }

    /**
     * Describes a change of the world.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind change() {
        return StepKind.of(CoreSteps.CHANGE, words("Remember something", "Etwas merken", "変化を記録する"))
                .sentence(words("The game remembers something", "Das Spiel merkt sich etwas", "ゲームが何かを記憶する"))
                .fields(FieldSchema.of(
                        field("effects", words("What changes", "Was sich ändert", "変わること"), StepWords.EFFECTS)
                                .asMandatory(),
                        field("lasts", words("Stays after a memory", "Bleibt nach einer Erinnerung", "回想の後も残る"),
                                FieldType.BOOL).withDefault(JsonNodeFactory.instance.booleanNode(false))))
                .changes(change -> change.effects().stream().map(SceneChange::world).toList());
    }

    /**
     * Describes the end of a scene.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind end() {
        return StepKind.of(CoreSteps.END, words("End the scene", "Die Szene beenden", "シーンを終える"))
                .sentence(words("The scene ends here", "Die Szene endet hier", "シーンはここで終わる"))
                .changesNothing();
    }
}
