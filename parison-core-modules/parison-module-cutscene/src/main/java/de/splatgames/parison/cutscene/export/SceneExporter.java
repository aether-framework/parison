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

package de.splatgames.parison.cutscene.export;

import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.ExportedStep;
import de.splatgames.parison.cutscene.api.export.SceneNames;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.Inside;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.Outcome;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepContext;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.replay.fold.SceneOutline;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.world.api.extension.TermContext;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Turns a stored scene into the scene an export sees: every step under the step and outcome it lies in, with the
 * changes and outcomes its kind names.
 *
 * <p>A step of a kind no module of the project knows keeps its stored data and has no changes and no outcomes; what
 * lay in it, and every other step without a place, is not in the tree, and the open format lists it apart. Changes that
 * depend on the moment, because the kind reads the world, are not known at export time and are left out of the tree:
 * {@link #dependsOnMoment(ExportedStep, KnownSteps, Scene)} tells which.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SceneExporter {

    /**
     * The scene.
     */
    @NotNull
    private final Scene scene;

    /**
     * The kinds of steps there are.
     */
    @NotNull
    private final KnownSteps kinds;

    /**
     * What the ids are called.
     */
    @NotNull
    private final SceneNames names;

    /**
     * The steps put into the tree so far, against loops.
     */
    @NotNull
    private final Set<String> placed = new HashSet<>();

    /**
     * Creates an exporter.
     *
     * @param scene the scene
     * @param kinds the kinds of steps there are
     * @param names what the ids are called
     */
    private SceneExporter(@NotNull final Scene scene, @NotNull final KnownSteps kinds,
                          @NotNull final SceneNames names) {
        this.scene = scene;
        this.kinds = kinds;
        this.names = names;
    }

    /**
     * Returns the scene as an export sees it.
     *
     * @param id    the id of the document
     * @param name  the name of the document
     * @param kinds the kinds of steps there are
     * @param names what the ids are called; its scene is the one exported
     * @return the exported scene
     */
    @NotNull
    static ExportedScene of(@NotNull final String id, @NotNull final String name, @NotNull final KnownSteps kinds,
                            @NotNull final ProjectNames names) {
        final Scene scene = names.scene();
        final SceneExporter exporter = new SceneExporter(scene, kinds, names);
        return new ExportedScene(id, name, scene, scene.cast().stream().map(names::exported).toList(),
                exporter.inside(Optional.empty(), 0), names);
    }

    /**
     * Returns the steps that have no place in the tree of an exported scene, each without what lies in it, in stored
     * order.
     *
     * @param exported the exported scene
     * @param kinds    the kinds of steps there are
     * @param names    what the ids are called
     * @return the steps apart; empty if every step has its place
     */
    @NotNull
    static List<ExportedStep> lost(@NotNull final ExportedScene exported, @NotNull final KnownSteps kinds,
                                   @NotNull final SceneNames names) {
        final SceneExporter exporter = new SceneExporter(exported.scene(), kinds, names);
        exported.allSteps().forEach(step -> exporter.placed.add(step.id()));
        final List<ExportedStep> lost = new ArrayList<>();
        for (final SceneStep step : exported.scene().steps()) {
            if (exporter.placed.add(step.id())) {
                lost.add(exporter.step(step, SceneOutline.MAX_DEPTH + 1));
            }
        }
        return lost;
    }

    /**
     * Tells whether the changes of a step depend on the moment it plays.
     *
     * @param step the step
     * @param kinds the kinds of steps there are
     * @param scene the scene
     * @return {@code true} if its kind asks the world for them
     */
    static boolean dependsOnMoment(@NotNull final ExportedStep step, @NotNull final KnownSteps kinds,
                                   @NotNull final Scene scene) {
        final Optional<ContributedPayload> payload = step.stored().payload();
        final Optional<StepKind> kind = payload.flatMap(kinds::reading);
        if (kind.isEmpty()) {
            return false;
        }
        try {
            kind.get().changes(payload.get(), new Context(scene));
            kind.get().outcomes(payload.get(), new Context(scene));
            return false;
        } catch (final Moment asked) {
            return true;
        }
    }

    /**
     * Returns the steps that lie in one place, in stored order.
     *
     * @param place the step and outcome they lie in; empty for the scene itself
     * @param depth how deep the place lies
     * @return the steps
     */
    @NotNull
    private List<ExportedStep> inside(@NotNull final Optional<Inside> place, final int depth) {
        final List<ExportedStep> steps = new ArrayList<>();
        if (depth > SceneOutline.MAX_DEPTH) {
            return steps;
        }
        for (final SceneStep step : this.scene.steps()) {
            if (step.inside().equals(place) && this.placed.add(step.id())) {
                steps.add(this.step(step, depth));
            }
        }
        return steps;
    }

    /**
     * Returns one step with what lies in it.
     *
     * @param step  the step
     * @param depth how deep it lies
     * @return the exported step
     */
    @NotNull
    private ExportedStep step(@NotNull final SceneStep step, final int depth) {
        final Optional<ContributedPayload> payload = step.payload();
        final Optional<StepKind> kind = payload.flatMap(this.kinds::reading);
        if (kind.isEmpty()) {
            final LocalizedText title = payload.flatMap(this.kinds::kindOf).map(StepKind::title)
                    .orElseGet(() -> LocalizedText.of(payload.map(stored -> stored.type().toString()).orElse("?")));
            return ExportedStep.builder(step, title, this.names).build();
        }
        final ExportedStep.Builder exported = ExportedStep.builder(step, kind.get(), this.names);
        final Context context = new Context(this.scene);
        try {
            exported.changes(kind.get().changes(payload.get(), context));
        } catch (final Moment asked) {
            exported.changes(List.<SceneChange>of());
        }
        List<Outcome> outcomes;
        try {
            outcomes = kind.get().outcomes(payload.get(), context);
        } catch (final Moment asked) {
            outcomes = List.of();
        }
        for (final Outcome outcome : outcomes) {
            exported.outcome(outcome, this.inside(Optional.of(new Inside(step.id(), outcome.id())), depth + 1));
        }
        return exported.build();
    }

    /**
     * What a kind may ask while the scene is exported: who is in the cast. Where people stand and what the world holds
     * depend on the moment the step plays, which an export does not know.
     *
     * @param scene the scene
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Context(@NotNull Scene scene) implements StepContext {

        /**
         * Returns somebody of the cast.
         *
         * @param who the id in the cast
         * @return the member, or empty
         */
        @NotNull
        @Override
        public Optional<CastMember> member(@NotNull final String who) {
            return this.scene.cast(who);
        }

        /**
         * Says that where somebody stands depends on the moment.
         *
         * @param who the id in the cast
         * @return never
         * @throws Moment always
         */
        @NotNull
        @Override
        public Optional<Spot> spot(@NotNull final String who) {
            throw new Moment();
        }

        /**
         * Says that the world depends on the moment.
         *
         * @return never
         * @throws Moment always
         */
        @NotNull
        @Override
        public TermContext world() {
            throw new Moment();
        }
    }

    /**
     * Thrown when a kind asks for what depends on the moment.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Moment extends RuntimeException {

        /**
         * Version of the serialized form.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the signal, without a stack trace.
         */
        private Moment() {
            super("depends on the moment", null, false, false);
        }
    }
}
