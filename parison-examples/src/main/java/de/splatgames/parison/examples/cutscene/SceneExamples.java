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

package de.splatgames.parison.examples.cutscene;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.SceneFinding;
import de.splatgames.parison.cutscene.api.testing.SceneFormats;
import de.splatgames.parison.cutscene.api.testing.StepKinds;
import de.splatgames.parison.module.api.format.FormatContext;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Calls around cutscenes, as a module author writes them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneExamples {

    /**
     * Not instantiable.
     */
    private SceneExamples() {
    }

    /**
     * Checks that the Acme export writes what it says. The body of a test.
     */
    public static void checkFormat() {
        // @start region="checkSceneFormat"
        SceneFormats.check(new AcmeSceneFormat(), List.of(GiveItem.kind(), CoinToss.kind()),
                GiveItem.TYPE.step(new GiveItem("mira", "apple", 2)), CoinToss.TYPE.step(new CoinToss(50)));
        // @end
    }

    /**
     * Checks that the Acme step works with a real one. The body of a test.
     */
    public static void checkKind() {
        // @start region="checkStepKind"
        StepKinds.check(GiveItem.kind(), GiveItem.TYPE.step(new GiveItem("mira", "apple", 2)));
        // @end
    }

    /**
     * Returns what the Acme engine would not play of a scene, as a module asks that has an export of its own, such
     * as one that writes a story with its scenes. Like {@link de.splatgames.parison.examples.voices.VoiceLines}, it
     * refers to the API of another module, so only code that runs when Cutscenes is there calls it.
     *
     * @param context the context of an export
     * @param scene   the scene as an export sees it
     * @return first what makes Acme refuse the scene, then what it leaves out; empty when Acme plays everything, and
     *         also when Cutscenes is not there or no module turned on in the project offers the format {@code acme}
     */
    @NotNull
    @Unmodifiable
    public static List<SceneFinding> acmeFindings(@NotNull final FormatContext context,
                                                  @NotNull final ExportedScene scene) {
        // @start region="sceneExports"
        final List<SceneFinding> findings = context.services().find(CutsceneApi.EXPORTS)
                .flatMap(exports -> exports.format("acme"))
                .map(acme -> acme.target().findings(scene))
                .orElse(List.of());
        // @end
        return findings;
    }
}
