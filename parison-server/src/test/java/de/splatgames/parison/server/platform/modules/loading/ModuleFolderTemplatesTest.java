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

package de.splatgames.parison.server.platform.modules.loading;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.template.FolderTemplateCheck;
import de.splatgames.parison.module.api.template.TemplateProblem;
import de.splatgames.parison.server.content.template.surveyor.SurveyorJar;
import de.splatgames.parison.server.content.template.surveyor.SurveyorModule;
import java.io.IOException;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests that the scanner checks a module's folder templates against their files and keeps the module when one has
 * problems.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleFolderTemplatesTest {

    @Test
    @DisplayName("an active module carries every declared template, checked, in declaration order")
    void readsTemplates(@TempDir @NotNull final Path directory) throws IOException {
        try (ModuleRegistry registry = ModuleScanner.scan(SurveyorJar.build(directory))) {
            final InstalledModule surveyor = registry.find(SurveyorModule.ID).orElseThrow();

            assertThat(surveyor.state()).as(surveyor.problems().toString()).isEqualTo(InstalledModule.State.ACTIVE);
            assertThat(surveyor.folderTemplates()).containsOnlyKeys("by-region", "broken", "missing");
            assertThat(surveyor.folderTemplates().keySet()).containsExactly("by-region", "broken", "missing");
            assertThat(surveyor.folderTemplates().get("by-region").require().folderCount()).isEqualTo(4);
        }
    }

    @Test
    @DisplayName("a template with problems or without its file is kept with its problems and named in the warnings")
    void keepsTheModule(@TempDir @NotNull final Path directory) throws IOException {
        try (ModuleRegistry registry = ModuleScanner.scan(SurveyorJar.build(directory))) {
            final InstalledModule surveyor = registry.find(SurveyorModule.ID).orElseThrow();
            final FolderTemplateCheck broken = surveyor.folderTemplates().get("broken");
            final FolderTemplateCheck missing = surveyor.folderTemplates().get("missing");

            assertThat(broken.ok()).isFalse();
            assertThat(broken.problems()).extracting(TemplateProblem::kind)
                    .containsExactly(TemplateProblem.Kind.WRONG_TYPE);
            assertThat(missing.problems().getFirst().arguments()).containsEntry("file",
                    "META-INF/parison/folder-templates/missing.yaml");
            assertThat(surveyor.warnings()).contains("The folder template broken is not offered: line 3, column 11: "
                    + "Expected a text here, but found a number; put it in quotes, such as \"2024\"");
            assertThat(surveyor.warnings()).anySatisfy(warning -> assertThat(warning).startsWith("The folder "
                    + "template missing is not offered: line 1, column 1: The jar has no file"));
        }
    }
}
