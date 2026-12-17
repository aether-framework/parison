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

package de.splatgames.parison.story.reading;

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Mention;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.ProjectCheck;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.reading.Finding;
import de.splatgames.parison.story.api.reading.FindingKind;
import de.splatgames.parison.story.api.reading.Reading;
import de.splatgames.parison.story.api.reading.Surroundings;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Shows in the project's problems list what is broken inside a point itself: a part or a thread it names that has been
 * removed from the story.
 *
 * <p>Everything else a {@link Reading} finds depends on which documents its reader may see, while a check runs once
 * for the whole project. Those findings are therefore left to the Story module's own places, which read the story for
 * the person who looks. A reader who may not see the story's document does not see these problems either, as if there
 * were no story.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StoryChecks implements ProjectCheck {

    /**
     * What is broken inside a point, whoever looks.
     */
    @NotNull
    @Unmodifiable
    private static final Set<FindingKind> BROKEN = Set.of(FindingKind.SLOT_GONE, FindingKind.THREAD_GONE);

    /**
     * Creates the check.
     */
    public StoryChecks() {
        // Stateless.
    }

    /**
     * Reads the story and its points and reports the parts and threads that are gone.
     *
     * @param context the check's context
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @Override
    public void check(@NotNull final CheckContext context) {
        Objects.requireNonNull(context, "context");
        final Reading reading = Reading.of(context.documents().documents(StoryApi.STORY).stream().findFirst()
                .orElse(null), context.documents().documents(StoryApi.POINT), List.of(), Surroundings.none());
        reading.story().ifPresent(story -> reading.findings().stream()
                .filter(finding -> BROKEN.contains(finding.kind()))
                .forEach(finding -> context.report(problem(finding, story))));
    }

    /**
     * Turns a finding into an entry of the problems list.
     *
     * @param finding the finding
     * @param story   the story's document
     * @return the problem, withheld from those who may not see the story's document; its only name is the one of the
     *         point it lies in
     */
    @NotNull
    private static Problem problem(@NotNull final Finding finding, @NotNull final DocumentRef story) {
        Problem problem = Problem.info(finding.kind().code(), finding.place(), finding.kind().words().text())
                .translated(finding.kind().words().translations());
        for (final Mention name : finding.names()) {
            problem = problem.mentioning(Mention.withheld(name.key(), story, name.text()));
        }
        return problem;
    }
}
