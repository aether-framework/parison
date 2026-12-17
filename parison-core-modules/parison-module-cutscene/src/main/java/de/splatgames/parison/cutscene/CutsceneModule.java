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

package de.splatgames.parison.cutscene;

import de.splatgames.parison.cutscene.agent.SceneAgent;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.document.SceneDocuments;
import de.splatgames.parison.cutscene.example.ExampleAction;
import de.splatgames.parison.cutscene.example.ExampleTexts;
import de.splatgames.parison.cutscene.export.ExportFormatsAction;
import de.splatgames.parison.cutscene.export.SceneExportAction;
import de.splatgames.parison.cutscene.release.CutsceneReleases;
import de.splatgames.parison.cutscene.replay.ReplayAction;
import de.splatgames.parison.cutscene.settings.EngineOffers;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.cutscene.text.CutscenesOnTranslation;
import de.splatgames.parison.cutscene.text.SceneTextActions;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import org.jetbrains.annotations.NotNull;

/**
 * The Cutscenes module, {@code core.cutscene}: the scenes of a game.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CutsceneModule implements ParisonModule {

    /**
     * The module's id, {@code core.cutscene}.
     */
    @NotNull
    public static final ModuleId ID = CutsceneApi.ID;

    /**
     * Creates the module; the platform creates it through the manifest's main class.
     */
    public CutsceneModule() {
        // Nothing to set up: the declaration happens in define.
    }

    /**
     * Declares the module: its scenes and their settings, the steps Parison brings, how lines are stored, the points
     * where other modules add steps and exports, and the modules it builds on.
     *
     * @param module the declaration
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.legal().license("Apache-2.0").copyright("2026 Splatgames.de Software and Contributors");
        module.id(ID)
                .version("0.1.0")
                .requiresHost("^0.1")
                .displayName("Cutscenes")
                .displayName("de", "Zwischensequenzen")
                .displayName("ja", "カットシーン")
                .description("The scenes of a game: who walks where, who says what, and what changes")
                .description("de", "Die Szenen eines Spiels: wer wohin geht, wer was sagt und was sich ändert")
                .description("ja", "ゲームのシーン：誰がどこへ歩き、何を話し、何が変わるか")
                .icon("clapperboard")
                .apiPackage("de.splatgames.parison.cutscene.api");
        SceneDocuments.define(module);
        KnownSteps.define(module);
        SceneTextActions.define(module);
        ExampleAction.define(module);
        ExampleTexts.define(module);
        ReplayAction.define(module);
        SceneExportAction.define(module);
        SceneAgent.declare(module);
        CutsceneReleases.declare(module);
        ExportFormatsAction.define(module);
        module.extensionPoint(CutsceneApi.STEP_KINDS, StepKind::describe)
                .extensionPoint(CutsceneApi.FORMATS, EngineOffers::describe);
        dependencies(module);
    }

    /**
     * Declares the modules a scene needs, each with the reason a person reads when they switch Cutscenes on.
     *
     * @param module the declaration
     */
    private static void dependencies(@NotNull final ModuleSpec module) {
        final ModuleId maps = ModuleId.of("core.map");
        module.dependsOn(maps, "^0.1")
                .dependencyReason(maps, "for the places where a scene happens")
                .dependencyReason(maps, "de", "für die Orte, an denen eine Szene spielt")
                .dependencyReason(maps, "ja", "シーンの舞台となる場所のため");
        final ModuleId characters = ModuleId.of("core.npc");
        module.dependsOn(characters, "^0.1")
                .dependencyReason(characters, "for who takes part in a scene")
                .dependencyReason(characters, "de", "für die Figuren, die in einer Szene auftreten")
                .dependencyReason(characters, "ja", "シーンに登場するキャラクターのため");
        final ModuleId translation = ModuleId.of("core.translation");
        module.dependsOn(translation, "^0.1")
                .dependencyReason(translation, "for what is said, in every language of the project")
                .dependencyReason(translation, "de", "für das Gesagte in jeder Sprache des Projekts")
                .dependencyReason(translation, "ja", "プロジェクトの全言語でのセリフのため")
                .integration(translation, () -> new CutscenesOnTranslation());
        final ModuleId world = ModuleId.of("core.world");
        module.dependsOn(world, "^0.1")
                .dependencyReason(world, "for conditions and what the game remembers")
                .dependencyReason(world, "de", "für Bedingungen und das, was das Spiel sich merkt")
                .dependencyReason(world, "ja", "条件とゲームが記憶する内容のため");
    }

    /**
     * Names the module.
     *
     * @return {@code CutsceneModule[core.cutscene]}
     */
    @NotNull
    @Override
    public String toString() {
        return "CutsceneModule[" + ID.value() + "]";
    }
}
