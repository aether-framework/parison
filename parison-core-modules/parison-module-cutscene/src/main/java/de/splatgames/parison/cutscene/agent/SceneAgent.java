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

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.tool.ToolIntent;
import org.jetbrains.annotations.NotNull;

/**
 * Declares what the Cutscenes module offers agents: one tool that reads and two that change the steps of a scene.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneAgent {

    /**
     * Not instantiable.
     */
    private SceneAgent() {
    }

    /**
     * Declares the tools.
     *
     * @param module the module's declaration
     */
    public static void declare(@NotNull final ModuleSpec module) {
        module.tool(SceneAgents.SCENES_READ, new ScenesReadTool())
                .title("Read scenes")
                .description("Lists the scenes of the project with their ids, export keys, number of steps and "
                        + "version, or reads one scene by id: its cast, its steps in order with their kinds, lengths "
                        + "and notes, and every problem the check finds in it. The version is what the tools that "
                        + "change a scene ask for.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(SceneAgents.SCENE_STEPS_REMOVE, new RemoveStepsTool())
                .title("Take steps out of a scene")
                .description("Takes steps out of one scene by id. Give the version scenes_read returned: if the scene "
                        + "has changed since, nothing is written and you read it again. A step that another step "
                        + "that stays refers to is not taken out. It writes no text.")
                .intent(ToolIntent.DELETE)
                .documents(CutsceneApi.SCENE);
        module.tool(SceneAgents.SCENE_STEPS_ADD, new AddStepsTool())
                .title("Add steps to a scene")
                .description("Adds up to 50 steps of any kind the scene editor offers, in order, to the scene itself "
                        + "or into an outcome of a step (an answer of a choice, then or else of a condition, inside "
                        + "of a memory), after a step of that place, at its start, or at its end. Give the version "
                        + "scenes_read returned: if the scene has changed since, nothing is written and you read it "
                        + "again. Give each step's fields as a JSON object in data; a step whose fields are not all "
                        + "set is added all the same and the answer names what it still needs. A step may start with "
                        + "or after a step that comes before it in the same place, or the previous one of this call. "
                        + "The answer gives every new step's id and the names of its texts: write the words with "
                        + "document_texts_change. The editor's rules hold: at most 2000 steps, 8 places deep and 8 "
                        + "answers to a choice; if one step breaks a rule, none is added.")
                .intent(ToolIntent.CHANGE)
                .documents(CutsceneApi.SCENE);
        module.tool(SceneAgents.SCENE_STEPS_MOVE, new MoveStepTool())
                .title("Move a step of a scene")
                .description("Moves one step of a scene after another step, or to the start. Give the version "
                        + "scenes_read returned: if the scene has changed since, nothing is written and you read it "
                        + "again. It changes the order only, never a step's words or timing: the step stays in its "
                        + "place, such as an outcome of a step, and a move that would let a step start with or after "
                        + "a step that then comes later is refused.")
                .intent(ToolIntent.CHANGE)
                .documents(CutsceneApi.SCENE);
    }
}
