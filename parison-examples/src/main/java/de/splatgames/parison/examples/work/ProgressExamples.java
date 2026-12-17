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

import static de.splatgames.parison.examples.quest.QuestModule.LOG;

import de.splatgames.parison.examples.quest.QuestLog;
import de.splatgames.parison.examples.quest.QuestLogData;
import de.splatgames.parison.examples.quest.QuestModule;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for {@link ProgressFacet} and {@link DocumentSpec#progress(java.util.function.Function)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProgressExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private ProgressExamples() {
    }

    /**
     * Builds the facets of a document with one language and one plain facet.
     *
     * @return the facets
     */
    @NotNull
    public static List<ProgressFacet> progressFacets() {
        // @start region="progressFacets"
        final List<ProgressFacet> facets = List.of(
                ProgressFacet.language("ja", 298, 340),
                ProgressFacet.of("dialogue", 12, 40));
        // @end
        return facets;
    }

    /**
     * Builds a plain facet that counts its items in all five states.
     *
     * @return the facet
     */
    @NotNull
    public static ProgressFacet progressBreakdown() {
        // @start region="progressBreakdown"
        final ProgressFacet dialogue = ProgressFacet.of("dialogue", Map.of(
                ProgressState.DONE, 12,
                ProgressState.IN_PROGRESS, 3,
                ProgressState.ATTENTION, 2,
                ProgressState.PROBLEM, 1,
                ProgressState.MISSING, 22));
        // @end
        return dialogue;
    }

    /**
     * Builds a language facet whose counts come from a breakdown.
     *
     * @return the facet
     */
    @NotNull
    public static ProgressFacet progressBreakdownFacet() {
        // @start region="progressBreakdownFacet"
        final ProgressFacet german = ProgressFacet.language("de", Map.of(
                ProgressState.DONE, 280,
                ProgressState.IN_PROGRESS, 12,
                ProgressState.MISSING, 48));
        // @end
        return german;
    }

    /**
     * Declares the example quest log with one facet that counts its finished quests.
     *
     * @param module the specification to declare into
     */
    public static void declareProgress(@NotNull final ModuleSpec module) {
        // @start region="declareProgress"
        module.document(LOG)
                .data(QuestLogData.CURRENT, new QuestLogData())
                .initial(QuestLog::empty)
                .progress(log -> List.of(ProgressFacet.of("quests", finished(log), log.quests().size())));
        // @end
    }

    /**
     * Returns the progress a module's test checks for a quest log.
     *
     * @param definition the checked definition of a module that declares the quest log with progress
     * @param log        the quest log
     * @return the facets of the quest log
     */
    @NotNull
    public static List<ProgressFacet> checkProgress(@NotNull final ModuleDefinition definition,
                                                    @NotNull final QuestLog log) {
        // @start region="checkProgress"
        final List<ProgressFacet> progress = definition.document(QuestModule.LOG).orElseThrow()
                .progressOf(log);
        // @end
        return progress;
    }

    /**
     * Counts the finished quests of a quest log.
     *
     * @param log the quest log
     * @return the number of finished quests
     */
    static int finished(@NotNull final QuestLog log) {
        return (int) log.quests().stream().filter(QuestLog.Quest::finished).count();
    }
}
