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

package de.splatgames.parison.cutscene.replay.fold;

import de.splatgames.parison.cutscene.api.core.Camera;
import de.splatgames.parison.cutscene.api.core.Changes;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Memory;
import de.splatgames.parison.cutscene.api.core.SoundFade;
import de.splatgames.parison.cutscene.api.core.SoundStart;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.Outcome;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepLength;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.npc.api.schedule.Facing;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.WorldMoment;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What a step does to the moment it plays in.
 *
 * <p>Going along one way and going along all of them both use these rules and have none of their own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Rules {

    /**
     * What stands for the changes of a step whose kind is not there or fails.
     */
    @NotNull
    private static final List<SceneChange> UNKNOWN = List.of(SceneChange.unknown(
            LocalizedText.of("Nobody can tell what this step changes", Map.of(
                    "de", "Was dieser Schritt ändert, lässt sich nicht sagen",
                    "ja", "このステップが何を変えるかは分かりません"))));

    /**
     * The scene and what it is played on.
     */
    @NotNull
    private final SceneSetting setting;

    /**
     * The moment before the scene.
     */
    @NotNull
    private final SceneMoment before;

    /**
     * Creates the rules for a scene.
     *
     * @param setting the scene and what it is played on
     */
    Rules(@NotNull final SceneSetting setting) {
        this.setting = setting;
        this.before = SceneStart.of(setting);
    }

    /**
     * Returns the moment the first step plays in.
     *
     * @return the moment; a scene in another time lies over the real one like a memory
     */
    @NotNull
    Layer start() {
        final Layer real = new Layer(this.before, Map.of(), null);
        return isElsewhen() ? new Layer(this.before.withWorld(under(this.before, this.setting.scene().world())),
                Map.of(), real) : real;
    }

    /**
     * Returns what is true when the scene is over.
     *
     * @param end where the scene ended, in however many memories
     * @return the moment after the scene, with everybody who goes back to their day where they came from
     */
    @NotNull
    Layer after(@NotNull final Layer end) {
        Layer after = end.bottom();
        if (!isElsewhen()) {
            final List<Thing> back = new ArrayList<>();
            for (final CastMember member : this.setting.scene().cast()) {
                if (member.goesBack()) {
                    final Thing person = Thing.person(member.id());
                    back.add(person);
                    after = after.with(moment -> moment.withPerson(member.id(), this.before.person(member.id()))
                            .withSure(person));
                }
            }
            after = after.settled(back);
        }
        return after;
    }

    /**
     * Tells whether the whole scene plays in another time.
     *
     * @return whether its world differs from the real one
     */
    private boolean isElsewhen() {
        return !this.setting.scene().world().equals(WorldOverride.EMPTY);
    }

    /**
     * Returns the world of a moment with differences. This and {@link #overridden} alone know how they are stored.
     *
     * @param moment      the moment
     * @param differences the differences
     * @return the world
     */
    @NotNull
    private static WorldMoment under(@NotNull final SceneMoment moment, @NotNull final WorldOverride differences) {
        return moment.world().under(differences);
    }

    /**
     * Returns the things differences of a world set.
     *
     * @param differences the differences
     * @return the things
     */
    @NotNull
    private static List<Thing> overridden(@NotNull final WorldOverride differences) {
        final List<Thing> things = new ArrayList<>();
        differences.flags().keySet().forEach(flag -> things.add(new Thing(Thing.Kind.FLAG, flag.flag())));
        differences.variables().keySet().forEach(variable ->
                things.add(new Thing(Thing.Kind.VARIABLE, variable.variable())));
        differences.inputs().keySet().forEach(input -> things.add(new Thing(Thing.Kind.INPUT, input)));
        differences.facts().keySet().forEach(fact -> things.add(Thing.fact(fact)));
        if (differences.minute().isPresent() || differences.weekday().isPresent() || differences.period().isPresent()
                || differences.dayOfPeriod().isPresent()) {
            things.add(Thing.TIME);
        }
        return things;
    }

    /**
     * Tells whether a condition holds.
     *
     * @param condition the condition
     * @param moment    the moment
     * @return the answer; unknown where a step whose changes nobody knows may have changed what the condition reads
     */
    @NotNull
    Truth truth(@NotNull final Condition condition, @NotNull final SceneMoment moment) {
        if (condition.equals(Condition.ALWAYS)) {
            return Truth.TRUE;
        }
        if (!moment.unsure().isEmpty()) {
            final Touches read = Touches.of(this.setting.scene(), condition);
            if (read.readsAll() || !read.reads().stream().allMatch(moment::isSure)) {
                return Truth.UNKNOWN;
            }
        }
        return this.setting.world().evaluate(condition, moment.world(), MomentContext.scope(this.setting, moment))
                .truth();
    }

    /**
     * Returns what happens in a step apart from its ways.
     *
     * @param node   the step
     * @param moment the moment it plays in
     * @return its changes, and what it touches
     */
    @NotNull
    Happening happening(@NotNull final SceneOutline.Node node, @NotNull final SceneMoment moment) {
        this.setting.watch().run();
        final MomentContext context = new MomentContext(this.setting, moment);
        final List<SceneChange> changes = ask(node, context, StepKind::changes, UNKNOWN);
        final Touches.Draft touches = new Touches.Draft(this.setting.scene()).reads(node.step().when());
        changes.forEach(change -> touch(change, touches));
        context.asked().forEach(who -> touches.reads(Thing.person(who)));
        if (context.isWorldAsked()) {
            touches.readsAll();
        }
        node.data(CoreSteps.WALK).ifPresent(walk -> touches.reads(Thing.person(walk.who())));
        node.data(CoreSteps.CAMERA).ifPresent(camera -> touches.reads(Thing.CAMERA).changes(Thing.CAMERA)
                .reads(camera.to().orElse(null)));
        node.data(CoreSteps.SOUND_START).ifPresent(sound -> touches.changes(Thing.sound(sound.channel())));
        node.data(CoreSteps.SOUND_FADE).ifPresent(sound -> touches.reads(Thing.sound(sound.channel()))
                .changes(Thing.sound(sound.channel())));
        node.data(CoreSteps.SOUND_STOP).ifPresent(sound -> touches.changes(Thing.sound(sound.channel())));
        if (node.data(CoreSteps.MEMORY).isPresent()) {
            touches.readsAll().changesAll();
        }
        if (node.data(CoreSteps.END).isPresent()) {
            touches.readsAll();
        }
        return new Happening(changes, touches.done());
    }

    /**
     * Returns what a step reads that does not play.
     *
     * @param node the step
     * @return what its condition reads
     */
    @NotNull
    Touches reads(@NotNull final SceneOutline.Node node) {
        return Touches.of(this.setting.scene(), node.step().when());
    }

    /**
     * Returns the ways through a step with steps inside.
     *
     * @param node   the step
     * @param moment the moment it plays in
     * @return its ways in their order, none for a step without any or one whose kind is not there
     */
    @NotNull
    List<Way> ways(@NotNull final SceneOutline.Node node, @NotNull final SceneMoment moment) {
        final List<Way> ways = new ArrayList<>();
        final boolean asks = asks(node);
        boolean open = true;
        for (final Outcome outcome : ask(node, new MomentContext(this.setting, moment), StepKind::outcomes,
                List.<Outcome>of())) {
            final Truth truth = truth(outcome.when(), moment);
            ways.add(new Way(outcome, truth, open && truth != Truth.FALSE));
            // Without somebody who answers, the first way whose condition holds is taken and no later one.
            open &= asks || truth != Truth.TRUE;
        }
        return ways;
    }

    /**
     * Tells whether the player picks the way through a step.
     *
     * @param node the step
     * @return whether it waits for an answer
     */
    static boolean asks(@NotNull final SceneOutline.Node node) {
        return node.kind().filter(kind -> kind.length().kind() == StepLength.Kind.UNTIL_PLAYER).isPresent();
    }

    /**
     * Returns what a way touches when it is taken.
     *
     * @param outcome the way
     * @return what its changes and its condition touch
     */
    @NotNull
    Touches touches(@NotNull final Outcome outcome) {
        final Touches.Draft touches = new Touches.Draft(this.setting.scene()).reads(outcome.when());
        outcome.changes().forEach(change -> touch(change, touches));
        return touches.done();
    }

    /**
     * Adds what a change touches.
     *
     * @param change  the change
     * @param touches what is touched so far
     */
    private static void touch(@NotNull final SceneChange change, @NotNull final Touches.Draft touches) {
        change.as(SceneChange.WORLD).ifPresent(effect -> {
            final Optional<Thing> thing = effect.isKnown() ? Thing.of(effect) : Optional.empty();
            thing.ifPresentOrElse(touches::changes, touches::changesAll);
            thing.filter(changed -> adds(effect)).ifPresent(touches::reads);
        });
        // Where only the place changes, the look in a direction stays, and the other way round.
        change.as(SceneChange.PLACED).ifPresent(placed -> touches.changes(Thing.person(placed.who()))
                .reads(Thing.person(placed.who())).reads(placed.at()));
        change.as(SceneChange.TURNED).ifPresent(turned -> touches.changes(Thing.person(turned.who()))
                .reads(Thing.person(turned.who())).reads(turned.toward().orElse(null)));
        change.as(SceneChange.LEFT).ifPresent(who -> touches.changes(Thing.person(who)));
        change.as(SceneChange.MAP).ifPresent(map -> touches.changes(Thing.MAP));
        change.as(SceneChange.UNKNOWN).ifPresent(why -> touches.changesAll());
    }

    /**
     * Tells whether an effect needs the value before it.
     *
     * @param effect the effect
     * @return whether it adds to a variable or a fact
     */
    private static boolean adds(@NotNull final Effect effect) {
        return effect.as(Effect.VARIABLE).filter(change -> change.change() == Effect.Change.ADD).isPresent()
                || effect.as(Effect.FACT).filter(change -> change.change() == Effect.Change.ADD).isPresent();
    }

    /**
     * Plays a step apart from its ways.
     *
     * @param node      the step
     * @param happening what happens in it
     * @param layer     the moment it plays in
     * @return the moment after it
     */
    @NotNull
    Layer play(@NotNull final SceneOutline.Node node, @NotNull final Happening happening,
               @NotNull final Layer layer) {
        Layer after = change(node, happening.changes(), layer);
        final Optional<Camera> camera = node.data(CoreSteps.CAMERA);
        if (camera.isPresent()) {
            after = after.with(moment -> moment.withCamera(new SceneMoment.CameraView(
                    camera.get().to().flatMap(spot -> Places.resolve(this.setting, spot, moment)),
                    camera.get().zoom().orElse(moment.camera().zoom()))).withSure(Thing.CAMERA,
                            camera.get().to().map(spot -> Places.isSure(spot, moment)).orElse(true)
                                    && (camera.get().zoom().isPresent() || moment.isSure(Thing.CAMERA))))
                    .settled(List.of(Thing.CAMERA));
        }
        final Optional<SoundStart> start = node.data(CoreSteps.SOUND_START);
        if (start.isPresent()) {
            after = sound(after, start.get().channel(), start.filter(SoundStart::loops)
                    .map(sound -> new SceneMoment.Sound(sound.file(), sound.volume().orElse(1.0))), true);
        }
        final Optional<SoundFade> fade = node.data(CoreSteps.SOUND_FADE);
        if (fade.isPresent()) {
            after = sound(after, fade.get().channel(), Optional
                    .ofNullable(after.moment().sounds().get(fade.get().channel())).filter(now -> fade.get().to() > 0)
                    .map(now -> new SceneMoment.Sound(now.file(), fade.get().to())), fade.get().to() <= 0
                            || after.moment().isSure(Thing.sound(fade.get().channel())));
        }
        final Optional<String> silent = node.data(CoreSteps.SOUND_STOP).map(stop -> stop.channel());
        return silent.isPresent() ? sound(after, silent.get(), Optional.empty(), true) : after;
    }

    /**
     * Sets what sounds on a channel.
     *
     * @param layer   the moment before
     * @param channel the channel
     * @param sound   the sound, or empty for silence
     * @param sure    whether that is known
     * @return the moment after
     */
    @NotNull
    private static Layer sound(@NotNull final Layer layer, @NotNull final String channel,
                               @NotNull final Optional<SceneMoment.Sound> sound, final boolean sure) {
        final Thing thing = Thing.sound(channel);
        return layer.with(moment -> moment.withSound(channel, sound).withSure(thing, sure)).settled(List.of(thing));
    }

    /**
     * Goes into a way of a step.
     *
     * @param node  the step
     * @param way   the way
     * @param layer the moment the step plays in
     * @return the moment the first step inside plays in
     */
    @NotNull
    Layer enter(@NotNull final SceneOutline.Node node, @NotNull final Way way, @NotNull final Layer layer) {
        final Layer inside = node.data(CoreSteps.MEMORY).map(memory -> remember(memory, layer)).orElse(layer);
        return change(node, way.outcome().changes(), inside);
    }

    /**
     * Leaves a way of a step.
     *
     * @param node  the step
     * @param layer the moment after the last step inside
     * @return the moment after the step; outside of a memory everything is as it was before it
     */
    @NotNull
    Layer leave(@NotNull final SceneOutline.Node node, @NotNull final Layer layer) {
        return node.data(CoreSteps.MEMORY).isPresent() && layer.below() != null ? layer.below() : layer;
    }

    /**
     * Lays a memory over a moment.
     *
     * @param memory what is different in the memory
     * @param layer  the moment before it
     * @return the moment inside, over the one before
     */
    @NotNull
    private Layer remember(@NotNull final Memory memory, @NotNull final Layer layer) {
        final SceneMoment outside = layer.moment();
        final List<Thing> set = new ArrayList<>(memory.world().map(Rules::overridden).orElseGet(List::of));
        SceneMoment inside = memory.world().map(world -> outside.withWorld(under(outside, world))).orElse(outside);
        if (memory.map().isPresent()) {
            inside = inside.withMap(memory.map().get());
            set.add(Thing.MAP);
        }
        final Map<String, String> looks = new LinkedHashMap<>(inside.looks());
        looks.putAll(memory.looks());
        final Map<String, String> variant = new LinkedHashMap<>(inside.variant().values());
        variant.putAll(memory.variant());
        inside = new SceneMoment(inside.world(), inside.map(), inside.people(), inside.camera(), inside.sounds(),
                looks, VariantValues.of(variant), inside.unsure(), inside.sure());
        for (final Thing thing : set) {
            inside = inside.withSure(thing);
        }
        final List<Thing> changed = new ArrayList<>(set);
        // In the order of the cast, so that whoever is put near somebody finds them where the memory puts them.
        for (final CastMember member : this.setting.scene().cast()) {
            final Spot spot = memory.places().get(member.id());
            if (spot != null) {
                final Thing person = Thing.person(member.id());
                changed.add(person);
                inside = inside.withPerson(member.id(), Places.resolve(this.setting, spot, inside)
                        .map(place -> Standing.at(place, Optional.empty())).orElse(Standing.UNKNOWN))
                        .withSure(person, Places.isSure(spot, inside));
            }
        }
        return new Layer(inside, layer.also(), layer).settled(changed);
    }

    /**
     * Makes changes one after another.
     *
     * @param node    the step they belong to
     * @param changes the changes
     * @param layer   the moment before
     * @return the moment after
     */
    @NotNull
    private Layer change(@NotNull final SceneOutline.Node node, @NotNull final List<SceneChange> changes,
                         @NotNull final Layer layer) {
        final boolean lasts = node.data(CoreSteps.CHANGE).filter(Changes::lasts).isPresent();
        Layer after = layer;
        for (final SceneChange change : changes) {
            after = change(node, change, after, lasts);
        }
        return after;
    }

    /**
     * Makes one change.
     *
     * @param node   the step it belongs to
     * @param change the change
     * @param layer  the moment before
     * @param lasts  whether it is made outside of every open memory, too
     * @return the moment after
     */
    @NotNull
    private Layer change(@NotNull final SceneOutline.Node node, @NotNull final SceneChange change,
                         @NotNull final Layer layer, final boolean lasts) {
        final Touches.Draft draft = new Touches.Draft(this.setting.scene());
        touch(change, draft);
        final Touches touches = draft.done();
        SceneMoment moment = apply(node, change, layer.moment());
        // What is made from something nobody knows is not known either. Who is put somewhere is known again.
        final boolean known = change.as(SceneChange.PLACED).map(placed -> Places.isSure(placed.at(), layer.moment()))
                .orElseGet(() -> touches.reads().stream().allMatch(layer.moment()::isSure));
        for (final Thing thing : touches.changes()) {
            moment = moment.withSure(thing, known);
        }
        final Layer below = layer.below() != null && lasts ? change(node, change, layer.below(), true)
                : layer.below();
        return new Layer(moment, layer.also(), below).settled(List.copyOf(touches.changes()));
    }

    /**
     * Returns the moment after a change.
     *
     * @param node   the step the change belongs to
     * @param change the change
     * @param moment the moment before
     * @return the moment after
     */
    @NotNull
    private SceneMoment apply(@NotNull final SceneOutline.Node node, @NotNull final SceneChange change,
                              @NotNull final SceneMoment moment) {
        final Optional<Effect> effect = change.as(SceneChange.WORLD);
        if (effect.isPresent()) {
            return effect.get().isKnown() ? moment.withWorld(moment.world().apply(effect.get()))
                    : moment.withUnsure(node.id());
        }
        final Optional<SceneChange.Placed> placed = change.as(SceneChange.PLACED);
        if (placed.isPresent()) {
            return isCast(placed.get().who()) ? moment.withPerson(placed.get().who(), placed(node, placed.get(),
                    moment)) : moment;
        }
        final Optional<SceneChange.Turned> turned = change.as(SceneChange.TURNED);
        if (turned.isPresent()) {
            final Standing standing = moment.person(turned.get().who());
            final Optional<Facing> facing = turned.get().facing().or(() -> turned.get().toward()
                    .flatMap(spot -> Places.resolve(this.setting, spot, moment)).flatMap(to -> standing.spot()
                            .flatMap(from -> Places.facing(this.setting, from, to))));
            return isCast(turned.get().who()) ? moment.withPerson(turned.get().who(), standing.turned(facing))
                    : moment;
        }
        final Optional<String> left = change.as(SceneChange.LEFT);
        if (left.isPresent()) {
            return isCast(left.get()) ? moment.withPerson(left.get(), Standing.AWAY) : moment;
        }
        return change.as(SceneChange.MAP).map(moment::withMap).orElseGet(() -> moment.withUnsure(node.id()));
    }

    /**
     * Returns where somebody is after they were placed.
     *
     * @param node   the step that places them
     * @param placed where to
     * @param moment the moment before
     * @return where they are; unknown when nobody can tell where that is, or where they stop on the way
     */
    @NotNull
    private Standing placed(@NotNull final SceneOutline.Node node, @NotNull final SceneChange.Placed placed,
                            @NotNull final SceneMoment moment) {
        final Optional<Spot> to = Places.resolve(this.setting, placed.at(), moment);
        final Optional<Walk> walk = node.data(CoreSteps.WALK);
        if (to.isEmpty() || (walk.isPresent() && Walk.STOP.equals(walk.get().blocked())
                && !isOpen(placed.who(), to.get(), moment))) {
            return Standing.UNKNOWN;
        }
        // Whoever walks looks where they walk, which the way decides and not the scene.
        return Standing.at(to.get(), walk.isPresent() ? placed.facing()
                : placed.facing().or(() -> Optional.of(Thing.person(placed.who())).filter(moment::isSure)
                        .flatMap(sure -> moment.person(placed.who()).facing())));
    }

    /**
     * Tells whether somebody can walk to a place.
     *
     * @param who    the id in the cast
     * @param to     the place
     * @param moment the moment they start at
     * @return whether a way is known to be open
     */
    private boolean isOpen(@NotNull final String who, @NotNull final Spot to, @NotNull final SceneMoment moment) {
        final Optional<Ground.Position> from = moment.isSure(Thing.person(who))
                ? moment.person(who).spot().flatMap(this.setting.ground()::position) : Optional.empty();
        final Optional<Ground.Position> goal = this.setting.ground().position(to);
        this.setting.watch().run();
        return from.isPresent() && goal.isPresent() && from.get().map().equals(goal.get().map())
                && this.setting.ground().way(from.get(), goal.get(), Places.variant(this.setting, moment)).open();
    }

    /**
     * Tells whether the cast has somebody.
     *
     * @param who the id
     * @return whether it belongs to a member of the cast
     */
    private boolean isCast(@NotNull final String who) {
        return this.setting.scene().cast(who).isPresent();
    }

    /**
     * Asks the kind of a step. One of another module that fails counts as one that cannot tell.
     *
     * @param node     the step
     * @param context  what the kind may ask
     * @param question what it is asked
     * @param unknown  the answer when nobody can tell
     * @param <A>      what the answer lists
     * @return the answer
     * @throws TooLargeException if the maps it asked for are too large
     */
    @NotNull
    private static <A> List<A> ask(@NotNull final SceneOutline.Node node, @NotNull final MomentContext context,
                                   @NotNull final Question<A> question, @NotNull final List<A> unknown) {
        if (node.kind().isEmpty() || node.step().payload().isEmpty()) {
            return unknown;
        }
        try {
            return question.ask(node.kind().get(), node.step().payload().get(), context);
        } catch (final TooLargeException tooLarge) {
            // Not a fault of the kind: it only asked for a map.
            throw tooLarge;
        } catch (final RuntimeException failed) {
            return unknown;
        }
    }

    /**
     * A question to a kind of step.
     *
     * @param <A> what the answer lists
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Question<A> {

        /**
         * Asks the kind.
         *
         * @param kind    the kind
         * @param payload the data of the step
         * @param context what the kind may ask
         * @return the answer
         */
        @NotNull
        List<A> ask(@NotNull final StepKind kind, @NotNull final ContributedPayload payload,
                    @NotNull final MomentContext context);
    }

    /**
     * What happens in a step apart from its ways.
     *
     * @param changes its changes
     * @param touches what it reads and changes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Happening(@NotNull List<SceneChange> changes, @NotNull Touches touches) {
    }

    /**
     * A way through a step.
     *
     * @param outcome the way
     * @param truth   whether its condition holds
     * @param open    whether the scene may go it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Way(@NotNull Outcome outcome, @NotNull Truth truth, boolean open) {
    }
}
