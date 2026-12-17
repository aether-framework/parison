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

package de.splatgames.parison.cutscene.replay.time;

import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.cutscene.replay.fold.Places;
import de.splatgames.parison.cutscene.replay.fold.SceneMoment;
import de.splatgames.parison.cutscene.replay.fold.SceneRun;
import de.splatgames.parison.cutscene.replay.fold.SceneSetting;
import de.splatgames.parison.cutscene.replay.fold.Standing;
import de.splatgames.parison.cutscene.replay.fold.Thing;
import de.splatgames.parison.cutscene.replay.fold.Touches;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.effect.FactKey;
import de.splatgames.parison.world.api.effect.FactValue;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;

/**
 * Writes moments of a scene down for the browser, without what the person may not see.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Moments {

    /**
     * Where somebody is of whom nobody can tell.
     */
    @NotNull
    private static final String UNKNOWN = Standing.State.UNKNOWN.name().toLowerCase(Locale.ROOT);

    /**
     * The maps the person may see.
     */
    @NotNull
    private final Ground ground;

    /**
     * The scene and what it is played on.
     */
    @NotNull
    private final SceneSetting setting;

    /**
     * Tells by its subject whether the person may know a fact of another module.
     */
    @NotNull
    private final Predicate<String> seen;

    /**
     * What the scene asks or changes of the world, with the name each has in the answer.
     */
    @NotNull
    private final Map<String, Thing> asked = new TreeMap<>();

    /**
     * What facts are called here; empty for those nobody asks for and those the person may not know.
     */
    @NotNull
    private final Map<FactKey, Optional<Thing>> shown = new HashMap<>();

    /**
     * Creates it for one run.
     *
     * @param setting the scene and what it is played on
     * @param seen    tells by its subject whether the person may know a fact of another module
     * @param run     the run the moments come from
     */
    Moments(@NotNull final SceneSetting setting, @NotNull final Predicate<String> seen, @NotNull final SceneRun run) {
        this.setting = setting;
        this.ground = setting.ground();
        this.seen = seen;
        run.steps().values().stream().flatMap(passed -> Stream.concat(Stream.of(passed.touches()),
                passed.ways().stream().map(SceneRun.PassedWay::touches))).forEach(this::note);
    }

    /**
     * Remembers what a step touches of the world.
     *
     * @param touches what it touches
     */
    private void note(@NotNull final Touches touches) {
        for (final Set<Thing> things : List.of(touches.reads(), touches.changes())) {
            for (final Thing thing : things) {
                final String kind = switch (thing.kind()) {
                    case FLAG, VARIABLE, INPUT, FACT -> thing.kind().name().toLowerCase(Locale.ROOT);
                    case TIME, PERSON, SOUND, CAMERA, MAP -> "";
                };
                if (!kind.isEmpty()) {
                    this.asked.put(kind + ":" + thing.name(), thing);
                }
            }
        }
    }

    /**
     * Writes a moment down.
     *
     * @param moment the moment
     * @return what the person may know of it
     */
    @NotNull
    Timeline.Moment of(@NotNull final SceneMoment moment) {
        final Map<String, Timeline.Person> people = new LinkedHashMap<>();
        moment.people().forEach((who, standing) -> people.put(who,
                person(standing, moment.isSure(Thing.person(who)), Optional.ofNullable(moment.looks().get(who))
                        .or(() -> this.setting.scene().cast(who).flatMap(CastMember::look)))));
        final Map<String, Timeline.Sound> sounds = new TreeMap<>();
        moment.sounds().forEach((channel, sound) -> sounds.put(channel,
                new Timeline.Sound(sound.file().asset().toString(), sound.volume(),
                        moment.isSure(Thing.sound(channel)))));
        final List<String> unsure = new ArrayList<>();
        if (!moment.isSure(Thing.MAP)) {
            unsure.add("map");
        }
        if (!moment.isSure(Thing.CAMERA)) {
            unsure.add("camera");
        }
        if (!moment.unsure().isEmpty()) {
            // Whatever is listed is known by itself; nobody can tell what there is besides.
            unsure.addAll(List.of("sounds", "variant"));
        }
        return new Timeline.Moment(moment.map().filter(this.ground::knows).map(DocumentRef::id), people,
                facts(moment), new Timeline.Camera(moment.camera().to().flatMap(this.ground::position)
                        .map(Moments::point), moment.camera().zoom()), sounds,
                Places.variant(this.setting, moment).values(), unsure);
    }

    /**
     * Writes down where somebody is.
     *
     * @param standing where they are
     * @param sure     whether nothing nobody can tell may have moved them
     * @param look     how they look, or empty for how they always do
     * @return the place, and nothing but the look where nobody can tell it
     */
    @NotNull
    private Timeline.Person person(@NotNull final Standing standing, final boolean sure,
                                   @NotNull final Optional<String> look) {
        if (!sure) {
            // Not even a map or a direction, or it reads as if they were there.
            return new Timeline.Person(UNKNOWN, Optional.empty(), Optional.empty(), Optional.empty(), look);
        }
        final Optional<Ground.Position> at = standing.spot().flatMap(this.ground::position);
        return new Timeline.Person(standing.state().name().toLowerCase(Locale.ROOT),
                standing.spot().flatMap(Places::map).filter(this.ground::knows).map(DocumentRef::id),
                at.map(Moments::point), standing.facing().map(facing -> facing.name().toLowerCase(Locale.ROOT)), look);
    }

    /**
     * Writes a place down.
     *
     * @param position the place
     * @return its point
     */
    @NotNull
    private static Timeline.Point point(@NotNull final Ground.Position position) {
        return new Timeline.Point(position.point().x(), position.point().y());
    }

    /**
     * Returns what a fact is called here.
     *
     * @param fact the fact
     * @return its name, or empty when the scene does not ask for it or the person may not know it
     */
    @NotNull
    private Optional<Thing> shown(@NotNull final FactKey fact) {
        final Thing thing = Thing.fact(fact);
        return this.asked.containsKey("fact:" + thing.name()) && this.seen.test(fact.subject()) ? Optional.of(thing)
                : Optional.empty();
    }

    /**
     * Writes down what is known of the world.
     *
     * @param moment the moment
     * @return the values by the names of the things, without those nobody can tell
     */
    @NotNull
    private Map<String, VariableValue> facts(@NotNull final SceneMoment moment) {
        final Map<Thing, Optional<VariableValue>> stored = new HashMap<>();
        moment.world().facts().forEach((fact, value) -> {
            this.shown.computeIfAbsent(fact, this::shown).ifPresent(thing -> stored.put(thing, value(value)));
        });
        final Map<String, VariableValue> known = new LinkedHashMap<>();
        this.asked.forEach((name, thing) -> {
            if (moment.isSure(thing)) {
                (thing.kind() == Thing.Kind.FACT ? stored.getOrDefault(thing, Optional.empty())
                        : moment.value(thing).flatMap(Moments::value)).ifPresent(value -> known.put(name, value));
            }
        });
        return known;
    }

    /**
     * Writes a value of the world down.
     *
     * @param value the value
     * @return the value, with a flag as 1 or 0; empty when nobody knows it
     */
    @NotNull
    private static Optional<VariableValue> value(@NotNull final Object value) {
        return switch (value) {
            case final Boolean flag -> Optional.of(new VariableValue.IntegerValue(flag ? 1 : 0));
            case final VariableValue variable -> Optional.of(variable);
            case final FactValue fact -> fact.value();
            case final String choice -> Optional.of(new VariableValue.TextValue(choice));
            default -> Optional.empty();
        };
    }
}
