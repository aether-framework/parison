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
package de.splatgames.parison.cutscene.replay;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.cutscene.api.core.Camera;
import de.splatgames.parison.cutscene.api.core.Changes;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.End;
import de.splatgames.parison.cutscene.api.core.If;
import de.splatgames.parison.cutscene.api.core.Memory;
import de.splatgames.parison.cutscene.api.core.SoundStart;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.scene.StepStart;
import de.splatgames.parison.cutscene.replay.fold.SceneFold;
import de.splatgames.parison.cutscene.replay.fold.SceneSetting;
import de.splatgames.parison.cutscene.replay.time.ReadingSpeed;
import de.splatgames.parison.cutscene.replay.time.Timeline;
import de.splatgames.parison.cutscene.replay.time.Timelines;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.FactKey;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Pins one whole answer as JSON, and every moment that is put together from it.
 *
 * <p>The browser's tests read the same two files: {@code replay/timeline.json} is what it gets, and
 * {@code replay/moments.json} what it must have made of it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TimelineExampleTest {

    /**
     * The sound of the scene.
     */
    @NotNull
    private static final AssetRef SOUND = new AssetRef(new UUID(1, 1), null);

    /**
     * Returns a scene in which every part of an answer occurs.
     *
     * @return the scene
     */
    @NotNull
    private static Scene scene() {
        return Stage.scene(List.of(
                        Stage.member("mira", CastStart.at(Stage.cell(1, 1))).look("cape"),
                        Stage.member("jon", CastStart.at(Stage.cell(1, 2))),
                        Stage.member("bo", CastStart.at(Spot.cell(Stage.CAVE, 5, 5))),
                        Stage.member("guest", null)),
                Stage.step("free", CoreSteps.WALK, Walk.of("mira", Stage.cell(1, 3))).build(),
                Stage.step("look", CoreSteps.CAMERA, new Camera(Optional.of(Spot.near("mira")), Optional.of(2.0)))
                        .start(StepStart.with("free")).length(400).build(),
                Stage.step("pay", CoreSteps.CHANGE, Changes.of(List.of(Stage.add(-3),
                        Effect.fact(FactKey.count("core.items:held", "carrot"), Effect.Change.SET,
                                new IntegerValue(4))))).build(),
                Stage.step("ring", CoreSteps.SOUND_START, new SoundStart("bells", SOUND, false, Optional.empty(),
                        Optional.of(0.5))).build(),
                Stage.step("music", CoreSteps.SOUND_START, new SoundStart("music", SOUND, true, Optional.empty(),
                        Optional.empty())).build(),
                Stage.step("then", CoreSteps.MEMORY, new Memory(Optional.empty(), Optional.empty(), Optional.empty(),
                        Map.of("season", "winter"), Map.of("jon", "young"), Map.of("jon", Stage.cell(8, 8)))).build(),
                Stage.step("stroll", CoreSteps.WALK, Walk.of("jon", Stage.cell(8, 4)).pace(32))
                        .inside(Stage.inside("then", Memory.INSIDE)).build(),
                Stage.step("ask", CoreSteps.CHOICE, Choice.builder().answers(List.of(
                        Answer.builder("stay").build(), Answer.builder("go").build())).build()).build(),
                Stage.step("stays", CoreSteps.WAIT, new Wait(250)).inside(Stage.inside("ask", "stay")).build(),
                Stage.step("goes", CoreSteps.WALK, Walk.of("jon", Stage.cell(15, 2)).blocked(Walk.STOP))
                        .inside(Stage.inside("ask", "go")).build(),
                Stage.step("line", CoreSteps.LINE, Line.builder().speaker("mira").build()).build(),
                Stage.step("hidden", CoreSteps.WALK, Walk.of("bo", Spot.cell(Stage.CAVE, 6, 5))).holds(false)
                        .build(),
                Stage.step("never", CoreSteps.WAIT, new Wait(9_000)).when(Stage.is(Stage.FLAGS.getFirst())).build(),
                Stage.foreign("dance").build(),
                Stage.step("if", CoreSteps.IF, new If(Stage.is(Stage.FLAGS.getFirst()))).build(),
                Stage.step("walk", CoreSteps.WALK, Walk.of("mira", Stage.cell(1, 1)).pace(64))
                        .when(Stage.is(Stage.FLAGS.get(1))).inside(Stage.inside("if", If.THEN)).build(),
                Stage.step("end", CoreSteps.END, new End()).build(),
                Stage.step("behind", CoreSteps.WAIT, new Wait(700)).build());
    }

    /**
     * Writes a value the way an action writes its answer.
     *
     * @param codec the form
     * @param value the value
     * @param <A>   its type
     * @return the JSON
     */
    @NotNull
    private static <A> JsonNode json(@NotNull final Codec<A> codec, @NotNull final A value) {
        return codec.encodeStart(JsonNodeOps.INSTANCE, value).result().orElseThrow();
    }

    /**
     * Reads one of the files.
     *
     * @param name its name
     * @return what it holds
     * @throws IOException if it cannot be read
     */
    @NotNull
    private static String stored(@NotNull final String name) throws IOException {
        try (InputStream file = TimelineExampleTest.class.getResourceAsStream("/replay/" + name)) {
            return JsonMapper.builder().build().readTree(file).toPrettyString();
        }
    }

    @Test
    @DisplayName("the answer and the moments made of it are the ones the browser is tested with")
    void answerIsTheOneTheBrowserReads() throws IOException {
        final Timeline timeline = Timelines.of(SceneFold.of(SceneSetting.of(scene(), Stage.KINDS, Stage.WORLD,
                        RealMaps.village("orthogonal", 20, 10, List.of(RealMaps.wall(1, 10, 0, 1, 10))))),
                Map.of(), "test", Map.of("line", ReadingSpeed.USUAL.millis("A line of exactly thirty chars")),
                subject -> !subject.equals("cave"));

        final ObjectNode moments = JsonNodeFactory.instance.objectNode();
        final ObjectNode before = moments.putObject("before");
        final Codec<Timeline.Moment> moment = RecordCodecs.derive(Timeline.Moment.class);
        Whole.before(timeline).forEach((step, whole) -> before.set(step, json(moment, whole)));
        moments.set("after", json(moment, Whole.after(timeline)));

        assertThat(json(RecordCodecs.derive(Timeline.class), timeline).toPrettyString())
                .isEqualTo(stored("timeline.json"));
        assertThat(moments.toPrettyString()).isEqualTo(stored("moments.json"));
    }
}
