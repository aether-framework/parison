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

package de.splatgames.parison.server.platform.mcp.core.problem;

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.content.problem.dto.ProblemViews;
import de.splatgames.parison.server.content.problem.service.ProblemService;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The core tool {@code problems_read}: what is wrong in the documents of a project, or of one document, as the agent
 * sees them - the problems the checks of modules found and the references whose target is missing.
 *
 * <p>The agent's sight is its person's, narrowed by its grant: a problem lying in a document the agent cannot see is
 * left out, and a reference to such a document reads like a reference to a missing one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ProblemsReadTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "problems_read";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Read the problems of a project",
            "Lists what is wrong in the documents of a project, or of one document: problems the checks of modules "
                    + "found, and references whose target is missing (missing-target) or whose element its document no "
                    + "longer holds (missing-element). checking is true while a check has not yet seen the latest "
                    + "stored documents; read again shortly for the settled list.",
            Schemas.object().project()
                    .string("document", "The id of one document, as documents_read lists it, to read only its "
                            + "problems.", false, 64)
                    .build(), null, ToolIntent.READ, true, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Answers the problems.
     */
    @NotNull
    private final ProblemService problems;

    /**
     * Creates the tool.
     *
     * @param context  what every core tool needs
     * @param problems answers the problems
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProblemsReadTool(@NotNull final CoreContext context, @NotNull final ProblemService problems) {
        this.context = Objects.requireNonNull(context, "context");
        this.problems = Objects.requireNonNull(problems, "problems");
    }

    /**
     * Returns the tool as agents see it.
     *
     * @return the tool
     */
    @NotNull
    @Override
    public RegisteredTool registered() {
        return this.tool;
    }

    /**
     * Lists the problems the agent sees.
     *
     * @param call the call
     * @return the problems, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final Optional<ProjectReach> project = this.context.project(call);
        if (project.isEmpty()) {
            return this.context.noProject(call);
        }
        final String named = CoreContext.text(call, "document");
        UUID document = null;
        if (named != null) {
            final Optional<UUID> id = CoreContext.id(call, "document");
            if (id.isEmpty() || this.context.readable(project.get(), id.get()).isEmpty()) {
                return CoreContext.noDocument(named);
            }
            document = id.get();
        }
        final UUID only = document;
        final Optional<ProblemViews.Listing> listing = ActingAs.call(call.actor(), () -> this.problems.list(
                project.get().projectId(), project.get().access(), only));
        if (listing.isEmpty()) {
            return CoreContext.noDocument(Objects.requireNonNull(named));
        }
        final JsonNode answer = this.context.json().valueToTree(listing.get());
        return this.context.answer(answer);
    }
}
