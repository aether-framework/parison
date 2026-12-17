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

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.export.SceneFeature;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.SceneTrigger;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.scene.StepStart;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.reference.ExpressionRef;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Pairs of small scenes that differ only in one feature.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SampleFeatures {

    /**
     * Any condition beside "always".
     */
    @NotNull
    private static final Condition CONDITION = Terms.time(480, 720);

    /**
     * The features that only a certain kind of step can have.
     */
    @NotNull
    @Unmodifiable
    private static final Map<SceneFeature, StepType<?>> NEEDS = Map.of(
            SceneFeature.NEAR, CoreSteps.WALK,
            SceneFeature.PACE, CoreSteps.WALK,
            SceneFeature.BLOCKED_RULE, CoreSteps.WALK,
            SceneFeature.EXPRESSION, CoreSteps.LINE,
            SceneFeature.VOICE, CoreSteps.LINE,
            SceneFeature.ANSWER_CONDITION, CoreSteps.CHOICE,
            SceneFeature.ANSWER_CHANGES, CoreSteps.CHOICE);

    /**
     * What the engine plays.
     */
    @NotNull
    private final SceneTarget target;

    /**
     * One step of each kind the engine plays.
     */
    @NotNull
    @Unmodifiable
    private final List<ContributedPayload> steps;

    /**
     * Creates the pairs for a target.
     *
     * @param target the target
     * @param steps  one step of each kind it plays
     */
    SampleFeatures(@NotNull final SceneTarget target, @NotNull final List<ContributedPayload> steps) {
        this.target = target;
        this.steps = List.copyOf(steps);
    }

    /**
     * Returns the kind of step a feature belongs to.
     *
     * @param feature the feature
     * @return the kind, or empty if any step or the scene itself has the feature
     */
    @NotNull
    static Optional<StepType<?>> needs(@NotNull final SceneFeature feature) {
        return Optional.ofNullable(NEEDS.get(feature));
    }

    /**
     * Returns scenes that differ in a feature.
     *
     * @param feature the feature
     * @return the pairs; empty if the engine plays no step that could show the feature
     */
    @NotNull
    @Unmodifiable
    List<Pair> of(@NotNull final SceneFeature feature) {
        return switch (feature) {
            case TOGETHER -> this.together();
            case DELAY -> this.step("starts later", step -> step.start(StepStart.IN_TURN.withDelay(300)), 1);
            case GOES_ON -> this.step("holds the scene up", step -> step.holds(false), 1);
            case EXACT_LENGTH -> this.step("has a set length", step -> step.length(700), 1);
            case STEP_CONDITION -> this.step("has a condition", step -> step.when(CONDITION), this.steps.size());
            case ANSWER_CONDITION -> List.of(answer("an answer has a condition", Answer.builder("a1")
                    .when(CONDITION).build()));
            case ANSWER_CHANGES -> this.answerChanges();
            case ANOTHER_TIME -> List.of(scene("the scene plays at another time", scene -> scene
                    .world(WorldOverride.builder().minute(1200).build())));
            case NO_SKIP -> List.of(scene("the player cannot skip the scene", scene -> scene.skippable(false)));
            case NEAR -> near();
            case PACE -> List.of(walk("somebody walks at a set pace", SampleSteps.WALK.pace(90)));
            case BLOCKED_RULE -> List.of(walk("somebody stops where the way is blocked",
                    SampleSteps.WALK.blocked(Walk.STOP)));
            case EXPRESSION -> List.of(Pair.of("the speaker makes a face", CoreSteps.LINE.step(SampleSteps.LINE),
                    CoreSteps.LINE.step(SampleSteps.LINE.toBuilder().expression(ExpressionRef.of(
                            "01890000-0000-7000-8000-000000000002", "01890000-0000-7000-8000-00000000000a"))
                            .build())));
            case VOICE -> List.of(Pair.of("the line has a recording", CoreSteps.LINE.step(SampleSteps.LINE),
                    CoreSteps.LINE.step(SampleSteps.LINE.toBuilder().voice(AssetRef.of(new UUID(0x7000, 1L << 63)))
                            .build())));
            case FIGURE_LAYER -> this.layers();
            case LOOK -> List.of(member("Mira has another look", member -> member.look("winter")));
            case TRIGGER -> triggers();
            case ONCE -> List.of(scene("the scene plays only once", scene -> scene
                    .trigger(SceneTrigger.named().once(true))));
            case START_PLACES -> List.of(member("Mira starts at a spot", member -> member
                    .from(CastStart.at(Spot.cell(SampleScene.MAP, 2, 3)))));
            case START_BY_DAY -> List.of(member("Mira starts where her day has her", member -> member
                    .from(CastStart.BY_DAY)));
            case AFTERWARD -> List.of(member("Mira goes back to her day afterward", member -> member.goesBack(true)));
        };
    }

    /**
     * Returns scenes in which steps start with or after another one.
     *
     * @return the pairs
     */
    @NotNull
    private List<Pair> together() {
        if (this.steps.isEmpty()) {
            return List.of();
        }
        return List.of(new Pair("a step starts together with an earlier one", this.third(StepStart.IN_TURN),
                        this.third(StepStart.with("s1"))),
                new Pair("a step starts when an earlier one ends", this.third(StepStart.IN_TURN),
                        this.third(StepStart.after("s1"))),
                new Pair("a step starts together with an earlier one or when it ends",
                        this.third(StepStart.with("s1")), this.third(StepStart.after("s1"))));
    }

    /**
     * Returns a scene of three steps.
     *
     * @param start when the third one starts
     * @return the scene
     */
    @NotNull
    private SampleScene third(@NotNull final StepStart start) {
        final ContributedPayload step = this.steps.getFirst();
        return SampleScene.of(SceneStep.builder("s1", step).build(), SceneStep.builder("s2", step).build(),
                SceneStep.builder("s3", step).start(start).build());
    }

    /**
     * Returns scenes whose first step has something or not.
     *
     * @param what   what a step does in one of them, after its name
     * @param change gives the step the feature
     * @param kinds  how many kinds of steps to try
     * @return the pairs
     */
    @NotNull
    private List<Pair> step(@NotNull final String what,
                            @NotNull final Function<SceneStep.Builder, SceneStep.Builder> change, final int kinds) {
        return this.steps.stream().limit(kinds).map(payload -> {
            final SceneStep second = SceneStep.builder("s2", payload).build();
            return new Pair("the step \"" + payload.type() + "\" " + what,
                    SampleScene.of(SceneStep.builder("s1", payload).build(), second),
                    SampleScene.of(change.apply(SceneStep.builder("s1", payload)).build(), second));
        }).toList();
    }

    /**
     * Returns scenes in which an answer changes the world.
     *
     * @return the pairs, for each change the engine knows
     */
    @NotNull
    private List<Pair> answerChanges() {
        final List<Pair> pairs = new ArrayList<>();
        for (final Effect.Kind<?> kind : this.target.effects()) {
            final List<Effect> effects = SampleSteps.effects(kind);
            final Answer first = Answer.builder("a1").effects(List.of(effects.getFirst())).build();
            pairs.add(answer("an answer makes the change \"" + kind.name() + "\"", first));
            for (final Effect other : effects.subList(1, effects.size())) {
                pairs.add(Pair.of("an answer makes another change \"" + kind.name() + "\"",
                        SampleSteps.choice(List.of(first)), SampleSteps.choice(List.of(
                                Answer.builder("a1").effects(List.of(other)).build()))));
            }
        }
        return pairs;
    }

    /**
     * Returns scenes in which an answer has something or not.
     *
     * @param what   what the answer has
     * @param answer the answer
     * @return the pair
     */
    @NotNull
    private static Pair answer(@NotNull final String what, @NotNull final Answer answer) {
        return Pair.of(what, SampleSteps.choice(1), SampleSteps.choice(List.of(answer)));
    }

    /**
     * Returns scenes in which somebody walks to somebody.
     *
     * @return the pairs
     */
    @NotNull
    private static List<Pair> near() {
        return List.of(Pair.of("Mira walks to Tom or to the player",
                CoreSteps.WALK.step(Walk.of("mira", Spot.near("tom"))),
                CoreSteps.WALK.step(Walk.of("mira", Spot.near("player")))));
    }

    /**
     * Returns scenes in which a walk has something or not.
     *
     * @param what what the walk has
     * @param walk the walk that has it
     * @return the pair
     */
    @NotNull
    private static Pair walk(@NotNull final String what, @NotNull final Walk walk) {
        return Pair.of(what, CoreSteps.WALK.step(SampleSteps.WALK), CoreSteps.WALK.step(walk));
    }

    /**
     * Returns scenes with a layer for the figures.
     *
     * @return the pairs
     */
    @NotNull
    private List<Pair> layers() {
        final List<Pair> pairs = new ArrayList<>();
        pairs.add(scene("all figures are on a chosen layer", scene -> scene.depth("bridge")));
        if (this.steps.stream().anyMatch(step -> step.type().equals(CoreSteps.WALK.payload()))) {
            pairs.add(walk("a walk ends on a chosen layer",
                    Walk.of("mira", SampleSteps.WALK.to().withLayer("bridge"))));
        }
        return pairs;
    }

    /**
     * Returns scenes that start in different ways.
     *
     * @return the pairs
     */
    @NotNull
    private static List<Pair> triggers() {
        final SampleScene scene = SampleScene.of();
        final List<SceneTrigger> others = List.of(SceneTrigger.arrive(), SceneTrigger.talk("mira"),
                SceneTrigger.talk("tom"), SceneTrigger.enter(Spot.cell(SampleScene.MAP, 1, 1)),
                SceneTrigger.enter(Spot.cell(SampleScene.MAP, 2, 1)),
                SceneTrigger.after(SampleSteps.flag(6).world()));
        final List<Pair> pairs = new ArrayList<>();
        SceneTrigger before = SceneTrigger.named().when(CONDITION);
        pairs.add(scene("the scene starts under a condition", changed -> changed
                .trigger(SceneTrigger.named().when(CONDITION))));
        for (final SceneTrigger trigger : others) {
            pairs.add(new Pair("the scene starts by \"" + before.kind() + "\" or by \"" + trigger.kind() + "\"",
                    scene.with(scene.scene().toBuilder().trigger(before)),
                    scene.with(scene.scene().toBuilder().trigger(trigger))));
            before = trigger;
        }
        return pairs;
    }

    /**
     * Returns scenes without steps that differ in one thing.
     *
     * @param what   what differs
     * @param change changes one of them
     * @return the pair
     */
    @NotNull
    private static Pair scene(@NotNull final String what,
                              @NotNull final Function<Scene.Builder, Scene.Builder> change) {
        final SampleScene scene = SampleScene.of();
        return new Pair(what, scene, scene.with(change.apply(scene.scene().toBuilder())));
    }

    /**
     * Returns scenes in which Mira has something or not.
     *
     * @param what   what she has
     * @param change gives it to her
     * @return the pair
     */
    @NotNull
    private static Pair member(@NotNull final String what,
                               @NotNull final Function<CastMember, CastMember> change) {
        return scene(what, scene -> scene.cast(SampleScene.of().scene().cast().stream()
                .map(member -> member.id().equals("mira") ? change.apply(member) : member).toList()));
    }

    /**
     * Two scenes that differ in one thing.
     *
     * @param what  what differs, as the part of a sentence
     * @param plain one scene
     * @param other the other scene
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Pair(@NotNull String what, @NotNull SampleScene plain, @NotNull SampleScene other) {

        /**
         * Returns two scenes with one step each.
         *
         * @param what  what differs
         * @param plain the step of one scene
         * @param other the step of the other scene
         * @return the pair
         */
        @NotNull
        static Pair of(@NotNull final String what, @NotNull final ContributedPayload plain,
                       @NotNull final ContributedPayload other) {
            return new Pair(what, SampleScene.of(SceneStep.builder("s1", plain).build()),
                    SampleScene.of(SceneStep.builder("s1", other).build()));
        }
    }
}
