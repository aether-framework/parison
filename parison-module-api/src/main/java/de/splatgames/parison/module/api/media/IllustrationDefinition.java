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

package de.splatgames.parison.module.api.media;

import de.splatgames.parison.module.api.ModuleDefinition;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The checked declaration of one illustration, as part of a {@link ModuleDefinition}: its name, which is also the name
 * of its file in the jar, and the steps of its scene.
 *
 * <p>An illustration is a module asset of its own, not part of any one place that shows it: activities, the module's
 * cover and the module's browser code refer to it by name, and Parison serves it to the browser once for all of
 * them.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name  the name of the illustration, unique in the module
 * @param steps the steps of its scene in declaration order; empty for a still picture
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IllustrationSpec
 * @see Illustration
 */
public record IllustrationDefinition(@NotNull String name, @NotNull @Unmodifiable List<SceneStep> steps) {

    /**
     * The jar directory of the illustration files, with its closing slash.
     */
    public static final String DIRECTORY = "META-INF/parison/illustrations/";

    /**
     * The most illustrations a module declares.
     */
    public static final int MAX_ILLUSTRATIONS = 64;

    /**
     * Validates the components and copies the steps.
     *
     * @throws NullPointerException if a component is {@code null} or {@code steps} contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IllustrationDefinition {
        Objects.requireNonNull(name, "name");
        steps = List.copyOf(Objects.requireNonNull(steps, "steps"));
    }

    /**
     * Returns the jar entry of the illustration's file.
     *
     * @return {@code META-INF/parison/illustrations/<name>.svg}
     */
    @NotNull
    public String entry() {
        return DIRECTORY + this.name + ".svg";
    }

    /**
     * Tells whether the illustration is a scene, a picture with steps.
     *
     * @return {@code true} if it has steps
     */
    public boolean scene() {
        return !this.steps.isEmpty();
    }

    /**
     * Returns how long one pass of the scene lasts.
     *
     * @return the sum of the steps' durations in milliseconds; {@code 0} for a still picture
     */
    public int millis() {
        return this.steps.stream().mapToInt(SceneStep::millis).sum();
    }

    /**
     * Returns the layers the scene names, each once.
     *
     * @return the layer names in the order the steps first name them
     */
    @NotNull
    @Unmodifiable
    public Set<String> layers() {
        final Set<String> layers = new LinkedHashSet<>();
        for (final SceneStep step : this.steps) {
            if (step.layer() != null) {
                layers.add(step.layer());
            }
            if (step.to() != null) {
                layers.add(step.to());
            }
        }
        return Collections.unmodifiableSet(layers);
    }

    /**
     * Returns the layers that are hidden when the scene starts: those whose first step lets them appear.
     *
     * @return the layer names in the order the steps first name them; empty for a still picture
     */
    @NotNull
    @Unmodifiable
    public Set<String> hiddenAtStart() {
        final Set<String> seen = new LinkedHashSet<>();
        final Set<String> hidden = new LinkedHashSet<>();
        for (final SceneStep step : this.steps) {
            switch (step.kind()) {
                case LAYER_IN -> {
                    if (seen.add(Objects.requireNonNull(step.layer()))) {
                        hidden.add(step.layer());
                    }
                }
                case SWAP -> {
                    seen.add(Objects.requireNonNull(step.layer()));
                    if (seen.add(Objects.requireNonNull(step.to()))) {
                        hidden.add(step.to());
                    }
                }
                case POINT_TO, LAYER_OUT -> seen.add(Objects.requireNonNull(step.layer()));
                default -> {
                    // A click, a hold and the still frame name no layer.
                }
            }
        }
        return Collections.unmodifiableSet(hidden);
    }

    /**
     * Returns where the still frame of the scene is.
     *
     * @return the number of steps played before the still frame: the index of the {@link SceneStep.Kind#STILL} step,
     *         or the number of steps when the scene declares none
     */
    public int stillAfter() {
        for (int index = 0; index < this.steps.size(); index++) {
            if (this.steps.get(index).kind() == SceneStep.Kind.STILL) {
                return index;
            }
        }
        return this.steps.size();
    }
}
