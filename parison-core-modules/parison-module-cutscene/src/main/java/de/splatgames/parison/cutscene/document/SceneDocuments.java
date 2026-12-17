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

package de.splatgames.parison.cutscene.document;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneSettings;
import de.splatgames.parison.cutscene.check.SceneCheck;
import de.splatgames.parison.module.api.ModuleSpec;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the documents of the module: one per scene, and the settings all scenes of a project share.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneDocuments {

    /**
     * Not instantiable.
     */
    private SceneDocuments() {
    }

    /**
     * Declares both documents.
     *
     * @param module the module's declaration
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.document(CutsceneApi.SCENE)
                .displayName("Scene")
                .displayName("de", "Szene")
                .displayName("ja", "シーン")
                .description("What happens in a scene, step by step: who walks where, who says what, what changes")
                .description("de", "Was in einer Szene geschieht, Schritt für Schritt: wer wohin geht, wer was sagt "
                        + "und was sich ändert")
                .description("ja", "シーンの流れ：誰がどこへ歩き、何を話し、何が変わるか")
                .icon("clapperboard")
                .codec(Scene.CODEC)
                .data(FirstVersion.VERSION, new FirstVersion())
                .initial(() -> Scene.builder("").build())
                .check(new SceneCheck());
        module.document(CutsceneApi.SETTINGS)
                .displayName("Scene settings")
                .displayName("de", "Szeneneinstellungen")
                .displayName("ja", "シーンの設定")
                .description("The size of the game's picture, and who stands in for the player while you write a scene")
                .description("de", "Die Bildgröße des Spiels und wer beim Schreiben einer Szene für den Spieler steht")
                .description("ja", "ゲーム画面の大きさと、シーン作成時にプレイヤーの代わりに立つキャラクター")
                .icon("settings-2")
                .codec(SceneSettings.CODEC)
                .data(FirstVersion.VERSION, new FirstVersion())
                .initial(() -> SceneSettings.EMPTY)
                .onePerProject();
    }
}
