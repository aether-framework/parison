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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.CutsceneModule;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.SceneExports;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.cutscene.export.ExportFormatsAction.ExportFormat;
import de.splatgames.parison.cutscene.export.ExportFormatsAction.ExportFormats;
import de.splatgames.parison.cutscene.export.ExportFormatsAction.ListFormats;
import de.splatgames.parison.cutscene.step.CoreStepKinds;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The list of formats a person may export a scene into: the open format first, then every format of the project, each
 * with its name in three languages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportFormatsActionTest {

    /**
     * The open format comes first with its words, then the others as the project lists them.
     */
    @Test
    @DisplayName("the open format comes first, then the formats of the project")
    void listsEveryFormat() {
        final SceneTarget target = SceneTarget.of("toy", LocalizedText.of("Toy", Map.of("de", "Spielzeug"))).build();
        final ProjectExports exports = new ProjectExports(List.of(
                new OpenSceneFormat(KnownSteps.of(CoreStepKinds::all)), new Toy(target)));

        final List<ExportFormat> formats = run(exports).requireOutput().formats();

        assertThat(formats).extracting(ExportFormat::name).containsExactly(SceneExports.OPEN, "toy");
        assertThat(formats.getFirst().title()).containsOnlyKeys("en", "de", "ja");
        assertThat(formats.getFirst().description()).containsOnlyKeys("en", "de", "ja");
        assertThat(formats.get(1).title()).containsEntry("en", "Toy").containsEntry("de", "Spielzeug");
        assertThat(formats.get(1).description()).isEmpty();
    }

    /**
     * Names that clash are listed as left out, with their modules.
     */
    @Test
    @DisplayName("names that clash are listed as left out, with their modules")
    void listsTheClashes() {
        final ProjectExports exports = new ProjectExports(List.of(new OpenSceneFormat(KnownSteps.of(
                CoreStepKinds::all))), Map.of("toy", List.of(ModuleId.of("acme.one"), ModuleId.of("acme.two"))));

        final ExportFormats listed = run(exports).requireOutput();

        assertThat(listed.formats()).extracting(ExportFormat::name).containsExactly(SceneExports.OPEN);
        assertThat(listed.left()).containsExactly(new ExportFormatsAction.LeftOut("toy", List.of("acme.one",
                "acme.two")));
    }

    /**
     * A project without the exports of the module lists nothing and does not fail.
     */
    @Test
    @DisplayName("without the module's exports the list is empty")
    void withoutExports() {
        final ActionRunResult<ExportFormats> result = ModuleTester.of(CutsceneModule.class)
                .action(ExportFormatsAction.FORMATS).services(Services.none()).run(new ListFormats());

        assertThat(result.requireOutput().formats()).isEmpty();
    }

    /**
     * Lists the formats of a project.
     *
     * @param exports the formats
     * @return the result
     */
    @NotNull
    private static ActionRunResult<ExportFormats> run(@NotNull final ProjectExports exports) {
        final Services services = Services.of(ServiceCall.of("p1", new ServiceCaller("person-1",
                        ModuleId.of("core.cutscene")), ProjectDocuments.none()),
                List.of(ServiceDefinition.of(CutsceneApi.EXPORTS, "1.0", call -> exports)));
        return ModuleTester.of(CutsceneModule.class).action(ExportFormatsAction.FORMATS).services(services)
                .run(new ListFormats());
    }

    /**
     * A format that writes one file.
     *
     * @param target what it plays
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Toy(@NotNull SceneTarget target) implements SceneFormat {

        /**
         * Writes one file.
         *
         * @param scene the scene
         * @return the file
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final ExportedScene scene) {
            return FileSet.builder().text("toy.txt", scene.key()).build();
        }
    }
}
