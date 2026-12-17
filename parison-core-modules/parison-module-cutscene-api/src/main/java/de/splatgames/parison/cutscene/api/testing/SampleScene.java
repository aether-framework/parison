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
import de.splatgames.parison.cutscene.api.core.If;
import de.splatgames.parison.cutscene.api.core.Memory;
import de.splatgames.parison.cutscene.api.export.ExportedCastMember;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.ExportedSpot;
import de.splatgames.parison.cutscene.api.export.ExportedStep;
import de.splatgames.parison.cutscene.api.export.ExportedText;
import de.splatgames.parison.cutscene.api.export.SceneNames;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Inside;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.Outcome;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A small scene as Parison would hand it to an export: a map of 16 pixel cells, and Mira, Tom and the player.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param scene the scene as stored
 * @param words the words of every text, from which the keys come too
 * @param kinds the kinds of steps Parison does not bring
 * @param alike whether texts with one name have one key in every step, so that a key does not tell the step
 * @author Erik Pförtner
 * @since 0.1.0
 */
record SampleScene(@NotNull Scene scene,
                   @NotNull String words,
                   @NotNull @Unmodifiable List<StepKind> kinds,
                   boolean alike) implements SceneNames {

    /**
     * The map.
     */
    @NotNull
    static final DocumentRef MAP = DocumentRef.of("01890000-0000-7000-8000-000000000001");

    /**
     * The edge of a cell in pixels.
     */
    private static final int CELL = 16;

    /**
     * Returns a scene with steps.
     *
     * @param steps what happens
     * @return the scene, without anything else
     */
    @NotNull
    static SampleScene of(@NotNull final SceneStep... steps) {
        return new SampleScene(Scene.builder("meeting").map(MAP).cast(List.of(
                CastMember.of(Participant.character("mira", character(2))),
                CastMember.of(Participant.character("tom", character(3))),
                CastMember.of(Participant.player("player")).from(CastStart.WHEREVER)))
                .steps(List.of(steps)).build(), "hello", List.of(), false);
    }

    /**
     * Returns a reference to a character.
     *
     * @param number tells the characters apart, one digit
     * @return the reference
     */
    @NotNull
    private static CharacterRef character(final int number) {
        return CharacterRef.of("01890000-0000-7000-8000-00000000000" + number);
    }

    /**
     * Returns this scene with other words.
     *
     * @param other the words
     * @return the copy
     */
    @NotNull
    SampleScene withWords(@NotNull final String other) {
        return new SampleScene(this.scene, other, this.kinds, this.alike);
    }

    /**
     * Returns this scene with the kinds of its steps.
     *
     * @param known the kinds Parison does not bring
     * @return the copy
     */
    @NotNull
    SampleScene withKinds(@NotNull final List<StepKind> known) {
        return new SampleScene(this.scene, this.words, List.copyOf(known), this.alike);
    }

    /**
     * Returns this scene with keys that do not tell which step a text belongs to.
     *
     * @return the copy
     */
    @NotNull
    SampleScene withTextsAlike() {
        return new SampleScene(this.scene, this.words, this.kinds, true);
    }

    /**
     * Returns this scene with something changed.
     *
     * @param changed the scene as stored
     * @return the copy
     */
    @NotNull
    SampleScene with(@NotNull final Scene.Builder changed) {
        return new SampleScene(changed.build(), this.words, this.kinds, this.alike);
    }

    /**
     * Returns the scene as an export sees it.
     *
     * @return the view
     */
    @NotNull
    ExportedScene exported() {
        return new ExportedScene("01890000-0000-7000-8000-000000000004", "Meeting", this.scene,
                this.scene.cast().stream().map(this::member).toList(), this.inside(Optional.empty()), this);
    }

    /**
     * Returns the steps in one place.
     *
     * @param place the outcome around them, or empty for the scene itself
     * @return the steps
     */
    @NotNull
    private List<ExportedStep> inside(@NotNull final Optional<Inside> place) {
        final List<ExportedStep> steps = new ArrayList<>();
        for (final SceneStep step : this.scene.steps()) {
            if (step.inside().equals(place)) {
                steps.add(this.step(step));
            }
        }
        return steps;
    }

    /**
     * Returns a step.
     *
     * @param step the step as stored
     * @return the view
     */
    @NotNull
    private ExportedStep step(@NotNull final SceneStep step) {
        final ContributedPayload payload = step.payload().orElseThrow();
        final Optional<StepKind> kind = this.kinds.stream().filter(known -> known.type().equals(payload.type()))
                .findFirst();
        if (kind.isPresent()) {
            return this.step(step, payload, kind.get());
        }
        final ExportedStep.Builder exported = ExportedStep.builder(step,
                LocalizedText.of(payload.type().toString()), this);
        CoreSteps.CHANGE.read(payload).ifPresent(change -> exported.changes(changes(change.effects())));
        CoreSteps.CHOICE.read(payload).ifPresent(choice -> {
            for (final Answer answer : choice.answers()) {
                exported.outcome(Outcome.of(answer.id()).when(answer.when()).changes(changes(answer.effects()))
                        .text("answer." + answer.id()), this.inside(Optional.of(new Inside(step.id(), answer.id()))));
            }
        });
        CoreSteps.IF.read(payload).ifPresent(asked -> List.of(If.THEN, If.ELSE)
                .forEach(way -> exported.outcome(Outcome.of(way), this.inside(Optional.of(new Inside(step.id(),
                        way))))));
        CoreSteps.MEMORY.read(payload).ifPresent(memory -> exported.outcome(Outcome.of(Memory.INSIDE),
                this.inside(Optional.of(new Inside(step.id(), Memory.INSIDE)))));
        return exported.build();
    }

    /**
     * Returns a step of a kind Parison does not bring.
     *
     * @param step    the step as stored
     * @param payload its data
     * @param kind    its kind, which says what it changes and how it can go
     * @return the view
     */
    @NotNull
    private ExportedStep step(@NotNull final SceneStep step, @NotNull final ContributedPayload payload,
                              @NotNull final StepKind kind) {
        final SampleContext context = new SampleContext(this.scene);
        final ExportedStep.Builder exported = ExportedStep.builder(step, kind, this)
                .changes(kind.changes(payload, context));
        for (final Outcome outcome : kind.outcomes(payload, context)) {
            exported.outcome(outcome, this.inside(Optional.of(new Inside(step.id(), outcome.id()))));
        }
        return exported.build();
    }

    /**
     * Returns effects as changes.
     *
     * @param effects the effects
     * @return the changes
     */
    @NotNull
    private static List<SceneChange> changes(@NotNull final List<Effect> effects) {
        return effects.stream().map(SceneChange::world).toList();
    }

    /**
     * Returns somebody of the cast.
     *
     * @param member the cast member as stored
     * @return the view
     */
    @NotNull
    private ExportedCastMember member(@NotNull final CastMember member) {
        final ExportedCastMember exported = ExportedCastMember.of(member.id(), member);
        return member.from().flatMap(CastStart::spot).flatMap(this::spot).map(exported::startingAt).orElse(exported);
    }

    /**
     * Returns where a spot lies.
     *
     * @param spot the spot
     * @return the place on the map, or empty for a spot near somebody
     */
    @NotNull
    @Override
    public Optional<ExportedSpot> spot(@NotNull final Spot spot) {
        final Optional<ExportedSpot> cell = spot.as(Spot.CELL).map(at -> ExportedSpot.of(at.map(),
                (at.x() + 0.5) * CELL, (at.y() + 0.5) * CELL).withCell(new CellPoint(at.x(), at.y())));
        final Optional<ExportedSpot> found = cell.or(() -> spot.as(Spot.FREE)
                .map(at -> ExportedSpot.of(at.map(), at.x(), at.y())));
        return found.map(at -> spot.layer().map(at::withLayer).orElse(at));
    }

    /**
     * Returns somebody of the cast.
     *
     * @param id the id in the cast
     * @return the cast member, or empty if nobody has the id
     */
    @NotNull
    @Override
    public Optional<ExportedCastMember> member(@NotNull final String id) {
        return this.scene.cast(id).map(this::member);
    }

    /**
     * Returns a text of a step.
     *
     * @param step the id of the step
     * @param slot the name of the text in the step
     * @return the text, in English
     */
    @NotNull
    @Override
    public ExportedText text(@NotNull final String step, @NotNull final String slot) {
        final String key = this.scene.key() + "." + (this.alike ? "step" : step) + "." + slot + "." + this.words;
        return new ExportedText(key, Map.of("en", this.words + " " + slot));
    }

    /**
     * Returns what a flag is called.
     *
     * @param flag the flag
     * @return a key with the id
     */
    @NotNull
    @Override
    public String key(@NotNull final FlagRef flag) {
        return "flag-" + flag.flag();
    }

    /**
     * Returns what a variable is called.
     *
     * @param variable the variable
     * @return a key with the id
     */
    @NotNull
    @Override
    public String key(@NotNull final VariableRef variable) {
        return "variable-" + variable.variable();
    }
}
