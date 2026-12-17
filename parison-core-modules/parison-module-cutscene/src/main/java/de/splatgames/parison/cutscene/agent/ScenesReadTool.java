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


package de.splatgames.parison.cutscene.agent;

import de.splatgames.parison.cutscene.agent.SceneAgents.Found;
import de.splatgames.parison.cutscene.agent.SceneAgents.FoundScenes;
import de.splatgames.parison.cutscene.agent.SceneAgents.Line;
import de.splatgames.parison.cutscene.agent.SceneAgents.Listed;
import de.splatgames.parison.cutscene.agent.SceneAgents.Opened;
import de.splatgames.parison.cutscene.agent.SceneAgents.Place;
import de.splatgames.parison.cutscene.agent.SceneAgents.ReadScenes;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.step.StepKinds;
import de.splatgames.parison.cutscene.check.SceneCheck;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Reads the scenes of a project for an agent: the list, or one scene with its steps and the problems the check finds in
 * it. It reads only the scenes the caller may see, and writes nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScenesReadTool implements ToolProvider<ReadScenes, FoundScenes> {

    /**
     * Creates the tool.
     */
    ScenesReadTool() {
        // Nothing to set up.
    }

    /**
     * Lists the scenes or reads one.
     *
     * @param call the call
     * @return the scenes, or the scene with its steps and problems
     * @throws ToolFailure if the scene asked for is not one the caller may see, or the module's step kinds are not
     *                     there
     */
    @NotNull
    @Override
    public ToolResult<FoundScenes> call(@NotNull final ToolCall<ReadScenes> call) throws ToolFailure {
        if (call.input().scene().isEmpty()) {
            final List<Listed> listed = call.documents().documents(CutsceneApi.SCENE).stream()
                    .map(document -> new Listed(document.id(), document.name(), document.content().key(),
                            document.content().steps().size(), SceneVersions.of(document.content()))).toList();
            return ToolResult.of(new FoundScenes(listed, Optional.empty()));
        }
        final String id = call.input().scene().orElseThrow();
        final ProjectDocument<Scene> document = call.find(CutsceneApi.SCENE, DocumentRef.of(id))
                .orElseThrow(() -> new ToolFailure("There is no scene " + id + " you may see; list them with "
                        + "cutscene__scenes_read"));
        final StepKinds kinds = call.services().find(CutsceneApi.KINDS)
                .orElseThrow(() -> new ToolFailure("The Cutscenes module is not on in this project"));
        final List<Found> problems = new ArrayList<>();
        new SceneCheck().check(document, CheckContext.of(call.project(), call.documents(), call.services(),
                Extensions.none(), problem -> problems.add(found(problem))), KnownSteps.of(kinds));
        final Scene scene = document.content();
        return ToolResult.of(new FoundScenes(List.of(), Optional.of(new Opened(document.id(), document.name(),
                SceneVersions.of(scene), scene.cast().stream().map(CastMember::id).toList(),
                scene.steps().stream().map(ScenesReadTool::line).toList(), problems))));
    }

    /**
     * Describes a step.
     *
     * @param step the step
     * @return its line
     */
    @NotNull
    private static Line line(@NotNull final SceneStep step) {
        return new Line(step.id(), step.payload().map(payload -> payload.type().id()).orElse("unknown"),
                step.length().isPresent() ? Optional.of(step.length().getAsInt()) : Optional.empty(), step.note(),
                step.inside().map(inside -> new Place(inside.step(), inside.outcome())), step.start().with(),
                step.start().after());
    }

    /**
     * Describes a problem.
     *
     * @param problem the problem
     * @return what an agent is told
     */
    @NotNull
    private static Found found(@NotNull final Problem problem) {
        return new Found(problem.code(), problem.severity().name().toLowerCase(Locale.ROOT),
                problem.message());
    }
}
