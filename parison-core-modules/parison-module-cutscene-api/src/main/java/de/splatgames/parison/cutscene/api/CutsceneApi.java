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

package de.splatgames.parison.cutscene.api;

import de.splatgames.parison.cutscene.api.export.SceneExports;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneSettings;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepKinds;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.service.ServiceRef;
import org.jetbrains.annotations.NotNull;

/**
 * The id, the documents and the extension points of the Cutscenes module, for modules that read scenes or add steps or
 * exports.
 *
 * <p>Such a module declares Cutscenes as a dependency and contributes from its integration:
 *
 * {@snippet lang=java id=acmeScenes :
 * module.dependsOn(CutsceneApi.ID, "^0.1")
 *         .integration(CutsceneApi.ID, () -> scenes -> scenes
 *                 .contribute(CutsceneApi.STEP_KINDS, GiveItem.kind())
 *                 .contribute(CutsceneApi.STEP_KINDS, CoinToss.kind())
 *                 .contribute(CutsceneApi.FORMATS, new AcmeSceneFormat()));
 * }
 *
 * <h2>Contract</h2>
 * The constants never change their meaning; one that has to change is added under a new name or major.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CutsceneApi {

    /**
     * The id of the Cutscenes module, {@code core.cutscene}.
     *
     * <p>A module whose dependency is optional names it as {@code ModuleId.of("core.cutscene")} instead, because
     * reading this constant loads this class, which is missing when Cutscenes is not installed:
     *
     * {@snippet lang=java id=optionalScenes :
     * final ModuleId cutscenes = ModuleId.of("core.cutscene"); // CutsceneApi may be missing here
     * module.optionalDependency(cutscenes, "^0.1")
     *         .integration(cutscenes, () -> scenes -> scenes
     *                 .contribute(CutsceneApi.STEP_KINDS, RingBell.kind()));
     * }
     *
     * Everything inside the integration runs only where Cutscenes is installed, so it may use this package.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("core.cutscene");

    /**
     * A scene, {@code core.cutscene:scene}, one document each.
     */
    @NotNull
    public static final DocumentType<Scene> SCENE = DocumentType.of(ID, "scene", Scene.class);

    /**
     * What all scenes of a project share, {@code core.cutscene:settings}. A project has at most one.
     */
    @NotNull
    public static final DocumentType<SceneSettings> SETTINGS = DocumentType.of(ID, "settings", SceneSettings.class);

    /**
     * Kinds of steps, {@code core.cutscene/steps@1}. The kinds Parison brings are not among the contributions: a
     * module does not contribute to itself.
     */
    @NotNull
    public static final ExtensionPoint<StepKind> STEP_KINDS = ExtensionPoint.of(ID, "steps", 1, StepKind.class);

    /**
     * Exports of scenes, {@code core.cutscene/formats@1}.
     *
     * <p>Parison offers each format where people export a scene, and asks its {@link SceneFormat#target()} already
     * while they write, so that the editor says early what the export would refuse. A format needs no page of its own:
     * the Cutscenes module shows the choice, the refusals and the files.
     */
    @NotNull
    public static final ExtensionPoint<SceneFormat> FORMATS = ExtensionPoint.of(ID, "formats", 1, SceneFormat.class);

    /**
     * The kinds of steps the scenes of a project can have, {@code core.cutscene/kinds@1}.
     */
    @NotNull
    public static final ServiceRef<StepKinds> KINDS = ServiceRef.of(ID, "kinds", 1, StepKinds.class);

    /**
     * The formats scenes can be exported in, {@code core.cutscene/exports@1}: the open one and those of
     * {@link #FORMATS}.
     */
    @NotNull
    public static final ServiceRef<SceneExports> EXPORTS = ServiceRef.of(ID, "exports", 1, SceneExports.class);

    /**
     * Not instantiable.
     */
    private CutsceneApi() {
    }
}
