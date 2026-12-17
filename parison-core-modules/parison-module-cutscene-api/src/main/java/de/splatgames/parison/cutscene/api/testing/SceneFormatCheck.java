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

import de.splatgames.parison.cutscene.api.core.Changes;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.End;
import de.splatgames.parison.cutscene.api.core.If;
import de.splatgames.parison.cutscene.api.core.Memory;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.export.ExportedOutcome;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.SceneFeature;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.cutscene.api.scene.Inside;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.cutscene.api.testing.SampleFeatures.Pair;
import de.splatgames.parison.cutscene.api.testing.SampleFields.Place;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Finds what a format loses, by writing scenes that differ in one thing.
 *
 * <p>Belongs to one check and one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SceneFormatCheck {

    /**
     * How many answers a choice gets if the target sets no limit.
     */
    private static final int MANY_ANSWERS = 8;

    /**
     * How the message begins when the format throws.
     */
    @NotNull
    private static final String FAILS = "write(...) fails on a scene the target allows";

    /**
     * A kind of step no target plays.
     */
    @NotNull
    private static final StepType<End> UNKNOWN = StepType.of(
            PayloadType.of(ModuleId.of("sample.scenes"), "unknown"), 1, End.class);

    /**
     * The format.
     */
    @NotNull
    private final SceneFormat format;

    /**
     * What the format says it writes.
     */
    @NotNull
    private final SceneTarget target;

    /**
     * The kinds of steps Parison does not bring.
     */
    @NotNull
    @Unmodifiable
    private final List<StepKind> kinds;

    /**
     * Steps of these kinds.
     */
    @NotNull
    @Unmodifiable
    private final List<ContributedPayload> examples;

    /**
     * The examples that can be compared.
     */
    @NotNull
    private final List<ContributedPayload> sound = new ArrayList<>();

    /**
     * The kinds whose examples are named as a problem, so that nothing follows from them.
     */
    @NotNull
    private final Set<PayloadType> unsound = new HashSet<>();

    /**
     * What is wrong, each once.
     */
    @NotNull
    private final Set<String> problems = new LinkedHashSet<>();

    /**
     * The kinds the format writes nothing for. They are named once, so nothing else about them is.
     */
    @NotNull
    private final Set<PayloadType> silent = new HashSet<>();

    /**
     * The kinds of which a field is not written, so that nothing else has to be said about their examples.
     */
    @NotNull
    private final Set<PayloadType> unwritten = new HashSet<>();

    /**
     * Creates a check.
     *
     * @param format   the format
     * @param kinds    the kinds of steps Parison does not bring
     * @param examples steps of these kinds
     */
    SceneFormatCheck(@NotNull final SceneFormat format, @NotNull final List<StepKind> kinds,
                     @NotNull final List<ContributedPayload> examples) {
        this.format = format;
        this.target = Objects.requireNonNull(format.target(), "target()");
        this.kinds = kinds;
        this.examples = examples;
    }

    /**
     * Writes all scenes.
     *
     * @return what is wrong and what to do about it, or an empty list
     */
    @NotNull
    @Unmodifiable
    List<String> problems() {
        if (!this.format.name().equals(this.target.format())) {
            this.problems.add("name() is \"" + this.format.name() + "\", but the target is for \""
                    + this.target.format() + "\". Do not override name().");
        }
        this.examples.stream().map(ContributedPayload::type).distinct().forEach(this::examples);
        final List<ContributedPayload> steps = this.steps();
        if (steps.isEmpty()) {
            this.problems.add("The target plays no kind of step. Name some in plays(...).");
        }
        this.files(SampleScene.of());
        if (this.problems.stream().anyMatch(problem -> problem.startsWith(FAILS))) {
            return List.copyOf(this.problems); // it fails on every scene, so there is nothing to compare
        }
        for (final ContributedPayload step : steps) {
            if (!step.type().equals(CoreSteps.CHANGE.payload()) && this.same(SampleScene.of(), one(step))) {
                this.problems.add("The target plays \"" + step.type() + "\", but write(...) writes nothing for it."
                        + " Write it, or take it out of plays(...).");
                this.silent.add(step.type());
            }
        }
        final List<ContributedPayload> written = steps.stream().filter(step -> !this.silent.contains(step.type()))
                .toList();
        for (final StepKind kind : this.kinds) {
            final List<ContributedPayload> mine = this.sound.stream()
                    .filter(step -> step.type().equals(kind.type()) && !this.silent.contains(step.type()))
                    .toList();
            if (!mine.isEmpty()) {
                this.fields(kind, mine);
                this.outcomes(kind, mine.getFirst(), written);
            }
        }
        this.examplesDiffer();
        this.core();
        this.choice(written);
        this.holders(written);
        this.effects();
        final SampleFeatures samples = new SampleFeatures(this.target, written);
        for (final SceneFeature feature : SceneFeature.values()) {
            this.feature(feature, samples);
        }
        this.refusal(samples);
        return List.copyOf(this.problems);
    }

    /**
     * Sorts out the examples of one kind that cannot be compared, and says why.
     *
     * @param type the kind
     */
    private void examples(@NotNull final PayloadType type) {
        final Optional<StepType<?>> played = this.target.plays().stream().filter(step -> step.payload().equals(type))
                .findFirst();
        if (played.isEmpty()) {
            this.problems.add("There is an example of \"" + type + "\", but the target does not play it. Add its"
                    + " StepType to plays(...).");
            return;
        }
        final List<ContributedPayload> mine = this.examples.stream().filter(step -> step.type().equals(type)).toList();
        final Optional<StepKind> kind = this.kinds.stream().filter(known -> known.type().equals(type)).findFirst();
        if (kind.isEmpty() && !SampleSteps.core().containsKey(played.get())) {
            this.unsound.add(type);
            this.problems.add("There is an example of \"" + type + "\", but not its StepKind. Pass it as well:"
                    + " check(format, List.of(...), ...).");
            return;
        }
        final List<String> found = kind.map(known -> new StepKindCheck(known, mine).problems()).orElseGet(List::of);
        if (!found.isEmpty()) {
            this.unsound.add(type);
            found.forEach(problem -> this.problems.add("The StepKind \"" + type + "\" has a mistake: " + problem));
            return;
        }
        for (final ContributedPayload step : mine) {
            final Optional<FormatRefusal> refusal = this.target.refusal(this.exported(one(step)));
            if (played.get().read(step).isEmpty()) {
                this.unsound.add(type);
                this.problems.add("The example of \"" + type + "\" cannot be read with the target's StepType. Make the"
                        + " example with the same one: TYPE.step(...).");
            } else if (refusal.isPresent()) {
                this.unsound.add(type);
                this.problems.add("The target refuses the example of \"" + type + "\": " + refusal.get().reason().text()
                        + " Name what it needs in the target, or pass an example without it.");
            } else {
                this.sound.add(step);
            }
        }
    }

    /**
     * Finds a step of each kind the target plays, and names the kinds without one.
     *
     * @return the steps
     */
    @NotNull
    private List<ContributedPayload> steps() {
        final List<ContributedPayload> steps = new ArrayList<>();
        for (final StepType<?> kind : this.target.plays()) {
            final SampleSteps.Sample sample = SampleSteps.core().get(kind);
            final Optional<ContributedPayload> step = sample == null ? this.first(kind.payload())
                    : Optional.of(kind.equals(CoreSteps.CHANGE) ? this.knownChange() : sample.step());
            if (step.isEmpty() && !this.unsound.contains(kind.payload())) {
                this.problems.add("The target plays \"" + kind.payload() + "\", a kind the check does not know. Pass"
                        + " its StepKind and an example to check(...): TYPE.step(...).");
            }
            step.filter(found -> !steps.contains(found)).ifPresent(steps::add);
        }
        return steps;
    }

    /**
     * Returns a change the target knows.
     *
     * @return the step; it changes nothing if the target names no change
     */
    @NotNull
    private ContributedPayload knownChange() {
        return change(this.target.effects().stream().limit(1).map(kind -> SampleSteps.effects(kind).getFirst())
                .toList());
    }

    /**
     * Finds the first sound example of a kind.
     *
     * @param type the kind
     * @return the step
     */
    @NotNull
    private Optional<ContributedPayload> first(@NotNull final PayloadType type) {
        return this.sound.stream().filter(example -> example.type().equals(type)).findFirst();
    }

    /**
     * Changes one field of the examples after the other, and the words of their texts.
     *
     * @param kind  the kind of step
     * @param steps its examples
     */
    private void fields(@NotNull final StepKind kind, @NotNull final List<ContributedPayload> steps) {
        for (final Place place : SampleFields.of(kind)) {
            final List<Boolean> same = new ArrayList<>();
            for (final ContributedPayload step : steps) {
                place.changed(step).stream().filter(other -> this.allowed(kind, other))
                        .forEach(other -> same.add(this.same(one(step), one(other))));
            }
            if (same.isEmpty() && steps.stream().map(place::in).distinct().count() < 2) {
                this.problems.add("The check cannot change the field \"" + place + "\" of \"" + kind.type() + "\" by"
                        + " itself. Pass a second example that differs in it, or add asNotExported() to the field.");
            } else if (!same.isEmpty() && !same.contains(false)) {
                this.unwritten.add(kind.type());
                this.problems.add("write(...) does not write the field \"" + place + "\" of \"" + kind.type()
                        + "\". Write it, or add asNotExported() to the field.");
            }
        }
        final SampleScene scene = one(steps.getFirst());
        if (!kind.texts(steps.getFirst()).isEmpty() && this.same(scene, scene.withWords("goodbye"))) {
            this.problems.add("write(...) does not write the texts of \"" + kind.type() + "\". Write"
                    + " step.text(...).key() or its texts.");
        }
    }

    /**
     * Tells whether a step whose data was changed can still be in a scene.
     *
     * @param kind the kind of step
     * @param step the step
     * @return {@code true} if the kind and the format take it
     */
    private boolean allowed(@NotNull final StepKind kind, @NotNull final ContributedPayload step) {
        return new StepKindCheck(kind, List.of(step)).problems().isEmpty() && this.files(one(step)).isPresent();
    }

    /**
     * Puts steps into the outcomes of a step.
     *
     * @param kind    the kind of step
     * @param step    an example
     * @param written a step of each kind that is written
     */
    private void outcomes(@NotNull final StepKind kind, @NotNull final ContributedPayload step,
                          @NotNull final List<ContributedPayload> written) {
        final List<String> ids = this.exported(one(step)).steps().getFirst().outcomes().stream()
                .map(ExportedOutcome::id).toList();
        if (ids.isEmpty()) {
            return;
        }
        this.inside("an outcome of \"" + kind.type() + "\"", step, ids, written.getFirst());
    }

    /**
     * Compares where a step lies: in one outcome, in another, or behind them all.
     *
     * @param what  what messages call an outcome
     * @param outer the step with outcomes
     * @param ids   the ids of the outcomes, at least one
     * @param inner the step that lies inside
     */
    private void inside(@NotNull final String what, @NotNull final ContributedPayload outer,
                        @NotNull final List<String> ids, @NotNull final ContributedPayload inner) {
        final List<SampleScene> places = ids.stream().map(id -> around(outer, inner, Optional.of(id))).toList();
        if (places.stream().anyMatch(place -> this.same(one(outer), place))) {
            this.problems.add("write(...) loses the steps inside " + what + ". Write outcome.steps() as well.");
            return;
        }
        if (places.size() > 1 && this.same(places.get(0), places.get(1))) {
            this.problems.add("write(...) does not write which one the steps inside " + what + " belong to.");
        }
        if (this.same(places.getLast(), around(outer, inner, Optional.empty()))) {
            this.problems.add("write(...) does not write where " + what + " ends: a step inside the last one gives the"
                    + " same files as a step behind it. Write an end after the last outcome.");
        }
    }

    /**
     * Returns a step with outcomes and a step inside or behind it.
     *
     * @param outer   the step with outcomes
     * @param inner   the other step
     * @param outcome the outcome it lies in, or empty if it comes after the first one
     * @return the scene
     */
    @NotNull
    private static SampleScene around(@NotNull final ContributedPayload outer, @NotNull final ContributedPayload inner,
                                      @NotNull final Optional<String> outcome) {
        final SceneStep.Builder second = SceneStep.builder("s2", inner);
        outcome.ifPresent(id -> second.inside(new Inside("s1", id)));
        return SampleScene.of(SceneStep.builder("s1", outer).build(), second.build());
    }

    /**
     * Tells whether two examples differ in something that has to be written.
     *
     * @param left  an example
     * @param right another one of the same kind
     * @return {@code true} if a field that belongs into exports differs, or the kind has no form to tell
     */
    private boolean differ(@NotNull final ContributedPayload left, @NotNull final ContributedPayload right) {
        return this.kinds.stream().filter(kind -> kind.type().equals(left.type())).findFirst()
                .map(kind -> SampleFields.of(kind).stream()
                        .anyMatch(place -> !place.in(left).equals(place.in(right))))
                .orElseGet(() -> !left.equals(right));
    }

    /**
     * Compares the examples of each kind.
     */
    private void examplesDiffer() {
        for (int first = 0; first < this.examples.size(); first++) {
            for (int second = first + 1; second < this.examples.size(); second++) {
                final ContributedPayload left = this.examples.get(first);
                final ContributedPayload right = this.examples.get(second);
                if (left.type().equals(right.type()) && !this.unwritten.contains(left.type())
                        && this.differ(left, right) && this.same(one(left), one(right))) {
                    this.problems.add("Two different examples of \"" + left.type() + "\" give the same files. Write"
                            + " the value they differ in.");
                }
            }
        }
    }

    /**
     * Compares what Parison's own steps hold.
     */
    private void core() {
        for (final StepType<?> kind : this.target.plays()) {
            final SampleSteps.Sample sample = SampleSteps.core().get(kind);
            if (sample != null && this.writes(kind)) {
                new TreeMap<>(sample.others()).forEach((what, other) -> {
                    if (this.same(one(sample.step()), one(other))) {
                        this.problems.add("Two steps \"" + kind.payload() + "\" that differ in " + what
                                + " give the same files. Write that too.");
                    }
                });
            }
        }
        final SampleScene line = one(CoreSteps.LINE.step(SampleSteps.LINE));
        if (this.writes(CoreSteps.LINE) && this.same(line, line.withWords("goodbye"))) {
            this.problems.add("write(...) does not write what somebody says. Write step.text().key() or its texts.");
        }
        if (this.writes(CoreSteps.WALK) && !this.target.needsCells()
                && this.same(one(walkTo(100.5)), one(walkTo(103.25)))) {
            this.problems.add("Two spots in one cell give the same files. Write x() and y() of the spot, or add"
                    + " needsCells() to the target.");
        }
    }

    /**
     * Returns a walk to a spot between cells.
     *
     * @param x how far right, in pixels
     * @return the step
     */
    @NotNull
    private static ContributedPayload walkTo(final double x) {
        return CoreSteps.WALK.step(Walk.of("mira", Spot.free(SampleScene.MAP, x, 40)));
    }

    /**
     * Compares choices.
     *
     * @param steps a step of each kind that is written
     */
    private void choice(@NotNull final List<ContributedPayload> steps) {
        if (!this.writes(CoreSteps.CHOICE)) {
            return;
        }
        final SampleScene choice = one(SampleSteps.choice(1));
        if (this.same(choice, choice.withWords("goodbye"))) {
            this.problems.add("write(...) does not write the text of an answer. Write outcome.text().key() or its"
                    + " texts.");
        }
        final int most = this.target.maxAnswers().orElse(MANY_ANSWERS);
        if (this.same(one(SampleSteps.choice(most - 1)), one(SampleSteps.choice(most)))) {
            this.problems.add("A choice with " + most + " answers gives the same files as one with " + (most - 1)
                    + ". Write every answer, or set maxAnswers(...) in the target.");
        }
        if (most > 1 && this.same(row(1, 2), row(2, 1))) {
            this.problems.add("Two choices in a row run together: one answer and then two give the same files as two"
                    + " answers and then one. Write where a choice begins and where it ends.");
            return;
        }
        this.inside("an answer", SampleSteps.choice(Math.min(2, most)), most > 1 ? List.of("a1", "a2") : List.of("a1"),
                steps.getFirst());
    }

    /**
     * Checks the steps inside a condition and inside a memory.
     *
     * @param steps the steps the target writes
     */
    private void holders(@NotNull final List<ContributedPayload> steps) {
        if (this.writes(CoreSteps.IF)) {
            this.inside("a condition", SampleSteps.core().get(CoreSteps.IF).step(), List.of(If.THEN, If.ELSE),
                    steps.getFirst());
        }
        if (this.writes(CoreSteps.MEMORY)) {
            this.inside("a memory", SampleSteps.core().get(CoreSteps.MEMORY).step(), List.of(Memory.INSIDE),
                    steps.getFirst());
        }
    }

    /**
     * Returns two choices in a row, with three answers in all.
     *
     * @param first  how many answers the first one has
     * @param second how many the second one has
     * @return the scene
     */
    @NotNull
    private static SampleScene row(final int first, final int second) {
        final List<Answer> answers = Stream.of("a1", "a2", "a3").map(id -> Answer.builder(id).build()).toList();
        return SampleScene.of(SceneStep.builder("s1", SampleSteps.choice(answers.subList(0, first))).build(),
                SceneStep.builder("s2", SampleSteps.choice(answers.subList(first, first + second))).build())
                .withTextsAlike();
    }

    /**
     * Compares changes of the world.
     */
    private void effects() {
        final boolean steps = this.target.plays().contains(CoreSteps.CHANGE);
        final boolean answers = this.target.features().contains(SceneFeature.ANSWER_CHANGES);
        if (this.target.effects().isEmpty() && (steps || answers)) {
            this.problems.add("The target plays " + (steps ? "CoreSteps.CHANGE" : "SceneFeature.ANSWER_CHANGES")
                    + " but names no change. Name the ones the engine knows in effects(...), such as Effect.FLAG.");
        }
        if (!this.target.effects().isEmpty() && !steps && !answers) {
            this.problems.add("The target names effects(...), but nothing that makes them. Add CoreSteps.CHANGE to"
                    + " plays(...) or SceneFeature.ANSWER_CHANGES to supports(...).");
        }
        if (!steps) {
            return;
        }
        for (final Effect.Kind<?> kind : this.target.effects()) {
            final List<Effect> effects = SampleSteps.effects(kind);
            final SampleScene first = one(change(List.of(effects.getFirst())));
            if (this.same(one(change(List.of())), first)) {
                this.problems.add("The target names the change \"" + kind.name() + "\", but write(...) writes nothing"
                        + " for it. Write step.changes(), or take it out of effects(...).");
            } else if (effects.stream().skip(1).anyMatch(other -> this.same(first, one(change(List.of(other)))))) {
                this.problems.add("Two different changes \"" + kind.name() + "\" give the same files. Write all its"
                        + " values.");
            }
        }
    }

    /**
     * Returns a step that changes the world.
     *
     * @param effects the changes
     * @return the step
     */
    @NotNull
    private static ContributedPayload change(@NotNull final List<Effect> effects) {
        return CoreSteps.CHANGE.step(Changes.of(effects));
    }

    /**
     * Compares scenes with and without a feature.
     *
     * @param feature the feature
     * @param samples the scenes
     */
    private void feature(@NotNull final SceneFeature feature, @NotNull final SampleFeatures samples) {
        final boolean supported = this.target.features().contains(feature);
        if (!supported && !this.target.leftOut().containsKey(feature)) {
            return;
        }
        final Optional<StepType<?>> kind = SampleFeatures.needs(feature).filter(needed -> !this.writes(needed)
                && !(needed.equals(CoreSteps.CHOICE) && this.playsOutcomes()));
        if (kind.isPresent()) {
            if (this.target.plays().contains(kind.get())) {
                return;
            }
            this.problems.add("The target names SceneFeature." + feature + " but does not play \""
                    + kind.get().payload() + "\", the only step that has it. Add the kind to plays(...), or take the"
                    + " feature out.");
            return;
        }
        for (final Pair pair : samples.of(feature)) {
            if (supported && this.same(pair.plain(), pair.other())) {
                this.problems.add("The target supports SceneFeature." + feature + ", but write(...) does not write it: "
                        + pair.what() + ", and the files are the same. Write it, or name the feature in"
                        + " leavesOut(...).");
                return;
            }
            if (!supported && this.different(pair.plain(), pair.other())) {
                this.problems.add("The target leaves out SceneFeature." + feature + ", but write(...) writes it: "
                        + pair.what() + ", and the files differ. Name the feature in supports(...).");
                return;
            }
        }
    }

    /**
     * Tells whether the target plays a step of a module with other steps inside.
     *
     * @return {@code true} if one of the kinds has outcomes
     */
    private boolean playsOutcomes() {
        return this.kinds.stream().filter(StepKind::isContainer)
                .anyMatch(kind -> this.target.plays().stream().anyMatch(type -> type.payload().equals(kind.type())));
    }

    /**
     * Checks that the format refuses what its target refuses.
     *
     * @param samples scenes with each feature
     */
    private void refusal(@NotNull final SampleFeatures samples) {
        final List<SampleScene> refused = new ArrayList<>();
        refused.add(one(UNKNOWN.step(new End())));
        for (final SceneFeature feature : SceneFeature.values()) {
            samples.of(feature).forEach(pair -> refused.add(pair.other()));
        }
        for (final SampleScene scene : refused) {
            if (this.target.refusal(this.exported(scene)).isPresent()
                    && this.format.refusal(this.exported(scene)).isEmpty()) {
                this.problems.add("refusal(...) lets a scene through that the target refuses. Do not override it, or"
                        + " return SceneFormat.super.refusal(scene) first.");
                return;
            }
        }
    }

    /**
     * Tells whether the format writes a kind of step.
     *
     * @param kind the kind
     * @return {@code false} if the target does not play it, or nothing is written for it
     */
    private boolean writes(@NotNull final StepType<?> kind) {
        return this.target.plays().contains(kind) && !this.silent.contains(kind.payload());
    }

    /**
     * Returns a scene with one step.
     *
     * @param step the step
     * @return the scene
     */
    @NotNull
    private static SampleScene one(@NotNull final ContributedPayload step) {
        return SampleScene.of(SceneStep.builder("s1", step).build());
    }

    /**
     * Tells whether two scenes give the same files.
     *
     * @param left  a scene
     * @param right another one
     * @return {@code true} if both were written and the files are equal
     */
    private boolean same(@NotNull final SampleScene left, @NotNull final SampleScene right) {
        final Optional<FileSet> files = this.files(left);
        return files.isPresent() && files.equals(this.files(right));
    }

    /**
     * Tells whether two scenes give different files.
     *
     * @param left  a scene
     * @param right another one
     * @return {@code true} if both were written and the files are not equal
     */
    private boolean different(@NotNull final SampleScene left, @NotNull final SampleScene right) {
        final Optional<FileSet> files = this.files(left);
        final Optional<FileSet> others = this.files(right);
        return files.isPresent() && others.isPresent() && !files.equals(others);
    }

    /**
     * Returns a scene as the format gets it.
     *
     * @param scene the scene
     * @return the view, with the steps as their kinds describe them
     */
    @NotNull
    private ExportedScene exported(@NotNull final SampleScene scene) {
        return scene.withKinds(this.kinds).exported();
    }

    /**
     * Writes a scene twice.
     *
     * @param scene the scene
     * @return the files, or empty if the format refuses the scene or fails
     */
    @NotNull
    private Optional<FileSet> files(@NotNull final SampleScene scene) {
        final ExportedScene exported = this.exported(scene);
        if (this.format.refusal(exported).isPresent()) {
            return Optional.empty();
        }
        final FileSet files;
        final FileSet again;
        try {
            files = this.format.write(exported);
            again = this.format.write(exported);
        } catch (final RuntimeException failed) {
            this.problems.add(FAILS
                    + scene.scene().steps().stream().findFirst().flatMap(SceneStep::payload)
                            .map(step -> ", with the step \"" + step.type() + "\"").orElse("") + ": " + failed);
            return Optional.empty();
        }
        if (!files.equals(again)) {
            this.problems.add("write(...) writes the same scene in two ways. Leave out the time, random values and"
                    + " the order of a HashMap.");
        }
        final String problem = this.format.shape().problemWith(files);
        if (problem != null) {
            this.problems.add("The files do not fit shape(): " + problem);
        }
        return Optional.of(files);
    }
}
