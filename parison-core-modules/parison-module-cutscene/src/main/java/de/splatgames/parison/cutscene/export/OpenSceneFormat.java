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

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.SceneExports;
import de.splatgames.parison.cutscene.api.export.SceneFeature;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The open format {@code parison-scene}: one {@code scene.json} that any engine can read with a JSON library, and
 * beside it {@code strings/<language>.json} with the words of every text.
 *
 * <p>It writes every scene. Steps keep their stored data, also those of a module that is off, steps without a place
 * are written apart under {@code lost}, and whatever it cannot say, such as a text without words or changes that
 * depend on the moment, it lists under {@code problems} with the steps it is about. It refuses only what no game could
 * play: a line nobody in the cast says, and a step that needs a place and has none.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OpenSceneFormat implements SceneFormat {

    /**
     * The path of the scene file.
     */
    @NotNull
    static final String SCENE_FILE = "scene.json";

    /**
     * The resource beside this class that holds the JSON Schema of the scene file, as reading help for engine
     * developers; the module's guide describes the format around it.
     */
    @NotNull
    static final String SCENE_SCHEMA = "scene.schema.json";

    /**
     * The resource beside this class that holds the JSON Schema of a file of words, {@code strings/<language>.json}.
     */
    @NotNull
    static final String STRINGS_SCHEMA = "strings.schema.json";

    /**
     * The name of the format in its files.
     */
    @NotNull
    static final String FORMAT = "parison.scene";

    /**
     * The version of the files.
     */
    static final int VERSION = 1;

    /**
     * The title.
     */
    @NotNull
    private static final LocalizedText TITLE = LocalizedText.of("Parison scene (open JSON)",
            Map.of("de", "Parison-Szene (offenes JSON)", "ja", "Parisonシーン（オープンJSON）"));

    /**
     * The kinds of steps there are.
     */
    @NotNull
    private final KnownSteps kinds;

    /**
     * What the format plays: everything.
     */
    @NotNull
    private final SceneTarget target;

    /**
     * Creates the format.
     *
     * @param kinds the kinds of steps there are
     */
    OpenSceneFormat(@NotNull final KnownSteps kinds) {
        this.kinds = kinds;
        this.target = SceneTarget.of(SceneExports.OPEN, TITLE).supports(SceneFeature.values()).build();
    }

    /**
     * Returns what the format plays: every feature of a scene.
     *
     * @return the target
     */
    @NotNull
    @Override
    public SceneTarget target() {
        return this.target;
    }

    /**
     * Returns a description of the format.
     *
     * @return the description in English
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("Every step as stored, with the words of each language beside it, for any engine.");
    }

    /**
     * Returns the description in German and Japanese.
     *
     * @return the translations
     */
    @NotNull
    @Override
    public Map<String, String> descriptionTranslations() {
        return Map.of("de", "Jeder Schritt wie gespeichert, daneben die Worte jeder Sprache, für jede Engine.",
                "ja", "すべてのステップを保存されたまま、各言語の言葉を添えて。どのエンジンでも使えます。");
    }

    /**
     * Returns why the format refuses a scene: only lines nobody in the cast says and steps without their place.
     *
     * @param scene the scene
     * @return the reason, naming the steps; empty if the scene can be written
     */
    @NotNull
    @Override
    public Optional<FormatRefusal> refusal(@NotNull final ExportedScene scene) {
        return OpenSceneRefusal.of(scene, this.kinds);
    }

    /**
     * Writes a scene with only what the format itself notices.
     *
     * @param scene the scene
     * @return the files
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final ExportedScene scene) {
        return this.write(scene, List.of());
    }

    /**
     * Writes a scene with what the check found in it.
     *
     * @param scene the scene
     * @param found what the check found, in any order
     * @return {@code scene.json} and one {@code strings/<language>.json} for each language that has words
     */
    @NotNull
    FileSet write(@NotNull final ExportedScene scene, @NotNull final List<Problem> found) {
        return this.write(scene, found, Optional.empty());
    }

    /**
     * Writes a scene with what the check found in it and the yes given to its flashing.
     *
     * @param scene     the scene
     * @param found     what the check found, in any order
     * @param confirmed the token of the yes to the flashing, kept in the scene file
     * @return {@code scene.json} and one {@code strings/<language>.json} for each language that has words
     */
    @NotNull
    FileSet write(@NotNull final ExportedScene scene, @NotNull final List<Problem> found,
                  @NotNull final Optional<String> confirmed) {
        return new OpenSceneWriter(scene, this.kinds).write(found, confirmed);
    }

    /**
     * Tells whether a step is of a kind this module brings.
     *
     * @param payload the payload of the step
     * @return {@code true} for a core kind
     */
    static boolean core(@NotNull final ContributedPayload payload) {
        return payload.type().module().equals(CutsceneApi.ID);
    }
}
