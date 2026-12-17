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

package de.splatgames.parison.examples.work;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.examples.quest.QuestLog;
import de.splatgames.parison.examples.quest.QuestModule;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.work.ProgressFacet;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the progress examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProgressExamplesTest {

    @Test
    @DisplayName("the facet example builds a language and a plain facet")
    void buildsFacets() {
        assertThat(ProgressExamples.progressFacets()).containsExactly(
                new ProgressFacet(ProgressFacet.Kind.LANGUAGE, "ja", 298, 340),
                new ProgressFacet(ProgressFacet.Kind.PLAIN, "dialogue", 12, 40));
    }

    @Test
    @DisplayName("the declaration example reports the finished quests as one facet")
    void declaresProgress() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            module.id(QuestModule.ID).version("1.0.0").requiresHost("^0.1").displayName("Quests");
            ProgressExamples.declareProgress(module);
        });
        final QuestLog log = new QuestLog(List.of(
                new QuestLog.Quest("Find the lantern", true),
                new QuestLog.Quest("Cross the bridge", false),
                new QuestLog.Quest("Wake the keeper", true)));

        assertThat(ProgressExamples.checkProgress(definition, log)).containsExactly(
                ProgressFacet.of("quests", 2, 3));
    }
}
