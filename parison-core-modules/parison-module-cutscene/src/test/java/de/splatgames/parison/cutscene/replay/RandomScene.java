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

import de.splatgames.parison.cutscene.api.core.Camera;
import de.splatgames.parison.cutscene.api.core.Changes;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.End;
import de.splatgames.parison.cutscene.api.core.GoToMap;
import de.splatgames.parison.cutscene.api.core.If;
import de.splatgames.parison.cutscene.api.core.Leave;
import de.splatgames.parison.cutscene.api.core.Memory;
import de.splatgames.parison.cutscene.api.core.Place;
import de.splatgames.parison.cutscene.api.core.SoundFade;
import de.splatgames.parison.cutscene.api.core.SoundStart;
import de.splatgames.parison.cutscene.api.core.SoundStop;
import de.splatgames.parison.cutscene.api.core.Turn;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Inside;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.scene.StepStart;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.schedule.Facing;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Makes scenes up in which everything happens that a scene can do, at random but the same for the same seed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RandomScene {

    /**
     * The ids of everybody who plays.
     */
    @NotNull
    static final List<String> CAST = List.of("mira", "jon", "bo");

    /**
     * The channels sounds play on.
     */
    @NotNull
    static final List<String> CHANNELS = List.of("music", "wind");

    /**
     * The sounds.
     */
    @NotNull
    private static final List<AssetRef> SOUNDS = List.of(new AssetRef(new UUID(1, 1), null),
            new AssetRef(new UUID(1, 2), null));

    /**
     * Where the numbers come from.
     */
    @NotNull
    private final Random random;

    /**
     * Whether steps of a module that is off occur.
     */
    private final boolean foreign;

    /**
     * What happens.
     */
    @NotNull
    private final List<SceneStep> steps = new ArrayList<>();

    /**
     * How many steps may still come.
     */
    private int left;

    /**
     * Creates it.
     *
     * @param random  where the numbers come from
     * @param size    about how many steps the scene has
     * @param foreign whether steps of a module that is off occur
     */
    private RandomScene(@NotNull final Random random, final int size, final boolean foreign) {
        this.random = random;
        this.left = size;
        this.foreign = foreign;
    }

    /**
     * Makes a scene up.
     *
     * @param random  where the numbers come from
     * @param size    about how many steps it has
     * @param foreign whether steps of a module that is off occur
     * @return the scene
     */
    @NotNull
    static Scene of(@NotNull final Random random, final int size, final boolean foreign) {
        final RandomScene made = new RandomScene(random, size, foreign);
        while (made.left > 0) {
            made.fill(null, 0);
        }
        final List<CastMember> cast = new ArrayList<>();
        cast.add(Stage.member("mira", CastStart.at(made.cell())).goesBack(made.chance(3))
                .look(made.chance(2) ? "cape" : null));
        cast.add(Stage.member("jon", made.chance(2) ? CastStart.at(Spot.near("mira")) : null)
                .goesBack(made.chance(3)));
        cast.add(Stage.member("bo", made.chance(2) ? CastStart.WHEREVER : CastStart.at(made.cell())));
        return Scene.builder("random").map(Stage.VILLAGE).cast(cast).steps(made.steps)
                .world(made.chance(4) ? made.world() : WorldOverride.EMPTY).build();
    }

    /**
     * Adds a few steps to one place.
     *
     * @param inside the place, or {@code null} for the scene itself
     * @param depth  how deep it lies
     */
    private void fill(@Nullable final Inside inside, final int depth) {
        final List<String> before = new ArrayList<>();
        for (int more = this.random.nextInt(depth == 0 ? 6 : 4); more > 0 && this.left > 0; more--) {
            this.left--;
            final String id = "s" + this.steps.size();
            final int index = this.steps.size();
            final List<String> ways = new ArrayList<>();
            final SceneStep.Builder step = step(id, depth, ways).inside(inside).holds(!chance(5));
            if (chance(5)) {
                step.when(condition());
            }
            if (!before.isEmpty() && chance(2)) {
                final String anchor = before.get(this.random.nextInt(before.size()));
                step.start((chance(2) ? StepStart.with(anchor) : StepStart.after(anchor))
                        .withDelay(this.random.nextInt(4) * 100));
            } else if (chance(4)) {
                step.start(StepStart.IN_TURN.withDelay(250));
            }
            this.steps.add(index, step.build());
            before.add(id);
            ways.forEach(way -> fill(new Inside(id, way), depth + 1));
        }
    }

    /**
     * Makes a step up.
     *
     * @param id    its id
     * @param depth how deep it lies
     * @param ways  receives the ways through it that can hold steps
     * @return the step
     */
    @NotNull
    private SceneStep.Builder step(@NotNull final String id, final int depth, @NotNull final List<String> ways) {
        final String who = who();
        final int length = this.random.nextInt(9) * 100;
        return switch (this.random.nextInt(depth > 2 ? 14 : 20)) {
            case 0, 1 -> Stage.step(id, CoreSteps.WAIT, new Wait(length));
            case 2, 3, 4 -> {
                final Walk usual = Walk.of(who, spot());
                final Walk walk = chance(4) ? usual : usual.pace(10 * (1 + this.random.nextInt(20)));
                final SceneStep.Builder made = Stage.step(id, CoreSteps.WALK, chance(3) ? walk.blocked(Walk.STOP)
                        : walk);
                yield chance(6) ? made.length(length) : made;
            }
            case 5 -> Stage.step(id, CoreSteps.PLACE, new Place(who, spot(), chance(2) ? Optional.empty()
                        : Optional.of(facing()))).length(length);
            case 6 -> Stage.step(id, CoreSteps.LEAVE, new Leave(who)).length(length);
            case 7 -> Stage.step(id, CoreSteps.TURN, new Turn(who, Optional.of(facing()), Optional.empty()))
                        .length(length);
            case 8, 9 -> Stage.step(id, CoreSteps.CHANGE, Changes.of(List.of(effect())).lasts(chance(3)))
                        .length(length);
            case 10 -> Stage.step(id, CoreSteps.CAMERA, new Camera(chance(4) ? Optional.empty()
                        : Optional.of(spot()), chance(2) ? Optional.empty() : Optional.of(2.0))).length(length);
            case 11 -> sound(id, length);
            case 12 -> {
                if (this.foreign) {
                    yield Stage.foreign(id);
                }
                yield Stage.step(id, CoreSteps.GO_TO_MAP, new GoToMap(Stage.CAVE)).length(length);
            }
            case 13 -> {
                if (chance(3)) {
                    yield Stage.step(id, CoreSteps.END, new End()).length(0);
                }
                yield Stage.step(id, CoreSteps.WAIT, new Wait(length));
            }
            case 14, 15 -> {
                ways.add(If.THEN);
                ways.add(If.ELSE);
                yield Stage.step(id, CoreSteps.IF, new If(condition()));
            }
            case 16, 17 -> {
                ways.add(Memory.INSIDE);
                yield Stage.step(id, CoreSteps.MEMORY, memory()).length(length);
            }
            default -> {
                final List<Answer> answers = new ArrayList<>();
                for (int number = 0; number <= this.random.nextInt(3); number++) {
                    final String answer = "a" + number;
                    ways.add(answer);
                    answers.add(Answer.builder(answer).when(chance(4) ? condition() : Condition.ALWAYS)
                            .effects(chance(2) ? List.of() : List.of(effect())).build());
                }
                yield Stage.step(id, CoreSteps.CHOICE, Choice.builder().answers(answers).build());
            }
        };
    }

    /**
     * Makes a step with a sound up.
     *
     * @param id     its id
     * @param length how long it takes
     * @return the step
     */
    @NotNull
    private SceneStep.Builder sound(@NotNull final String id, final int length) {
        final String channel = CHANNELS.get(this.random.nextInt(CHANNELS.size()));
        return switch (this.random.nextInt(4)) {
            case 0 -> Stage.step(id, CoreSteps.SOUND_STOP, new SoundStop(channel)).length(length);
            case 1 -> Stage.step(id, CoreSteps.SOUND_FADE, new SoundFade(channel, chance(2) ? 0 : 0.5, length));
            default -> Stage.step(id, CoreSteps.SOUND_START, new SoundStart(channel,
                    SOUNDS.get(this.random.nextInt(2)), !chance(4), Optional.empty(), Optional.empty()))
                    .length(length);
        };
    }

    /**
     * Makes a memory up.
     *
     * @return the memory
     */
    @NotNull
    private Memory memory() {
        final Map<String, Spot> places = new LinkedHashMap<>();
        if (chance(2)) {
            places.put(who(), spot());
        }
        return new Memory(Optional.empty(), chance(2) ? Optional.empty() : Optional.of(world()),
                chance(2) ? Optional.empty() : Optional.of(Stage.CAVE), chance(2) ? Map.of()
                : Map.of("season", chance(2) ? "winter" : "fall"), chance(2) ? Map.of()
                : Map.of(who(), chance(2) ? "young" : "wet"), places);
    }

    /**
     * Makes differences of the world up.
     *
     * @return the differences
     */
    @NotNull
    private WorldOverride world() {
        return WorldOverride.builder().flag(FlagRef.of("world", flag()), chance(2)).build();
    }

    /**
     * Makes a change up.
     *
     * @return the change
     */
    @NotNull
    private Effect effect() {
        return chance(3) ? Stage.add(1 + this.random.nextInt(3)) : Stage.set(flag(), !chance(3));
    }

    /**
     * Makes a condition up.
     *
     * @return the condition
     */
    @NotNull
    private Condition condition() {
        final Condition on = Stage.is(flag());
        return chance(2) ? on : new Condition.Not(on);
    }

    /**
     * Picks a flag.
     *
     * @return the flag
     */
    @NotNull
    private String flag() {
        return Stage.FLAGS.get(this.random.nextInt(Stage.FLAGS.size()));
    }

    /**
     * Picks somebody.
     *
     * @return their id
     */
    @NotNull
    private String who() {
        return CAST.get(this.random.nextInt(CAST.size()));
    }

    /**
     * Picks a direction.
     *
     * @return the direction
     */
    @NotNull
    private Facing facing() {
        final List<Facing> all = List.of(Facing.values());
        return all.get(this.random.nextInt(all.size()));
    }

    /**
     * Picks a spot.
     *
     * @return a cell, or the cell beside somebody
     */
    @NotNull
    private Spot spot() {
        return chance(4) ? Spot.near(who()) : cell();
    }

    /**
     * Picks a cell.
     *
     * @return a cell of the village, rarely of the cave
     */
    @NotNull
    private Spot cell() {
        return Spot.cell(chance(8) ? Stage.CAVE : Stage.VILLAGE, this.random.nextInt(Stage.SIZE),
                this.random.nextInt(Stage.SIZE - 1));
    }

    /**
     * Throws a die.
     *
     * @param sides how many sides it has
     * @return whether it shows the first one
     */
    private boolean chance(final int sides) {
        return this.random.nextInt(sides) == 0;
    }
}
