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

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Inside;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.cutscene.replay.fold.SceneFold;
import de.splatgames.parison.cutscene.replay.fold.SceneMoment;
import de.splatgames.parison.cutscene.replay.fold.SceneSetting;
import de.splatgames.parison.cutscene.replay.fold.Standing;
import de.splatgames.parison.cutscene.replay.fold.Thing;
import de.splatgames.parison.cutscene.replay.time.Timeline;
import de.splatgames.parison.cutscene.replay.time.Timelines;
import de.splatgames.parison.cutscene.step.CoreStepKinds;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableType;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.WorldOverride;
import de.splatgames.parison.world.api.settings.VariantBinding;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.service.WorldService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * The world, the maps and short ways to write scenes down, for the tests of the replay.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Stage {

    /**
     * The map most happens on.
     */
    @NotNull
    static final DocumentRef VILLAGE = DocumentRef.of("village");

    /**
     * Another map, which no way leads to.
     */
    @NotNull
    static final DocumentRef CAVE = DocumentRef.of("cave");

    /**
     * The flags of the world, which are all off at first.
     */
    @NotNull
    static final List<String> FLAGS = List.of("0198d0c0-0000-7000-8000-000000000001",
            "0198d0c0-0000-7000-8000-000000000002", "0198d0c0-0000-7000-8000-000000000003");

    /**
     * The variable of the world, which is 0 at first.
     */
    @NotNull
    static final String COINS = "0198d0c0-0000-7000-8000-000000000004";

    /**
     * How many pixels a cell is wide and high.
     */
    static final int CELL = 16;

    /**
     * How many cells the maps are wide and high.
     */
    static final int SIZE = 12;

    /**
     * The world.
     */
    @NotNull
    static final World WORLD = world(List.of());

    /**
     * The steps there are.
     */
    @NotNull
    static final KnownSteps KINDS = KnownSteps.of(CoreStepKinds::all);

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private Stage() {
    }

    /**
     * Returns a world with the flags and the coins.
     *
     * @param variants how it chooses the variant of the maps
     * @return the world
     */
    @NotNull
    static World world(@NotNull final List<VariantBinding> variants) {
        return WorldService.of(new WorldSettings(Calendar.PLAIN, FLAGS.stream()
                .map(flag -> new FlagDeclaration(flag, "f" + FLAGS.indexOf(flag), "", false)).toList(),
                List.of(new VariableDeclaration(COINS, "coins", VariableType.INTEGER, "", new IntegerValue(0))),
                variants), Extensions.none());
    }

    /**
     * Returns a scene read on the maps of this class.
     *
     * @param scene the scene
     * @return the scene, read
     */
    @NotNull
    static SceneFold fold(@NotNull final Scene scene) {
        return SceneFold.of(SceneSetting.of(scene, KINDS, WORLD, new Plain()));
    }

    /**
     * Returns when everything happens.
     *
     * @param scene   the scene
     * @param answers the answers of the player
     * @return the timeline
     */
    @NotNull
    static Timeline time(@NotNull final Scene scene, @NotNull final Map<String, String> answers) {
        return Timelines.of(fold(scene), answers, "test", Map.of(), subject -> true);
    }

    /**
     * Returns a scene in the village.
     *
     * @param cast  who plays
     * @param steps what happens
     * @return the scene
     */
    @NotNull
    static Scene scene(@NotNull final List<CastMember> cast, @NotNull final SceneStep... steps) {
        return Scene.builder("test").map(VILLAGE).cast(cast).steps(List.of(steps)).build();
    }

    /**
     * Returns somebody who plays.
     *
     * @param id    their id
     * @param start where they are at first, or {@code null} for nowhere
     * @return them
     */
    @NotNull
    static CastMember member(@NotNull final String id, @Nullable final CastStart start) {
        return CastMember.of(Participant.extra(id, id)).from(start);
    }

    /**
     * Returns a cell of the village.
     *
     * @param cellX the column
     * @param cellY the row
     * @return the cell
     */
    @NotNull
    static Spot cell(final int cellX, final int cellY) {
        return Spot.cell(VILLAGE, cellX, cellY);
    }

    /**
     * Begins a step.
     *
     * @param <D>  the type of its data
     * @param id   its id
     * @param type its type
     * @param data its data
     * @return the step
     */
    @NotNull
    static <D> SceneStep.Builder step(@NotNull final String id, @NotNull final StepType<D> type,
                                      @NotNull final D data) {
        return SceneStep.builder(id, type.step(data));
    }

    /**
     * Begins a step of a module that is off.
     *
     * @param id its id
     * @return the step
     */
    @NotNull
    static SceneStep.Builder foreign(@NotNull final String id) {
        return SceneStep.builder(id, new ContributedPayload(PayloadType.parse("test.stub:dance"),
                new DataVersion(1),
                JsonNodeFactory.instance.objectNode()));
    }

    /**
     * Returns the way inside a step.
     *
     * @param step the step
     * @param way  the way
     * @return the place
     */
    @NotNull
    static Inside inside(@NotNull final String step, @NotNull final String way) {
        return new Inside(step, way);
    }

    /**
     * Returns the change of a flag.
     *
     * @param flag  the flag
     * @param value the value it gets
     * @return the change
     */
    @NotNull
    static Effect set(@NotNull final String flag, final boolean value) {
        return Effect.flag(FlagRef.of("world", flag), value);
    }

    /**
     * Returns the change that adds to the variable.
     *
     * @param value what to add
     * @return the change
     */
    @NotNull
    static Effect add(final int value) {
        return Effect.variable(VariableRef.of("world", COINS), Effect.Change.ADD, new IntegerValue(value));
    }

    /**
     * Returns the condition that a flag is on.
     *
     * @param flag the flag
     * @return the condition
     */
    @NotNull
    static Condition is(@NotNull final String flag) {
        return Terms.flag(FlagRef.of("world", flag));
    }

    /**
     * Writes a scene down for the message of a failed test.
     *
     * @param scene the scene
     * @return its stored form
     */
    @NotNull
    static String text(@NotNull final Scene scene) {
        return Scene.CODEC.encodeStart(JsonNodeOps.INSTANCE, scene).result().orElseThrow().toString()
                .replace("0198d0c0-0000-7000-8000-00000000000", "f");
    }

    /**
     * Returns the flags that differences set.
     *
     * @param world the differences
     * @return the values by the flags
     */
    @NotNull
    static Map<String, Boolean> overridden(@NotNull final WorldOverride world) {
        return world.flags().entrySet().stream()
                .collect(Collectors.toMap(flag -> flag.getKey().flag(), Map.Entry::getValue));
    }

    /**
     * Returns a whole number of the world.
     *
     * @param value the value
     * @return the number
     */
    static int amount(@NotNull final VariableValue value) {
        return Math.toIntExact(((IntegerValue) value).value());
    }

    /**
     * Writes down what is true as {@link SlowModel} does.
     *
     * @param moment the moment
     * @return the values by the things
     */
    @NotNull
    static Map<String, String> written(@NotNull final SceneMoment moment) {
        final Map<String, String> written = new TreeMap<>();
        things().forEach((name, thing) -> written.put(name, moment.isSure(thing) ? written(thing, moment.value(thing))
                : SlowModel.UNSURE));
        RandomScene.CAST.forEach(who -> written.put("look:" + who, moment.looks().getOrDefault(who, "own")));
        written.put("variant:season", moment.variant().values().getOrDefault("season", "base"));
        written.put("doubt", String.join(" ", moment.unsure()));
        return written;
    }

    /**
     * Returns everything that can change in a scene of {@link RandomScene}.
     *
     * @return the things by the names that {@link SlowModel} gives them
     */
    @NotNull
    static Map<String, Thing> things() {
        final Map<String, Thing> things = new TreeMap<>();
        FLAGS.forEach(flag -> things.put("flag:" + flag, new Thing(Thing.Kind.FLAG, flag)));
        things.put("variable:coins", new Thing(Thing.Kind.VARIABLE, COINS));
        things.put("camera", Thing.CAMERA);
        things.put("map", Thing.MAP);
        RandomScene.CAST.forEach(who -> things.put("person:" + who, Thing.person(who)));
        RandomScene.CHANNELS.forEach(channel -> things.put("sound:" + channel, Thing.sound(channel)));
        return things;
    }

    /**
     * Writes one thing down as {@link SlowModel} does.
     *
     * @param thing the thing
     * @param value what is known about it
     * @return the text
     */
    @NotNull
    static String written(@NotNull final Thing thing, @NotNull final Optional<Object> value) {
        return switch (thing.kind()) {
            case VARIABLE -> "" + amount((VariableValue) value.orElseThrow());
            case SOUND -> value.map(SceneMoment.Sound.class::cast)
                    .map(sound -> sound.file().asset() + " " + sound.volume()).orElse("silent");
            case CAMERA -> {
                final SceneMoment.CameraView view = (SceneMoment.CameraView) value.orElseThrow();
                yield view.to().map(Stage::written).orElse("player") + " " + view.zoom();
            }
            case MAP -> ((DocumentRef) value.orElseThrow()).id();
            case PERSON -> {
                final Standing standing = (Standing) value.orElseThrow();
                yield standing.spot().map(spot -> written(spot) + " "
                        + standing.facing().map(Enum::name).orElse(""))
                        .orElseGet(() -> standing.equals(Standing.AWAY) ? "away"
                                : standing.state().name().toLowerCase(Locale.ROOT) + " "
                                        + standing.facing().map(Enum::name).orElse(""));
            }
            default -> value.orElseThrow().toString();
        };
    }

    /**
     * Writes a cell down.
     *
     * @param spot the cell
     * @return the text
     */
    @NotNull
    private static String written(@NotNull final Spot spot) {
        final Spot.Cell cell = spot.as(Spot.CELL).orElseThrow();
        return cell.map().id() + " " + cell.x() + "," + cell.y();
    }

    /**
     * Maps without walls: everybody walks first along a row and then along a column, and cells in the last column
     * cannot be reached.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Plain implements Ground {

        /**
         * Creates the maps.
         */
        Plain() {
        }

        /**
         * Tells whether there is a map.
         *
         * @param map the map
         * @return whether it is one of the two
         */
        @Override
        public boolean knows(@NotNull final DocumentRef map) {
            return map.equals(VILLAGE) || map.equals(CAVE);
        }

        /**
         * Tells whether the cells of a map lie straight.
         *
         * @param map the map
         * @return whether it is one of the two
         */
        @Override
        public boolean isMeasured(@NotNull final DocumentRef map) {
            return knows(map);
        }

        /**
         * Returns where a spot is.
         *
         * @param spot the spot
         * @return its position, or empty for anything but a cell of the two maps
         */
        @NotNull
        @Override
        public Optional<Position> position(@NotNull final Spot spot) {
            return spot.as(Spot.CELL).filter(cell -> knows(cell.map()) && cell.x() >= 0 && cell.y() >= 0
                    && cell.x() < SIZE && cell.y() < SIZE).map(cell -> new Position(cell.map(),
                    new Point(cell.x() * CELL, cell.y() * CELL), cell.x(), cell.y()));
        }

        /**
         * Returns the way between two positions.
         *
         * @param from    the start
         * @param to      the goal
         * @param variant ignored
         * @return the way
         */
        @NotNull
        @Override
        public Way way(@NotNull final Position from, @NotNull final Position to,
                       @NotNull final VariantValues variant) {
            final Point corner = new Point(to.point().x(), from.point().y());
            final boolean open = to.cellX() < SIZE - 1;
            return new Way(open, new ArrayList<>(List.of(from.point(), corner, to.point())),
                    Math.abs(to.point().x() - from.point().x()) + Math.abs(to.point().y() - from.point().y()),
                    open ? Optional.empty() : Optional.of(corner));
        }

        /**
         * Tells whether a cell is free.
         *
         * @param map     the map
         * @param cellX   the column
         * @param cellY   the row
         * @param variant ignored
         * @return whether the map has it
         */
        @Override
        public boolean isFree(@NotNull final DocumentRef map, final int cellX, final int cellY,
                              @NotNull final VariantValues variant) {
            return cellX >= 0 && cellY >= 0 && cellX < SIZE && cellY < SIZE;
        }

        /**
         * Returns the usual pace.
         *
         * @param map the map
         * @return four cells a second
         */
        @Override
        public double usualPace(@NotNull final DocumentRef map) {
            return 4 * CELL;
        }
    }
}
