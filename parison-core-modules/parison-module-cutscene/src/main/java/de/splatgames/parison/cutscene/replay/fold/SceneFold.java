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

import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Reads a scene from top to bottom into what is true after each step.
 *
 * <p>The steps count in the order of the scene, whatever their times: those only say when something is seen, and a
 * step waits for whatever it needs. So this is the world whoever watches the scene, jumps into it or skips it finds.
 *
 * {@snippet lang = java:
 * final SceneFold fold = SceneFold.of(SceneSetting.of(scene, kinds, world, ground));
 * final SceneRun run = fold.run(Map.of("question", "yes"));
 * final Standing mira = run.after().person("mira");
 * final Set<Optional<Object>> flag = fold.ways().after(new Thing(Thing.Kind.FLAG, danced.flag()));
 *}
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneFold {

    /**
     * The scene and what it is played on.
     */
    @NotNull
    private final SceneSetting setting;

    /**
     * The steps with their places.
     */
    @NotNull
    private final SceneOutline outline;

    /**
     * What the steps do.
     */
    @NotNull
    private final Rules rules;

    /**
     * Creates a fold.
     *
     * @param setting the scene and what it is played on
     */
    private SceneFold(@NotNull final SceneSetting setting) {
        this.setting = setting;
        this.outline = SceneOutline.of(setting.scene(), setting.kinds());
        this.rules = new Rules(setting);
    }

    /**
     * Reads a scene.
     *
     * @param setting the scene and what it is played on
     * @return what goes along its ways
     */
    @NotNull
    public static SceneFold of(@NotNull final SceneSetting setting) {
        return new SceneFold(Objects.requireNonNull(setting, "setting"));
    }

    /**
     * Returns the scene.
     *
     * @return the scene and what it is played on
     */
    @NotNull
    public SceneSetting setting() {
        return this.setting;
    }

    /**
     * Returns the steps with their places.
     *
     * @return the order the steps are read in
     */
    @NotNull
    public SceneOutline outline() {
        return this.outline;
    }

    /**
     * Goes along one way.
     *
     * @param answers the way to take at a step, by the id of the step; it counts where the scene leaves the way open,
     *                and the first open way is taken where it is missing
     * @return what is true before and after each step
     */
    @NotNull
    public SceneRun run(@NotNull final Map<String, String> answers) {
        return SceneRun.of(this.outline, this.rules, Map.copyOf(answers));
    }

    /**
     * Goes along every way there is.
     *
     * @return what may be true before each step and after the scene
     */
    @NotNull
    public SceneWays ways() {
        return SceneWays.of(this.outline, this.rules);
    }
}
