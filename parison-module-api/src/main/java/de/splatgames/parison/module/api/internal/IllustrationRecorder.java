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

package de.splatgames.parison.module.api.internal;

import de.splatgames.parison.module.api.media.IllustrationSpec;
import de.splatgames.parison.module.api.media.SceneStep;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Records the declaration of one illustration and the steps of its scene.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IllustrationRecorder implements IllustrationSpec {

    /**
     * The illustration name as given.
     */
    @NotNull
    final String name;

    /**
     * The module recorder, to reject calls after {@code define}.
     */
    @NotNull
    private final ModuleRecorder owner;

    /**
     * Every recorded step, before it is checked.
     */
    @NotNull
    private final List<RecordedStep> steps = new ArrayList<>();

    /**
     * Creates the recorder of an illustration.
     *
     * @param name  the illustration name
     * @param owner the module recorder
     */
    IllustrationRecorder(@NotNull final String name, @NotNull final ModuleRecorder owner) {
        this.name = name;
        this.owner = owner;
    }

    /**
     * Records a step.
     *
     * @param kind   the step's kind
     * @param layer  the first layer, or {@code null}
     * @param to     the second layer, or {@code null}
     * @param millis the duration
     * @return this recorder
     */
    @NotNull
    private IllustrationSpec record(@NotNull final SceneStep.Kind kind,
                                    @Nullable final String layer,
                                    @Nullable final String to,
                                    final int millis) {
        this.owner.ensureOpen();
        this.steps.add(new RecordedStep(kind, layer, to, millis));
        return this;
    }

    /**
     * Records a move of the pointer.
     *
     * @param layer the target layer
     * @return this recorder
     */
    @NotNull
    @Override
    public IllustrationSpec pointTo(@NotNull final String layer) {
        return this.record(SceneStep.Kind.POINT_TO, Objects.requireNonNull(layer, "layer"), null,
                SceneStep.POINT_TO_MILLIS);
    }

    /**
     * Records a click.
     *
     * @return this recorder
     */
    @NotNull
    @Override
    public IllustrationSpec click() {
        return this.record(SceneStep.Kind.CLICK, null, null, SceneStep.CLICK_MILLIS);
    }

    /**
     * Records a layer that appears.
     *
     * @param layer the layer
     * @return this recorder
     */
    @NotNull
    @Override
    public IllustrationSpec layerIn(@NotNull final String layer) {
        return this.record(SceneStep.Kind.LAYER_IN, Objects.requireNonNull(layer, "layer"), null,
                SceneStep.LAYER_MILLIS);
    }

    /**
     * Records a layer that disappears.
     *
     * @param layer the layer
     * @return this recorder
     */
    @NotNull
    @Override
    public IllustrationSpec layerOut(@NotNull final String layer) {
        return this.record(SceneStep.Kind.LAYER_OUT, Objects.requireNonNull(layer, "layer"), null,
                SceneStep.LAYER_MILLIS);
    }

    /**
     * Records a swap of two layers.
     *
     * @param from the layer that disappears
     * @param to   the layer that appears
     * @return this recorder
     */
    @NotNull
    @Override
    public IllustrationSpec swap(@NotNull final String from, @NotNull final String to) {
        return this.record(SceneStep.Kind.SWAP, Objects.requireNonNull(from, "from"),
                Objects.requireNonNull(to, "to"), SceneStep.SWAP_MILLIS);
    }

    /**
     * Records a hold.
     *
     * @param milliseconds the duration
     * @return this recorder
     */
    @NotNull
    @Override
    public IllustrationSpec hold(final int milliseconds) {
        return this.record(SceneStep.Kind.HOLD, null, null, milliseconds);
    }

    /**
     * Records the still frame.
     *
     * @return this recorder
     */
    @NotNull
    @Override
    public IllustrationSpec still() {
        return this.record(SceneStep.Kind.STILL, null, null, 0);
    }

    /**
     * Checks the recorded steps.
     *
     * @param problems receives the problems
     * @return the checked steps; meaningful only if no problem was added
     */
    @NotNull
    List<SceneStep> check(@NotNull final List<String> problems) {
        final String what = "The scene of illustration " + this.name;
        if (this.steps.size() > SceneStep.MAX_STEPS) {
            problems.add(what + " has " + this.steps.size() + " steps; the maximum is " + SceneStep.MAX_STEPS);
        }
        final List<SceneStep> result = new ArrayList<>();
        boolean pointer = false;
        boolean moves = false;
        int stills = 0;
        long millis = 0;
        for (final RecordedStep step : this.steps) {
            final SceneStep.Kind kind = step.kind();
            boolean valid = true;
            for (final String layer : Arrays.asList(step.layer(), step.to())) {
                if (layer != null && !ModuleRecorder.isValidLocalId(layer)) {
                    problems.add(what + " names the layer \"" + layer + "\", which is no layer name; use "
                            + "lower-case letters, digits and single inner hyphens, starting with a letter, as "
                            + "in data-scene=\"spawn-point\"");
                    valid = false;
                }
            }
            switch (kind) {
                case HOLD -> {
                    if (step.millis() < SceneStep.MIN_HOLD_MILLIS || step.millis() > SceneStep.MAX_HOLD_MILLIS) {
                        problems.add(what + " holds for " + step.millis() + " ms; a hold lasts "
                                + SceneStep.MIN_HOLD_MILLIS + " to " + SceneStep.MAX_HOLD_MILLIS + " ms");
                        valid = false;
                    }
                }
                case STILL -> stills++;
                case CLICK -> {
                    if (!pointer) {
                        problems.add(what + " clicks before the pointer points anywhere; put a pointTo(...) "
                                + "before click()");
                    }
                    moves = true;
                }
                case POINT_TO -> {
                    pointer = true;
                    moves = true;
                }
                case SWAP -> {
                    if (Objects.equals(step.layer(), step.to())) {
                        problems.add(what + " swaps the layer " + step.layer() + " with itself; name two "
                                + "different layers");
                        valid = false;
                    }
                    moves = true;
                }
                default -> moves = true;
            }
            if (valid) {
                millis += step.millis();
                result.add(new SceneStep(kind, step.layer(), step.to(), step.millis()));
            }
        }
        if (stills > 1) {
            problems.add(what + " marks " + stills + " still frames; mark one");
        }
        if (!this.steps.isEmpty() && !moves) {
            problems.add(what + " has no step that moves anything; add pointTo, click, layerIn, layerOut or "
                    + "swap, or declare no steps for a still picture");
        }
        if (millis > SceneStep.MAX_SCENE_MILLIS) {
            problems.add(what + " lasts " + millis + " ms; one pass lasts at most " + SceneStep.MAX_SCENE_MILLIS
                    + " ms, so shorten its holds or steps");
        }
        return result;
    }
}
