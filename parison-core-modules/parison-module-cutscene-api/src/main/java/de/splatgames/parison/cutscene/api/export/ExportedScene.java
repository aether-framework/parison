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

import de.splatgames.parison.cutscene.api.scene.Scene;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A scene as an export sees it: the stored scene, with places, texts, flags and people resolved to what the engine
 * calls them.
 *
 * @param id    the id of the document
 * @param name  the name people gave the document
 * @param scene the scene as stored, with its trigger and everything else about the whole
 * @param cast  who is in the scene, in order
 * @param steps the steps that lie in the scene itself, in order; each holds those inside it
 * @param names finds what the ids in the trigger and in conditions are called
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record ExportedScene(@NotNull String id, @NotNull String name, @NotNull Scene scene,
                            @NotNull @Unmodifiable List<ExportedCastMember> cast,
                            @NotNull @Unmodifiable List<ExportedStep> steps, @NotNull SceneNames names) {

    /**
     * Copies the lists.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExportedScene {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(scene, "scene");
        cast = List.copyOf(cast);
        steps = List.copyOf(steps);
        Objects.requireNonNull(names, "names");
    }

    /**
     * Returns the name of the scene for the engine, which also suits a file name.
     *
     * @return the key; not blank in a scene that a {@link SceneTarget} let through
     */
    @NotNull
    public String key() {
        return this.scene.key();
    }

    /**
     * Returns every step, those inside others right behind the one that holds them.
     *
     * @return all steps in the order they are read
     */
    @NotNull
    @Unmodifiable
    public List<ExportedStep> allSteps() {
        final List<ExportedStep> all = new ArrayList<>();
        collect(this.steps, all);
        return List.copyOf(all);
    }

    /**
     * Collects steps and those inside them.
     *
     * @param steps the steps
     * @param all   takes them
     */
    private static void collect(@NotNull final List<ExportedStep> steps, @NotNull final List<ExportedStep> all) {
        for (final ExportedStep step : steps) {
            all.add(step);
            step.outcomes().forEach(outcome -> collect(outcome.steps(), all));
        }
    }
}
