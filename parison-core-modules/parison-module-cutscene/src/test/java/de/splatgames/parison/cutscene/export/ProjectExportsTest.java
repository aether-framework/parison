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

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.SceneExports;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.FileSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The formats of a project: a format that takes the open format's name, or a name another module's format has too,
 * is left out and named with its modules, whatever order the modules load in.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProjectExportsTest {

    /**
     * Neither of two formats with one name is offered, in any load order, and the open format keeps its name.
     */
    @Test
    @DisplayName("a format named like another or like the open one is left out and named, in any load order")
    void clashesAreLeftOutAndNamed() {
        final List<Contributed<?>> contributions = new ArrayList<>(List.of(
                Contributed.of(CutsceneApi.FORMATS, ModuleId.of("acme.one"), new Named("toy")),
                Contributed.of(CutsceneApi.FORMATS, ModuleId.of("acme.two"), new Named("toy")),
                Contributed.of(CutsceneApi.FORMATS, ModuleId.of("acme.three"), new Named(SceneExports.OPEN)),
                Contributed.of(CutsceneApi.FORMATS, ModuleId.of("acme.four"), new Named("plain"))));
        for (int order = 0; order < 4; order++) {
            Collections.rotate(contributions, 1);
            final ProjectExports exports = ProjectExports.of(Extensions.from(contributions));

            assertThat(exports.formats()).extracting(SceneFormat::name).containsExactly(SceneExports.OPEN, "plain");
            assertThat(exports.format(SceneExports.OPEN).orElseThrow()).isInstanceOf(OpenSceneFormat.class);
            assertThat(exports.clashes()).isEqualTo(Map.of(SceneExports.OPEN, List.of(ModuleId.of("acme.three")),
                    "toy", List.of(ModuleId.of("acme.one"), ModuleId.of("acme.two"))));
        }
    }

    /**
     * A format with a name and nothing else.
     *
     * @param name its name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Named(@NotNull String name) implements SceneFormat {

        /**
         * Returns a target that plays nothing.
         *
         * @return the target
         */
        @NotNull
        @Override
        public SceneTarget target() {
            return SceneTarget.of(this.name, LocalizedText.of(this.name)).build();
        }

        /**
         * Writes one empty file.
         *
         * @param scene the scene
         * @return the file
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final ExportedScene scene) {
            return FileSet.builder().text("empty.txt", "").build();
        }
    }
}
