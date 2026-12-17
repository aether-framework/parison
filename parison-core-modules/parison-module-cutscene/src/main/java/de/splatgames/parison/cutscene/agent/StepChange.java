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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.cutscene.agent.SceneAgents.ChangedScene;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * The part every tool that changes the steps of a scene shares: it finds the scene among those the caller may change,
 * refuses a version other than the one read, lets the tool compute the new steps and writes them as one change whose
 * base is the steps as read, so the host refuses the write too if the scene changed in the meantime.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StepChange {

    /**
     * Where the steps are in a scene's document.
     */
    @NotNull
    private static final DocumentPath STEPS = DocumentPath.ROOT.property("steps");

    /**
     * Not instantiable.
     */
    private StepChange() {
    }

    /**
     * Changes the steps of a scene.
     *
     * @param call    the call
     * @param scene   the id of the scene
     * @param version the version the agent read
     * @param change  computes the new steps from the steps as they are; throws when the change cannot be made
     * @param <I>     the input of the tool
     * @return the version and the number of steps once the change is stored; a change the host keeps as a suggestion
     *         leaves the scene at the version read
     * @throws ToolFailure if there is no such scene the caller may change, the version is not the scene's, or the
     *                     change cannot be made; nothing was written
     */
    @NotNull
    static <I extends Record> ToolResult<ChangedScene> apply(@NotNull final ToolCall<I> call,
                                                             @NotNull final String scene,
                                                             @NotNull final String version,
                                                             @NotNull final Change change) throws ToolFailure {
        return apply(call, scene, version, change, ChangedScene::new);
    }

    /**
     * Changes the steps of a scene and answers with what the tool makes of the result.
     *
     * @param call    the call
     * @param scene   the id of the scene
     * @param version the version the agent read
     * @param change  computes the new steps from the steps as they are; throws when the change cannot be made
     * @param answer  makes the tool's answer from the new version and the number of steps
     * @param <I>     the input of the tool
     * @param <O>     the output of the tool
     * @return the answer; a change the host keeps as a suggestion leaves the scene at the version read
     * @throws ToolFailure if there is no such scene the caller may change, the version is not the scene's, or the
     *                     change cannot be made; nothing was written
     */
    @NotNull
    static <I extends Record, O extends Record> ToolResult<O> apply(@NotNull final ToolCall<I> call,
                                                                    @NotNull final String scene,
                                                                    @NotNull final String version,
                                                                    @NotNull final Change change,
                                                                    @NotNull final Answer<O> answer)
            throws ToolFailure {
        final ProjectDocument<Scene> document = call.find(CutsceneApi.SCENE, DocumentRef.of(scene))
                .orElseThrow(() -> new ToolFailure("Nothing was written: there is no scene " + scene
                        + " you may change; list them with cutscene__scenes_read"));
        final String now = SceneVersions.of(document.content());
        if (!now.equals(version)) {
            throw new ToolFailure("Nothing was written: the scene changed since you read it (you hold version "
                    + version + ", it is version " + now + "). Read it again with cutscene__scenes_read and repeat "
                    + "the change.");
        }
        final List<SceneStep> before = document.content().steps();
        final List<SceneStep> after = List.copyOf(change.steps(before));
        final Scene changed = document.content().toBuilder().steps(after).build();
        // A scene without steps before and after stores nothing either way: there is nothing to write.
        if (!before.isEmpty() || !after.isEmpty()) {
            call.edits().set(DocumentRef.of(scene), STEPS, encode(before), encode(after));
        }
        return ToolResult.of(answer.of(SceneVersions.of(changed), after.size()), call.edits());
    }

    /**
     * Writes steps as data, in the form the scene stores them: a scene without steps stores no steps at all, so the
     * edit's base matches what is stored and taking out the last step removes the value.
     *
     * @param steps the steps
     * @return an array, or {@code null} if there are no steps
     */
    @Nullable
    private static ArrayNode encode(@NotNull final List<SceneStep> steps) {
        if (steps.isEmpty()) {
            return null;
        }
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        final Codec<SceneStep> codec = SceneStep.CODEC;
        steps.forEach(step -> array.add(SceneVersions.encode(codec, step)));
        return array;
    }

    /**
     * Computes the steps a change leaves.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Change {

        /**
         * Returns the steps after the change.
         *
         * @param before the steps now
         * @return the steps after
         * @throws ToolFailure if the change cannot be made
         */
        @NotNull
        List<SceneStep> steps(@NotNull final List<SceneStep> before) throws ToolFailure;
    }

    /**
     * Makes the answer of a tool once its change is computed.
     *
     * @param <O> the output of the tool
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Answer<O extends Record> {

        /**
         * Returns the answer.
         *
         * @param version the version of the scene once the change is stored
         * @param steps   how many steps the scene has then
         * @return the answer
         */
        @NotNull
        O of(@NotNull final String version, final int steps);
    }
}
