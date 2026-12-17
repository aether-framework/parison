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

import de.splatgames.parison.cutscene.api.core.Act;
import de.splatgames.parison.cutscene.api.core.Bars;
import de.splatgames.parison.cutscene.api.core.Camera;
import de.splatgames.parison.cutscene.api.core.Changes;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.End;
import de.splatgames.parison.cutscene.api.core.Fade;
import de.splatgames.parison.cutscene.api.core.Flash;
import de.splatgames.parison.cutscene.api.core.GoToMap;
import de.splatgames.parison.cutscene.api.core.If;
import de.splatgames.parison.cutscene.api.core.Leave;
import de.splatgames.parison.cutscene.api.core.Memory;
import de.splatgames.parison.cutscene.api.core.Place;
import de.splatgames.parison.cutscene.api.core.Shake;
import de.splatgames.parison.cutscene.api.core.SoundFade;
import de.splatgames.parison.cutscene.api.core.SoundStart;
import de.splatgames.parison.cutscene.api.core.SoundStop;
import de.splatgames.parison.cutscene.api.core.Turn;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.schedule.Facing;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.FactKey;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Steps of Parison's own kinds that differ in one value each.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SampleSteps {

    /**
     * The document that holds the flags and variables.
     */
    @NotNull
    private static final String STATE = "01890000-0000-7000-8000-000000000005";

    /**
     * A walk.
     */
    @NotNull
    static final Walk WALK = Walk.of("mira", Spot.cell(SampleScene.MAP, 4, 5));

    /**
     * A line.
     */
    @NotNull
    static final Line LINE = Line.builder().speaker("mira").build();

    /**
     * A spot.
     */
    @NotNull
    private static final Spot SPOT = Spot.cell(SampleScene.MAP, 4, 5);

    /**
     * Another spot.
     */
    @NotNull
    private static final Spot ELSEWHERE = Spot.cell(SampleScene.MAP, 7, 5);

    /**
     * For each kind of Parison: a step, and others that differ from it only in what the key says.
     */
    @NotNull
    @Unmodifiable
    private static final Map<StepType<?>, Sample> CORE = Map.ofEntries(
            Map.entry(CoreSteps.WALK, new Sample(CoreSteps.WALK.step(WALK), Map.of(
                    "who walks", CoreSteps.WALK.step(Walk.of("tom", WALK.to())),
                    "where they walk to", CoreSteps.WALK.step(Walk.of("mira", Spot.cell(SampleScene.MAP, 7, 5)))))),
            Map.entry(CoreSteps.LINE, new Sample(CoreSteps.LINE.step(LINE), Map.of(
                    "who speaks", CoreSteps.LINE.step(Line.builder().speaker("tom").build()),
                    "speaking or narrating", CoreSteps.LINE.step(Line.builder().build())))),
            Map.entry(CoreSteps.CHOICE, new Sample(choice(2), Map.of())),
            Map.entry(CoreSteps.WAIT, new Sample(CoreSteps.WAIT.step(new Wait(500)), Map.of(
                    "how long they wait", CoreSteps.WAIT.step(new Wait(900))))),
            Map.entry(CoreSteps.CHANGE, new Sample(CoreSteps.CHANGE.step(Changes.of(List.of())), Map.of())),
            Map.entry(CoreSteps.END, new Sample(CoreSteps.END.step(new End()), Map.of())),
            Map.entry(CoreSteps.PLACE,
                    new Sample(CoreSteps.PLACE.step(new Place("mira", SPOT, Optional.empty())), Map.of(
                    "who stands there", CoreSteps.PLACE.step(new Place("tom", SPOT, Optional.empty())),
                    "where they stand", CoreSteps.PLACE.step(new Place("mira", ELSEWHERE, Optional.empty())),
                    "where they look", CoreSteps.PLACE.step(new Place("mira", SPOT, Optional.of(Facing.EAST)))))),
            Map.entry(CoreSteps.LEAVE, new Sample(CoreSteps.LEAVE.step(new Leave("mira")), Map.of(
                    "who leaves", CoreSteps.LEAVE.step(new Leave("tom"))))),
            Map.entry(CoreSteps.TURN,
                    new Sample(CoreSteps.TURN.step(new Turn("mira", Optional.of(Facing.EAST), Optional.empty())),
                            Map.of(
                    "who turns", CoreSteps.TURN.step(new Turn("tom", Optional.of(Facing.EAST), Optional.empty())),
                    "the direction", CoreSteps.TURN.step(new Turn("mira", Optional.of(Facing.WEST), Optional.empty())),
                    "what they turn to", CoreSteps.TURN.step(new Turn("mira", Optional.empty(), Optional.of(SPOT)))))),
            Map.entry(CoreSteps.ACT, new Sample(CoreSteps.ACT.step(new Act("mira", "wave", Optional.empty())), Map.of(
                    "who does it", CoreSteps.ACT.step(new Act("tom", "wave", Optional.empty())),
                    "what they do", CoreSteps.ACT.step(new Act("mira", "bow", Optional.empty())),
                    "how often", CoreSteps.ACT.step(new Act("mira", "wave", Optional.of(3)))))),
            Map.entry(CoreSteps.IF, new Sample(CoreSteps.IF.step(new If(Terms.time(480, 720))), Map.of(
                    "what is asked", CoreSteps.IF.step(new If(Terms.time(720, 960)))))),
            Map.entry(CoreSteps.MEMORY, new Sample(CoreSteps.MEMORY.step(memory(Optional.empty(), Map.of())), Map.of(
                    "the time", CoreSteps.MEMORY.step(memory(
                            Optional.of(WorldOverride.builder().minute(1200).build()), Map.of())),
                    "where people stand", CoreSteps.MEMORY.step(memory(Optional.empty(), Map.of("mira", SPOT)))))),
            Map.entry(CoreSteps.CAMERA,
                    new Sample(CoreSteps.CAMERA.step(new Camera(Optional.of(SPOT), Optional.empty())), Map.of(
                    "where it goes", CoreSteps.CAMERA.step(new Camera(Optional.of(ELSEWHERE), Optional.empty())),
                    "going back to the player", CoreSteps.CAMERA.step(new Camera(Optional.empty(), Optional.empty())),
                    "how close it goes", CoreSteps.CAMERA.step(new Camera(Optional.of(SPOT), Optional.of(2.0)))))),
            Map.entry(CoreSteps.SHAKE, new Sample(CoreSteps.SHAKE.step(new Shake(4)), Map.of(
                    "how hard it shakes", CoreSteps.SHAKE.step(new Shake(9))))),
            Map.entry(CoreSteps.FADE, new Sample(CoreSteps.FADE.step(new Fade(true, Optional.empty())), Map.of(
                    "going away or coming back", CoreSteps.FADE.step(new Fade(false, Optional.empty())),
                    "the color", CoreSteps.FADE.step(new Fade(true, Optional.of("#ffffff")))))),
            Map.entry(CoreSteps.FLASH, new Sample(CoreSteps.FLASH.step(new Flash(Optional.empty(), 0.5, 1)), Map.of(
                    "the color", CoreSteps.FLASH.step(new Flash(Optional.of("#ff0000"), 0.5, 1)),
                    "how strong it is", CoreSteps.FLASH.step(new Flash(Optional.empty(), 0.9, 1)),
                    "how often", CoreSteps.FLASH.step(new Flash(Optional.empty(), 0.5, 3))))),
            Map.entry(CoreSteps.BARS, new Sample(CoreSteps.BARS.step(new Bars(true)), Map.of(
                    "coming or going", CoreSteps.BARS.step(new Bars(false))))),
            Map.entry(CoreSteps.SOUND_START, new Sample(CoreSteps.SOUND_START.step(sound("music", 1, false)), Map.of(
                    "the channel", CoreSteps.SOUND_START.step(sound("rain", 1, false)),
                    "the sound", CoreSteps.SOUND_START.step(sound("music", 2, false)),
                    "playing again and again", CoreSteps.SOUND_START.step(sound("music", 1, true))))),
            Map.entry(CoreSteps.SOUND_FADE,
                    new Sample(CoreSteps.SOUND_FADE.step(new SoundFade("music", 0, 1_000)), Map.of(
                    "the channel", CoreSteps.SOUND_FADE.step(new SoundFade("rain", 0, 1_000)),
                    "how loud it gets", CoreSteps.SOUND_FADE.step(new SoundFade("music", 0.5, 1_000)),
                    "how long that takes", CoreSteps.SOUND_FADE.step(new SoundFade("music", 0, 3_000))))),
            Map.entry(CoreSteps.SOUND_STOP, new Sample(CoreSteps.SOUND_STOP.step(new SoundStop("music")), Map.of(
                    "the channel", CoreSteps.SOUND_STOP.step(new SoundStop("rain"))))),
            Map.entry(CoreSteps.GO_TO_MAP, new Sample(CoreSteps.GO_TO_MAP.step(new GoToMap(SampleScene.MAP)), Map.of(
                    "where it goes on", CoreSteps.GO_TO_MAP.step(new GoToMap(DocumentRef.of(STATE)))))));

    /**
     * Two changes of each kind of the world, by the name of the kind; the second says something else.
     */
    @NotNull
    @Unmodifiable
    private static final Map<String, List<Effect>> EFFECTS = Map.of(
            Effect.FLAG.name(), List.of(Effect.flag(flag(6), true), Effect.flag(flag(6), false),
                    Effect.flag(flag(7), true)),
            Effect.VARIABLE.name(), List.of(gold(8, Effect.Change.SET, 3), gold(8, Effect.Change.SET, 4),
                    gold(8, Effect.Change.ADD, 3), gold(9, Effect.Change.SET, 3)),
            Effect.INPUT.name(), List.of(Effect.input("sample.weather/sky", "rain"),
                    Effect.input("sample.weather/sky", "sun")),
            Effect.TIME.name(), List.of(Effect.time(480), Effect.time(1200)),
            Effect.FACT.name(), List.of(
                    Effect.fact(FactKey.count("sample.items:item", "apple"), Effect.Change.ADD, number(1)),
                    Effect.fact(FactKey.count("sample.items:item", "apple"), Effect.Change.ADD, number(2)),
                    Effect.fact(FactKey.count("sample.items:item", "pear"), Effect.Change.ADD, number(1))));

    /**
     * Not instantiable.
     */
    private SampleSteps() {
    }

    /**
     * Returns the kinds there is a sample for.
     *
     * @return Parison's kinds
     */
    @NotNull
    @Unmodifiable
    static Map<StepType<?>, Sample> core() {
        return CORE;
    }

    /**
     * Returns changes of a kind.
     *
     * @param kind the kind
     * @return at least two that differ in one value from the first
     * @throws IllegalArgumentException if there is no sample of the kind
     */
    @NotNull
    @Unmodifiable
    static List<Effect> effects(@NotNull final Effect.Kind<?> kind) {
        final List<Effect> effects = EFFECTS.get(kind.name());
        if (effects == null) {
            throw new IllegalArgumentException("There is no sample of the change \"" + kind.name() + "\"");
        }
        return effects;
    }

    /**
     * Returns a memory.
     *
     * @param world  what is different in the world
     * @param places where people stand
     * @return the memory
     */
    @NotNull
    private static Memory memory(@NotNull final Optional<WorldOverride> world,
                                 @NotNull final Map<String, Spot> places) {
        return new Memory(Optional.empty(), world, Optional.empty(), Map.of(), Map.of(), places);
    }

    /**
     * Returns the start of a sound.
     *
     * @param channel the channel
     * @param file    a number that stands for the file
     * @param loops   whether it plays again and again
     * @return the start
     */
    @NotNull
    private static SoundStart sound(@NotNull final String channel, final int file, final boolean loops) {
        return new SoundStart(channel, AssetRef.of(new UUID(0x7000, (1L << 63) + file)), loops, Optional.empty(),
                Optional.empty());
    }

    /**
     * Returns a choice.
     *
     * @param answers how many answers it has
     * @return the step; the answers are called {@code a1}, {@code a2} and so on
     */
    @NotNull
    static ContributedPayload choice(final int answers) {
        return choice(IntStream.rangeClosed(1, answers).mapToObj(number -> Answer.builder("a" + number).build())
                .toList());
    }

    /**
     * Returns a choice.
     *
     * @param answers the answers
     * @return the step
     */
    @NotNull
    static ContributedPayload choice(@NotNull final List<Answer> answers) {
        return CoreSteps.CHOICE.step(Choice.builder().answers(answers).build());
    }

    /**
     * Returns a flag.
     *
     * @param number tells the flags apart, one digit
     * @return the flag
     */
    @NotNull
    static FlagRef flag(final int number) {
        return FlagRef.of(STATE, "01890000-0000-7000-8000-00000000000" + number);
    }

    /**
     * Returns a change of a variable.
     *
     * @param number tells the variables apart, one digit
     * @param change how it changes
     * @param amount the value
     * @return the change
     */
    @NotNull
    private static Effect gold(final int number, @NotNull final Effect.Change change, final int amount) {
        return Effect.variable(VariableRef.of(STATE, "01890000-0000-7000-8000-00000000000" + number), change,
                number(amount));
    }

    /**
     * Returns a whole number.
     *
     * @param value the number
     * @return the value
     */
    @NotNull
    private static VariableValue number(final int value) {
        return new VariableValue.IntegerValue(value);
    }

    /**
     * A step and others that say something else.
     *
     * @param step   the step
     * @param others steps of the same kind, by what they differ in
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Sample(@NotNull ContributedPayload step, @NotNull @Unmodifiable Map<String, ContributedPayload> others) {
    }
}
