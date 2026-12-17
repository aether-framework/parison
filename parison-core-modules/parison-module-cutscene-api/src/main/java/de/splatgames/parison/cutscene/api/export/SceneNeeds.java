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

package de.splatgames.parison.cutscene.api.export;

import de.splatgames.parison.cutscene.api.core.Changes;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Memory;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.SceneTrigger;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Compares what a scene needs with what a target names.
 *
 * <p>Belongs to one comparison and one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SceneNeeds {

    /**
     * Said of everything this version of Parison cannot read.
     */
    @NotNull
    private static final LocalizedText UNREADABLE = LocalizedText.of("Something a newer version wrote",
            Map.of("de", "Etwas aus einer neueren Version", "ja", "新しいバージョンで書かれた内容"));

    /**
     * Said of a scene without a key.
     */
    @NotNull
    private static final LocalizedText NO_KEY = LocalizedText.of("A scene without a name for exports",
            Map.of("de", "Szene ohne Exportnamen", "ja", "書き出し名のないシーン"));

    /**
     * Said of a spot on no cell where the engine knows only cells.
     */
    @NotNull
    private static final LocalizedText NO_CELL = LocalizedText.of("A spot between cells",
            Map.of("de", "Stelle zwischen den Feldern", "ja", "マスの間の位置"));

    /**
     * Said of a place that is not on the map anymore.
     */
    @NotNull
    private static final LocalizedText GONE = LocalizedText.of("A place that is gone",
            Map.of("de", "Ort, den es nicht mehr gibt", "ja", "なくなった場所"));

    /**
     * Said of a step whose data is damaged.
     */
    @NotNull
    private static final LocalizedText BROKEN = LocalizedText.of("Data that cannot be read",
            Map.of("de", "Nicht lesbare Daten", "ja", "読み取れないデータ"));

    /**
     * Said of somebody a step names who is not in the cast anymore.
     */
    @NotNull
    private static final LocalizedText NOBODY = LocalizedText.of("Somebody who is gone",
            Map.of("de", "Jemand, den es nicht mehr gibt", "ja", "いなくなった登場人物"));

    /**
     * What the changes of the world are called, by the name of their kind.
     */
    @NotNull
    @Unmodifiable
    private static final Map<String, LocalizedText> EFFECTS = Map.of(
            Effect.FLAG.name(), LocalizedText.of("Changing a flag", Map.of("de", "Flag ändern", "ja", "フラグの変更")),
            Effect.VARIABLE.name(), LocalizedText.of("Changing a variable",
                    Map.of("de", "Variable ändern", "ja", "変数の変更")),
            Effect.INPUT.name(), LocalizedText.of("Changing an input", Map.of("de", "Eingabe ändern", "ja", "入力の変更")),
            Effect.TIME.name(), LocalizedText.of("Changing the time", Map.of("de", "Uhrzeit ändern", "ja", "時刻の変更")),
            Effect.FACT.name(), LocalizedText.of("Changing a fact", Map.of("de", "Tatsache ändern", "ja", "事実の変更")));

    /**
     * The target.
     */
    @NotNull
    private final SceneTarget target;

    /**
     * Finds who is in the cast.
     */
    @NotNull
    private final SceneNames names;

    /**
     * What is missing and the steps that need it; a step is there once.
     */
    @NotNull
    private final Map<LocalizedText, Set<String>> refused = new LinkedHashMap<>();

    /**
     * What is left out and the steps that have it.
     */
    @NotNull
    private final Map<SceneFeature, Set<String>> leftOut = new LinkedHashMap<>();

    /**
     * The step looked at, or empty for the scene as a whole.
     */
    @NotNull
    private Optional<String> at = Optional.empty();

    /**
     * Creates a comparison.
     *
     * @param target the target
     * @param names  finds who is in the cast
     */
    private SceneNeeds(@NotNull final SceneTarget target, @NotNull final SceneNames names) {
        this.target = target;
        this.names = names;
    }

    /**
     * Compares a scene with a target.
     *
     * @param scene  the scene
     * @param target the target
     * @return what the target does not play, refusals first
     */
    @NotNull
    @Unmodifiable
    static List<SceneFinding> of(@NotNull final ExportedScene scene, @NotNull final SceneTarget target) {
        final SceneNeeds needs = new SceneNeeds(target, scene.names());
        needs.scene(scene);
        for (final ExportedStep step : scene.allSteps()) {
            needs.at = Optional.of(step.id());
            needs.step(step);
        }
        final List<SceneFinding> findings = new ArrayList<>();
        needs.refused.forEach((what, steps) -> findings.add(new SceneFinding(what, Optional.empty(),
                List.copyOf(steps))));
        needs.leftOut.forEach((feature, steps) -> findings.add(new SceneFinding(feature.title(),
                Optional.of(target.leftOut().get(feature)), List.copyOf(steps))));
        return List.copyOf(findings);
    }

    /**
     * Looks at the scene as a whole.
     *
     * @param exported the scene
     */
    private void scene(@NotNull final ExportedScene exported) {
        final Scene scene = exported.scene();
        this.refuse(scene.key().isBlank(), NO_KEY);
        this.refuse(!scene.unknownFields().isEmpty() || !scene.unreadFields().isEmpty(), UNREADABLE);
        final SceneTrigger trigger = scene.trigger();
        this.need(!trigger.kind().equals(SceneTrigger.NAMED) || !trigger.when().equals(Condition.ALWAYS),
                SceneFeature.TRIGGER);
        this.need(trigger.isOnce(), SceneFeature.ONCE);
        if (this.target.features().contains(SceneFeature.TRIGGER)) {
            this.refuse(!trigger.unknownFields().isEmpty(), UNREADABLE);
            trigger.place().ifPresent(place -> this.spot(place, exported.names().spot(place)));
            trigger.who().ifPresent(this::somebody);
        }
        this.need(!scene.world().equals(WorldOverride.EMPTY), SceneFeature.ANOTHER_TIME);
        this.need(!scene.isSkippable(), SceneFeature.NO_SKIP);
        this.need(scene.depth().isPresent(), SceneFeature.FIGURE_LAYER);
        exported.cast().forEach(this::member);
    }

    /**
     * Looks at somebody of the cast.
     *
     * @param exported the cast member
     */
    private void member(@NotNull final ExportedCastMember exported) {
        final CastMember member = exported.stored();
        this.refuse(!member.unknownFields().isEmpty() || !member.unreadFields().isEmpty()
                || !member.participant().map(Participant::isKnown).orElse(false), UNREADABLE);
        this.need(member.look().isPresent(), SceneFeature.LOOK);
        this.need(member.goesBack(), SceneFeature.AFTERWARD);
        this.need(member.from().filter(CastStart::isByDay).isPresent(), SceneFeature.START_BY_DAY);
        final Optional<Spot> start = member.from().flatMap(CastStart::spot);
        this.need(start.isPresent(), SceneFeature.START_PLACES);
        if (this.target.features().contains(SceneFeature.START_PLACES)) {
            start.ifPresent(spot -> this.spot(spot, exported.start()));
        }
    }

    /**
     * Looks at a step.
     *
     * @param exported the step
     */
    private void step(@NotNull final ExportedStep exported) {
        final SceneStep step = exported.stored();
        this.refuse(!step.unknownFields().isEmpty() || !step.unreadFields().isEmpty()
                || !step.start().unknownFields().isEmpty() || step.payload().isEmpty(), UNREADABLE);
        this.need(step.start().with().isPresent() || step.start().after().isPresent(), SceneFeature.TOGETHER);
        this.need(step.start().delay() > 0, SceneFeature.DELAY);
        this.need(!step.holds(), SceneFeature.GOES_ON);
        this.need(step.length().isPresent(), SceneFeature.EXACT_LENGTH);
        this.need(!step.when().equals(Condition.ALWAYS), SceneFeature.STEP_CONDITION);
        step.payload().ifPresent(payload -> {
            final Optional<StepType<?>> type = this.target.plays().stream()
                    .filter(played -> played.payload().equals(payload.type())).findFirst();
            this.refuse(type.isEmpty(), exported.title());
            if (type.isPresent()) {
                this.readable(exported, type.get(), payload);
                exported.people().forEach(this::somebody);
                exported.spots().forEach(spot -> this.spot(spot, exported.spot(spot)));
                exported.outcomes().forEach(outcome -> this.outcome(outcome, type.get()));
                exported.read(CoreSteps.WALK).ifPresent(walk -> this.walk(exported, walk));
                exported.read(CoreSteps.LINE).ifPresent(this::line);
                exported.read(CoreSteps.CHOICE).ifPresent(this::choice);
                exported.read(CoreSteps.MEMORY).ifPresent(memory -> this.memory(exported, memory));
                exported.read(CoreSteps.CHANGE).ifPresent(this::change);
            }
        });
    }

    /**
     * Looks at whether the data of a step can be read, and says why not.
     *
     * @param exported the step
     * @param type     how the target reads it
     * @param payload  the data
     */
    private void readable(@NotNull final ExportedStep exported, @NotNull final StepType<?> type,
                          @NotNull final ContributedPayload payload) {
        if (payload.version().getVersion() > type.version().getVersion()) {
            this.refuse(true, UNREADABLE);
        } else if (exported.missing().isEmpty()) {
            this.refuse(type.read(payload).isEmpty(), BROKEN);
        } else {
            exported.missing().forEach(field -> this.refuse(true, empty(exported.title(), field.label())));
        }
    }

    /**
     * Names a field that is still empty.
     *
     * @param step  the title of the step's kind
     * @param field the label of the field
     * @return the words
     */
    @NotNull
    private static LocalizedText empty(@NotNull final LocalizedText step, @NotNull final LocalizedText field) {
        return RefusalText.of(
                "\"" + step.in("en") + "\" without \"" + field.in("en") + "\"",
                "„" + step.in("de") + "“ ohne „" + field.in("de") + "“",
                "「" + field.in("ja") + "」が空の「" + step.in("ja") + "」");
    }

    /**
     * Looks at one way a step can go, whoever brings its kind.
     *
     * @param outcome the outcome
     * @param type    the kind of its step; what "only if" asks is its own value and no feature
     */
    private void outcome(@NotNull final ExportedOutcome outcome, @NotNull final StepType<?> type) {
        this.need(!type.equals(CoreSteps.IF) && !outcome.when().equals(Condition.ALWAYS),
                SceneFeature.ANSWER_CONDITION);
        this.need(!outcome.changes().isEmpty(), SceneFeature.ANSWER_CHANGES);
        if (this.target.features().contains(SceneFeature.ANSWER_CHANGES)) {
            this.effects(outcome.changes().stream().flatMap(change -> change.as(SceneChange.WORLD).stream()).toList());
        }
    }

    /**
     * Looks at somebody a step names.
     *
     * @param who the id in the cast
     */
    private void somebody(@NotNull final String who) {
        this.refuse(this.names.member(who).isEmpty(), NOBODY);
    }

    /**
     * Looks at a walk.
     *
     * @param step the step
     * @param walk its data
     */
    private void walk(@NotNull final ExportedStep step, @NotNull final Walk walk) {
        this.refuse(!walk.unknownFields().isEmpty(), UNREADABLE);
        this.somebody(walk.who());
        this.need(walk.pace().isPresent(), SceneFeature.PACE);
        this.need(!walk.blocked().equals(Walk.AROUND_OR_APPEAR), SceneFeature.BLOCKED_RULE);
        this.spot(walk.to(), step.spot(walk.to()));
    }

    /**
     * Looks at a line.
     *
     * @param line the data
     */
    private void line(@NotNull final Line line) {
        this.refuse(!line.unknownFields().isEmpty(), UNREADABLE);
        line.speaker().ifPresent(this::somebody);
        this.need(line.expression().isPresent(), SceneFeature.EXPRESSION);
        this.need(line.voice().isPresent(), SceneFeature.VOICE);
    }

    /**
     * Looks at what only a choice has.
     *
     * @param choice the data
     */
    private void choice(@NotNull final Choice choice) {
        this.refuse(!choice.unknownFields().isEmpty(), UNREADABLE);
        final int most = this.target.maxAnswers().orElse(Integer.MAX_VALUE);
        this.refuse(choice.answers().size() > most, LocalizedText.of("More answers than " + most,
                Map.of("de", "Mehr Antworten als " + most, "ja", most + "個を超える選択肢")));
        for (final Answer answer : choice.answers()) {
            this.refuse(!answer.unknownFields().isEmpty(), UNREADABLE);
        }
    }

    /**
     * Looks at who stands where in a memory.
     *
     * @param step   the step
     * @param memory what is different in it
     */
    private void memory(@NotNull final ExportedStep step, @NotNull final Memory memory) {
        memory.looks().keySet().forEach(this::somebody);
        memory.places().forEach((who, spot) -> {
            this.somebody(who);
            this.spot(spot, step.spot(spot));
        });
    }

    /**
     * Looks at a change of the world.
     *
     * @param changes the data
     */
    private void change(@NotNull final Changes changes) {
        this.refuse(!changes.unknownFields().isEmpty(), UNREADABLE);
        this.effects(changes.effects());
    }

    /**
     * Looks at effects.
     *
     * @param effects the effects
     */
    private void effects(@NotNull final List<Effect> effects) {
        for (final Effect effect : effects) {
            this.refuse(!effect.isKnown(), UNREADABLE);
            this.refuse(effect.isKnown() && this.target.effects().stream()
                            .noneMatch(kind -> effect.as(kind).isPresent()),
                    EFFECTS.getOrDefault(effect.name(), UNREADABLE));
        }
    }

    /**
     * Looks at a spot somebody stands at or walks to.
     *
     * @param spot  the spot
     * @param found where it lies, if that is known
     */
    private void spot(@NotNull final Spot spot, @NotNull final Optional<ExportedSpot> found) {
        this.refuse(!spot.unknownFields().isEmpty(), UNREADABLE);
        this.need(spot.layer().isPresent(), SceneFeature.FIGURE_LAYER);
        final boolean near = spot.as(Spot.NEAR).isPresent();
        this.need(near, SceneFeature.NEAR);
        spot.as(Spot.NEAR).ifPresent(by -> this.somebody(by.who()));
        this.refuse(!near && found.isEmpty(), GONE);
        this.refuse(this.target.needsCells() && found.isPresent() && found.get().cell().isEmpty(), NO_CELL);
    }

    /**
     * Notes a feature the scene uses.
     *
     * @param used    whether it does
     * @param feature the feature
     */
    private void need(final boolean used, @NotNull final SceneFeature feature) {
        if (!used || this.target.features().contains(feature)) {
            return;
        }
        if (this.target.leftOut().containsKey(feature)) {
            final Set<String> steps = this.leftOut.computeIfAbsent(feature, key -> new LinkedHashSet<>());
            this.at.ifPresent(steps::add);
        } else {
            this.refuse(true, feature.title());
        }
    }

    /**
     * Notes something the target does not play.
     *
     * @param needed whether the scene needs it
     * @param what   what it is
     */
    private void refuse(final boolean needed, @NotNull final LocalizedText what) {
        if (needed) {
            final Set<String> steps = this.refused.computeIfAbsent(what, key -> new LinkedHashSet<>());
            this.at.ifPresent(steps::add);
        }
    }
}
