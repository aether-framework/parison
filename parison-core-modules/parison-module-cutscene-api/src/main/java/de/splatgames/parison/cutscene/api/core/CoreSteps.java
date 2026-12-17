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

package de.splatgames.parison.cutscene.api.core;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Line;
import org.jetbrains.annotations.NotNull;

/**
 * The kinds of steps Parison brings. An export names those it plays and reads them:
 *
 * {@snippet lang=java :
 * step.read(CoreSteps.WAIT).ifPresent(wait -> command("wait", wait.millis()));
 * }
 *
 * <p>Later versions add kinds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CoreSteps {

    /**
     * Somebody walks to a spot, {@code core.cutscene:walk}.
     */
    @NotNull
    public static final StepType<Walk> WALK = type("walk", Walk.CODEC);

    /**
     * Somebody says a line, or the narrator does, {@code core.cutscene:line}. The words are the step's text
     * {@code text}.
     */
    @NotNull
    public static final StepType<Line> LINE = type("line", Line.CODEC);

    /**
     * The player answers, {@code core.cutscene:choice}. The steps that follow an answer lie inside it; its words are
     * the step's text {@code answer.<answer id>}.
     */
    @NotNull
    public static final StepType<Choice> CHOICE = type("choice", Choice.CODEC);

    /**
     * Nothing happens for a while, {@code core.cutscene:wait}.
     */
    @NotNull
    public static final StepType<Wait> WAIT = type("wait", Wait.class);

    /**
     * The world changes, {@code core.cutscene:change}: flags, variables, the time.
     */
    @NotNull
    public static final StepType<Changes> CHANGE = type("change", Changes.CODEC);

    /**
     * The scene ends here, {@code core.cutscene:end}.
     */
    @NotNull
    public static final StepType<End> END = type("end", End.class);

    /**
     * Somebody stands somewhere from one moment to the next, {@code core.cutscene:place}.
     */
    @NotNull
    public static final StepType<Place> PLACE = type("place", Place.class);

    /**
     * Somebody is no longer there, {@code core.cutscene:leave}.
     */
    @NotNull
    public static final StepType<Leave> LEAVE = type("leave", Leave.class);

    /**
     * Somebody turns in a direction or to a spot, {@code core.cutscene:turn}.
     */
    @NotNull
    public static final StepType<Turn> TURN = type("turn", Turn.class);

    /**
     * Somebody does something where they stand, such as waving, {@code core.cutscene:act}.
     */
    @NotNull
    public static final StepType<Act> ACT = type("act", Act.class);

    /**
     * The scene goes one of two ways. The steps that follow lie inside its outcomes {@value If#THEN} and
     * {@value If#ELSE}, {@code core.cutscene:if}.
     */
    @NotNull
    public static final StepType<If> IF = type("if", If.class);

    /**
     * The steps inside its outcome {@value Memory#INSIDE} play as a memory: afterward everything is as it was before,
     * {@code core.cutscene:memory}.
     */
    @NotNull
    public static final StepType<Memory> MEMORY = type("memory", Memory.class);

    /**
     * The camera moves, {@code core.cutscene:camera}.
     */
    @NotNull
    public static final StepType<Camera> CAMERA = type("camera", Camera.class);

    /**
     * The picture shakes, {@code core.cutscene:shake}.
     */
    @NotNull
    public static final StepType<Shake> SHAKE = type("shake", Shake.class);

    /**
     * The picture goes away or comes back, {@code core.cutscene:fade}.
     */
    @NotNull
    public static final StepType<Fade> FADE = type("fade", Fade.class);

    /**
     * The picture lights up, {@code core.cutscene:flash}.
     */
    @NotNull
    public static final StepType<Flash> FLASH = type("flash", Flash.class);

    /**
     * The black bars above and below the picture come or go, {@code core.cutscene:bars}.
     */
    @NotNull
    public static final StepType<Bars> BARS = type("bars", Bars.class);

    /**
     * A sound starts on a channel, {@code core.cutscene:sound-start}.
     */
    @NotNull
    public static final StepType<SoundStart> SOUND_START = type("sound-start", SoundStart.class);

    /**
     * The sound of a channel gets louder or quieter, {@code core.cutscene:sound-fade}.
     */
    @NotNull
    public static final StepType<SoundFade> SOUND_FADE = type("sound-fade", SoundFade.class);

    /**
     * A channel falls silent, {@code core.cutscene:sound-stop}.
     */
    @NotNull
    public static final StepType<SoundStop> SOUND_STOP = type("sound-stop", SoundStop.class);

    /**
     * The scene goes on at another map, {@code core.cutscene:go-to-map}.
     */
    @NotNull
    public static final StepType<GoToMap> GO_TO_MAP = type("go-to-map", GoToMap.class);

    /**
     * Not instantiable.
     */
    private CoreSteps() {
    }

    /**
     * Returns the type of a kind whose data has its own codec.
     *
     * @param <D>   what the data is read as
     * @param name  the name
     * @param codec the codec
     * @return the type, in its first version
     */
    @NotNull
    private static <D> StepType<D> type(@NotNull final String name, @NotNull final Codec<D> codec) {
        return StepType.of(PayloadType.of(CutsceneApi.ID, name), 1, codec);
    }

    /**
     * Returns the type of a kind whose data is stored as its record says.
     *
     * @param <D>  what the data is read as
     * @param name the name
     * @param data the record
     * @return the type, in its first version
     */
    @NotNull
    private static <D extends Record> StepType<D> type(@NotNull final String name, @NotNull final Class<D> data) {
        return StepType.of(PayloadType.of(CutsceneApi.ID, name), 1, data);
    }
}
