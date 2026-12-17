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

package de.splatgames.parison.cutscene.check;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.cutscene.api.core.Changes;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.SceneTrigger;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.CutsceneFields;
import de.splatgames.parison.cutscene.api.step.Flashes;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.cutscene.replay.fold.SceneFold;
import de.splatgames.parison.cutscene.replay.fold.SceneOutline;
import de.splatgames.parison.cutscene.replay.fold.SceneRun;
import de.splatgames.parison.cutscene.replay.fold.SceneSetting;
import de.splatgames.parison.cutscene.replay.fold.SceneWays;
import de.splatgames.parison.cutscene.replay.fold.TooLargeException;
import de.splatgames.parison.cutscene.replay.time.MapGround;
import de.splatgames.parison.cutscene.replay.time.Timeline;
import de.splatgames.parison.cutscene.replay.time.Timelines;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.FactChange;
import de.splatgames.parison.world.api.effect.VariableChange;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Checks a scene: what is gone or missing, where skipping may not give what watching gives, and what flashes too
 * often.
 *
 * <p>It names flags and variables deleted from the world, characters, maps and places that are gone, people a step
 * names who are not in the cast, steps left unfinished, steps of modules that are off, steps that never play, steps
 * whose changes nobody knows, numbers added to in a scene that can start again, and flashing over the limits. The
 * platform does not tell a module when a flag is deleted, so the check looks at every reference itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneCheck implements DocumentCheck<Scene> {

    /**
     * The most findings one scene shows, besides its warnings about flashing: those are always shown, because an
     * export asks for the yes to exactly them.
     */
    static final int MOST = 300;

    /**
     * Creates the check.
     */
    public SceneCheck() {
    }

    /**
     * Checks a scene with what the project holds.
     *
     * @param document the scene
     * @param context  the project
     */
    @Override
    public void check(@NotNull final ProjectDocument<Scene> document, @NotNull final CheckContext context) {
        check(document, context, KnownSteps.of(context.extensions()));
    }

    /**
     * Checks a scene with what the project holds and the kinds of steps given, for code that sees the kinds through
     * their service and not the contributions themselves, such as an action.
     *
     * @param document the scene
     * @param context  the project; its contributions are not read
     * @param kinds    the kinds of steps there are
     */
    public void check(@NotNull final ProjectDocument<Scene> document, @NotNull final CheckContext context,
                      @NotNull final KnownSteps kinds) {
        final Services services = context.services();
        final Optional<Maps> maps = services.find(MapApi.MAPS);
        // Parison's problems list shows a check no documents of another module: the Characters service knows them.
        final Set<String> characters = services.find(NpcApi.CHARACTERS)
                .map(known -> known.characters().stream().map(character -> character.character().id()))
                .orElseGet(() -> context.documents().documents(NpcApi.CHARACTER).stream().map(ProjectDocument::id))
                .collect(Collectors.toSet());
        final Set<String> mapIds = context.documents().documents(MapApi.MAP).stream().map(ProjectDocument::id)
                .collect(Collectors.toSet());
        final Predicate<String> map = maps.<Predicate<String>>map(known -> id -> known.map(id).isPresent())
                .orElse(mapIds::contains);
        check(document, new Sources(kinds, services.find(WorldApi.WORLD_SERVICE),
                maps.<Ground>map(MapGround::new).orElse(Ground.NONE), services, characters::contains,
                Optional.of(map), maps.map(known -> place -> known.location(place).isPresent())), context::report);
    }

    /**
     * Checks a scene with the sources given.
     *
     * @param document the scene
     * @param sources  what the project holds
     * @param report   takes what was found
     */
    static void check(@NotNull final ProjectDocument<Scene> document, @NotNull final Sources sources,
                      @NotNull final Consumer<Problem> report) {
        new Run(document, sources).check(report);
    }

    /**
     * What the project holds that the check needs.
     *
     * @param kinds     the kinds of steps there are
     * @param world     the world; empty when the World module is off, so the ways through the scene are not followed
     * @param ground    the ground people walk on
     * @param services  the services of the project
     * @param character tells by its document id whether a character is there
     * @param map       tells by its id whether a map is there; empty when nobody knows
     * @param place     tells whether a place is there; empty when nobody knows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Sources(@NotNull KnownSteps kinds, @NotNull Optional<World> world, @NotNull Ground ground,
                   @NotNull Services services, @NotNull Predicate<String> character,
                   @NotNull Optional<Predicate<String>> map, @NotNull Optional<Predicate<LocationRef>> place) {
    }

    /**
     * One check of one scene.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Run {

        /**
         * The scene.
         */
        @NotNull
        private final ProjectDocument<Scene> document;

        /**
         * What the project holds.
         */
        @NotNull
        private final Sources sources;

        /**
         * What was found about the scene itself, in order.
         */
        @NotNull
        private final List<Problem> scene = new ArrayList<>();

        /**
         * What was found at each step, by its id.
         */
        @NotNull
        private final Map<String, List<Problem>> steps = new HashMap<>();

        /**
         * Starts a check.
         *
         * @param document the scene
         * @param sources  what the project holds
         */
        Run(@NotNull final ProjectDocument<Scene> document, @NotNull final Sources sources) {
            this.document = document;
            this.sources = sources;
        }

        /**
         * Checks and reports, the scene first, then each step in stored order.
         *
         * @param report takes what was found
         */
        void check(@NotNull final Consumer<Problem> report) {
            final Scene content = this.document.content();
            content.map().ifPresent(map -> {
                if (isMapGone(map.id())) {
                    this.scene.add(Finding.MAP_GONE.at(place(DocumentPath.ROOT.property("map"))));
                }
            });
            if (!content.trigger().equals(SceneTrigger.named())) {
                gone(encode(SceneTrigger.CODEC, content.trigger()), DocumentPath.ROOT.property("trigger"), null);
                content.trigger().place().ifPresent(spot -> spot(spot, DocumentPath.ROOT.property("trigger"), null));
            }
            if (!content.world().equals(WorldOverride.EMPTY)) {
                gone(encode(WorldOverride.CODEC, content.world()), DocumentPath.ROOT.property("world"), null);
            }
            for (final CastMember member : content.cast()) {
                member.participant().flatMap(participant -> participant.character()).ifPresent(character -> {
                    if (!this.sources.character().test(character.character().id())) {
                        this.scene.add(Finding.CHARACTER_GONE.at(place(
                                DocumentPath.ROOT.property("cast").element(member.id()))));
                    }
                });
            }
            for (final SceneStep step : content.steps()) {
                step(step);
            }
            replay();
            final List<Problem> all = new ArrayList<>(this.scene);
            for (final SceneStep step : content.steps()) {
                all.addAll(this.steps.getOrDefault(step.id(), List.of()));
            }
            all.stream().limit(MOST).forEach(report);
            all.stream().skip(MOST).filter(problem -> problem.code().equals(Finding.FLASHING.code())
                    || problem.code().equals(Finding.RED_FLASHING.code())).forEach(report);
            if (all.size() > MOST) {
                report.accept(Finding.MORE.at(place(DocumentPath.ROOT)));
            }
        }

        /**
         * Checks what a step names.
         *
         * @param step the step
         */
        private void step(@NotNull final SceneStep step) {
            gone(encode(SceneStep.CODEC, step), path(step.id()), step.id());
            final Optional<ContributedPayload> payload = step.payload();
            if (payload.isEmpty()) {
                return;
            }
            final Optional<StepKind> kind = this.sources.kinds().kindOf(payload.get());
            if (kind.isEmpty()) {
                add(step.id(), Finding.MODULE_OFF);
                return;
            }
            final Set<String> strangers = new LinkedHashSet<>();
            for (final Field field : kind.get().fields().fields()) {
                final JsonNode value = payload.get().data().path(field.id());
                if (field.type().equals(CutsceneFields.CAST_MEMBER) && value.isString()
                        && !value.stringValue().isBlank() && isStranger(value.stringValue())) {
                    strangers.add(value.stringValue());
                } else if (field.type().equals(CutsceneFields.SPOT) && value.isObject()) {
                    Spot.CODEC.parse(JsonNodeOps.INSTANCE, value).result().ifPresent(spot -> {
                        spot.as(Spot.NEAR).map(Spot.Near::who).filter(this::isStranger).ifPresent(strangers::add);
                        spot(spot, path(step.id()), step.id());
                    });
                }
            }
            if (!strangers.isEmpty()) {
                add(step.id(), Finding.CAST_MISSING, String.join(", ", strangers));
            }
            final List<Field> missing = kind.get().missing(payload.get());
            if (missing.isEmpty() && this.sources.kinds().reading(payload.get()).isEmpty()) {
                add(step.id(), Finding.MODULE_CANNOT_READ);
            } else if (!missing.isEmpty()) {
                add(step.id(), Finding.UNFINISHED, (Finding.Localized) language -> missing.stream()
                        .map(field -> field.label().in(language)).collect(Collectors.joining(", ")));
            }
        }

        /**
         * Follows the ways through the scene, when the world is known: what never plays, what nobody can promise
         * to leave the same when skipped, and what flashes too often.
         */
        private void replay() {
            final Scene content = this.document.content();
            final SceneOutline outline = SceneOutline.of(content, this.sources.kinds());
            for (final SceneStep lost : outline.lost()) {
                add(lost.id(), Finding.NO_PLACE);
            }
            final Map<String, Flashes> flashes = new LinkedHashMap<>();
            for (final SceneOutline.Node node : outline.order()) {
                node.step().payload().ifPresent(payload -> node.kind().ifPresent(kind -> {
                    flashes.put(node.id(), kind.flashes(payload));
                    if (!content.trigger().isOnce() && node.data(CoreSteps.CHANGE).map(this::addsUp).orElse(false)) {
                        add(node.id(), Finding.ADDS_AGAIN);
                    }
                }));
            }
            Optional<Timeline> timeline = Optional.empty();
            if (this.sources.world().isPresent()) {
                try {
                    final SceneFold fold = SceneFold.of(new SceneSetting(content, this.sources.kinds(),
                            this.sources.world().get(), this.sources.ground(), this.sources.services(),
                            WorldOverride.EMPTY, Map.of(), () -> { }));
                    final SceneWays ways = fold.ways();
                    final SceneRun run = fold.run(Map.of());
                    for (final SceneOutline.Node node : outline.order()) {
                        final SceneRun.Passed passed = run.steps().get(node.id());
                        if (!node.isForeign() && passed != null && passed.touches().changesAll()) {
                            add(node.id(), Finding.SKIP_UNKNOWN);
                        }
                        if (ways.isComplete() && !ways.isReached(node.id())) {
                            add(node.id(), Finding.NEVER_PLAYS);
                        }
                    }
                    if (!ways.isComplete()) {
                        this.scene.add(Finding.WAYS_UNCHECKED.at(place(DocumentPath.ROOT)));
                    }
                    timeline = Optional.of(Timelines.of(fold, Map.of(), "check", Map.of(), subject -> true));
                } catch (final TooLargeException tooLarge) {
                    this.scene.add(Finding.TOO_LARGE.at(place(DocumentPath.ROOT)));
                    timeline = Optional.empty();
                }
            }
            for (final Flashing.Found found : Flashing.of(outline, flashes, timeline)) {
                add(found.step(), found.red() ? Finding.RED_FLASHING : Finding.FLASHING,
                        Math.round(found.flashes() * 10) / 10.0, Math.round(found.area() * 100));
            }
        }

        /**
         * Tells whether changes add to a number.
         *
         * @param changes the changes
         * @return whether one of them adds
         */
        private boolean addsUp(@NotNull final Changes changes) {
            for (final Effect effect : changes.effects()) {
                if (effect.as(Effect.VARIABLE).map(VariableChange::change).or(() -> effect.as(Effect.FACT)
                        .map(FactChange::change)).filter(Effect.Change.ADD::equals).isPresent()) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Names deleted flags and variables in stored data, each kind once.
         *
         * @param stored the data
         * @param path   where it lies
         * @param step   the step it belongs to; {@code null} for the scene itself
         */
        private void gone(@NotNull final Optional<JsonNode> stored, @NotNull final DocumentPath path,
                          @Nullable final String step) {
            if (this.sources.world().isEmpty() || stored.isEmpty()) {
                return;
            }
            final Set<Finding> found = new LinkedHashSet<>();
            walk(stored.get(), this.sources.world().get(), found);
            for (final Finding finding : found) {
                if (step == null) {
                    this.scene.add(finding.at(place(path)));
                } else {
                    add(step, finding);
                }
            }
        }

        /**
         * Looks for references to flags and variables the world no longer has.
         *
         * @param node  the data
         * @param world the world
         * @param found takes what is gone
         */
        private static void walk(@NotNull final JsonNode node, @NotNull final World world,
                                 @NotNull final Set<Finding> found) {
            if (node.isObject() && node.path("world").isObject() && node.path("world").path("document").isString()) {
                final JsonNode flag = node.path("flag");
                if (flag.isString() && world.settings().flag(flag.stringValue()).isEmpty()) {
                    found.add(Finding.FLAG_GONE);
                }
                final JsonNode variable = node.path("variable");
                if (variable.isString() && world.settings().variable(variable.stringValue()).isEmpty()) {
                    found.add(Finding.VARIABLE_GONE);
                }
            }
            for (final JsonNode child : node) {
                walk(child, world, found);
            }
        }

        /**
         * Checks that the map and the place of a spot are there.
         *
         * @param spot the spot
         * @param path where it lies
         * @param step the step it belongs to; {@code null} for the scene itself
         */
        private void spot(@NotNull final Spot spot, @NotNull final DocumentPath path, @Nullable final String step) {
            final Optional<String> map = spot.as(Spot.PLACE).map(place -> place.map().id())
                    .or(() -> spot.as(Spot.CELL).map(cell -> cell.map().id()))
                    .or(() -> spot.as(Spot.FREE).map(free -> free.map().id()));
            Finding finding = null;
            if (map.isPresent() && isMapGone(map.get())) {
                finding = Finding.MAP_GONE;
            } else if (spot.as(Spot.PLACE).filter(place -> this.sources.place()
                    .map(known -> !known.test(place)).orElse(false)).isPresent()) {
                finding = Finding.PLACE_GONE;
            }
            if (finding == null) {
                return;
            }
            if (step == null) {
                this.scene.add(finding.at(place(path)));
            } else {
                add(step, finding);
            }
        }

        /**
         * Tells whether a map is known to be gone.
         *
         * @param map the id of the map
         * @return whether it is gone
         */
        private boolean isMapGone(@NotNull final String map) {
            return this.sources.map().map(known -> !known.test(map)).orElse(false);
        }

        /**
         * Tells whether somebody is not in the cast.
         *
         * @param member the id a step names
         * @return whether the cast has nobody of that id
         */
        private boolean isStranger(@NotNull final String member) {
            return this.document.content().cast(member).isEmpty();
        }

        /**
         * Adds a finding at a step, at most once.
         *
         * @param step    the id of the step
         * @param finding what was found
         * @param values  the numbers or names the text holds
         */
        private void add(@NotNull final String step, @NotNull final Finding finding, @NotNull final Object... values) {
            final List<Problem> found = this.steps.computeIfAbsent(step, id -> new ArrayList<>());
            if (found.stream().noneMatch(problem -> problem.code().equals(finding.code()))) {
                found.add(finding.at(place(path(step)), values));
            }
        }

        /**
         * Returns the path of a step.
         *
         * @param step the id of the step
         * @return the path
         */
        @NotNull
        private static DocumentPath path(@NotNull final String step) {
            return DocumentPath.ROOT.property("steps").element(step);
        }

        /**
         * Returns a place in the scene.
         *
         * @param path the path
         * @return the place
         */
        @NotNull
        private Place place(@NotNull final DocumentPath path) {
            return Place.of(this.document, path);
        }

        /**
         * Writes a value as stored data.
         *
         * @param codec the codec
         * @param value the value
         * @param <T>   the type of the value
         * @return the data; empty when it cannot be written
         */
        @NotNull
        private static <T> Optional<JsonNode> encode(
                @NotNull final Codec<T> codec, @NotNull final T value) {
            return codec.encodeStart(JsonNodeOps.INSTANCE, value).result();
        }
    }
}
