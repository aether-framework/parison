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
package de.splatgames.parison.examples.agent;

import de.splatgames.parison.examples.agent.GlossaryApi.ReviewArguments;
import de.splatgames.parison.examples.agent.GlossaryApi.SetResult;
import de.splatgames.parison.examples.agent.GlossaryApi.SetTerms;
import de.splatgames.parison.examples.maps.MapsModule;
import de.splatgames.parison.examples.maps.SpawnMap;
import de.splatgames.parison.examples.npc.NpcAgent;
import de.splatgames.parison.examples.npc.NpcAgent.NpcSpots;
import de.splatgames.parison.examples.npc.NpcAgent.ReadSpots;
import de.splatgames.parison.examples.npc.NpcModule;
import de.splatgames.parison.examples.parts.Pin;
import de.splatgames.parison.examples.parts.SceneHead;
import de.splatgames.parison.examples.parts.SceneParts;
import de.splatgames.parison.module.api.data.RecordSchemas;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.prompt.PromptCall;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.resource.ResourceUri;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ScopeRun;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.ObjectNode;

/**
 * Examples of the pieces a module author writes for agents: document paths, edits, prompt messages and the test kit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private AgentExamples() {
    }

    /**
     * Builds the path of a translation and reads it back from its text.
     *
     * @return the path read back
     */
    @NotNull
    public static DocumentPath documentPath() {
        // @start region="buildDocumentPath"
        final DocumentPath text = DocumentPath.ROOT.property("entries").element("019a").property("texts")
                .property("ja").property("text");
        final String written = text.toString(); // "/entries/{019a}/texts/ja/text"
        final DocumentPath read = DocumentPath.parse(written); // equal to text
        // @end
        return read;
    }

    /**
     * Adds one edit to a call's edits.
     *
     * @param call     the call
     * @param glossary the glossary to change
     * @return the call's edits
     */
    @NotNull
    public static ToolEdits collect(@NotNull final ToolCall<SetTerms> call, @NotNull final DocumentRef glossary) {
        // @start region="collectToolEdits"
        final ToolEdits edits = call.edits();
        final DocumentPath text = DocumentPath.ROOT.property("terms").element("sword").property("translations")
                .property("ja");
        edits.setText(glossary, text, null, "剣");
        // @end
        return edits;
    }

    /**
     * Renders the messages of a review prompt.
     *
     * @param call the prompt's call
     * @return the messages
     */
    @NotNull
    public static PromptMessages review(@NotNull final PromptCall<ReviewArguments> call) {
        // @start region="renderPromptMessages"
        final PromptMessages messages = PromptMessages.user("Review the terms of the glossary below for consistency.")
                .resource(ResourceUri.document(call.project(), call.input().glossary()));
        // @end
        return messages;
    }

    /**
     * Runs the translation tool on a fixture glossary.
     *
     * @param glossary the fixture glossary, with the id {@code g1}
     * @return what the tool returned
     */
    @NotNull
    public static ToolRunResult<SetResult> runTool(@NotNull final Glossary glossary) {
        // @start region="testTool"
        final ToolRunResult<SetResult> result = ModuleTester.of(GlossaryModule.class)
                .tool(GlossaryApi.TERMS_CHANGE)
                .documents(new ProjectDocument<>(GlossaryModule.GLOSSARY, "g1", "Weapons", glossary))
                .call(new SetTerms("g1", List.of(new SetTerms.Item("sword", "ja", Optional.empty(), "剣"))));
        // @end
        return result;
    }

    /**
     * Checks the glossary's scope resolver on a fixture.
     *
     * @param glossary the fixture glossary
     * @return the languages a translation touches
     */
    @NotNull
    public static ScopeTouch checkScopes(@NotNull final Glossary glossary) {
        // @start region="testScopes"
        final ScopeRun<Glossary> scopes = ModuleTester.of(GlossaryModule.class).scopes(GlossaryModule.GLOSSARY);
        final ScopeTouch touch = scopes.resolve(
                new ScopeTarget.Leaf(DocumentPath.parse("/terms/{sword}/translations/ja")));
        scopes.assertEveryLeafResolved(glossary, path -> !path.toString().contains("/translations"));
        // @end
        return touch;
    }

    /**
     * Derives the JSON Schema of the read tool's input.
     *
     * @return the schema
     */
    @NotNull
    public static ObjectNode schema() {
        // @start region="deriveRecordSchema"
        final ObjectNode schema = RecordSchemas.derive(GlossaryApi.FindTerms.class);
        // {"$schema": "https://json-schema.org/draft/2020-12/schema", "type": "object",
        //  "properties": {"text": {"type": "string", "description": "Text the term ...", "examples": ["sword"]},
        //                 "limit": {"type": "integer", "minimum": 1, "maximum": 200, ...}},
        //  "required": ["text", "limit"]}
        // @end
        return schema;
    }

    /**
     * Reads the chunks of one grid layer of a scene.
     *
     * @param call the call of a tool of a scene module
     * @param map  the scene
     * @return the chunks by key
     */
    @NotNull
    public static SortedMap<PartKey, GridChunk> readParts(@NotNull final ToolCall<?> call,
                                                          @NotNull final DocumentRef map) {
        // @start region="readParts"
        final SortedMap<PartKey, GridChunk> chunks = call.parts(map, SceneParts.TILES, "ground");
        // @end
        return chunks;
    }

    /**
     * Reads the head of a scene without any of its parts.
     *
     * @param call the call of a tool of a scene module
     * @param map  the scene
     * @return the head, empty if the caller may not read the scene
     */
    @NotNull
    public static Optional<SceneHead> readHead(@NotNull final ToolCall<?> call, @NotNull final DocumentRef map) {
        // @start region="readHead"
        final Optional<SceneHead> head = call.head(map, SceneHead.class);
        // @end
        return head;
    }

    /**
     * Runs the characters module's tool on a map of the map editor it depends on.
     *
     * @param harbor the fixture map, with the id {@code m1}
     * @return what the tool returned
     */
    @NotNull
    public static ToolRunResult<NpcSpots> runReadingTool(@NotNull final SpawnMap harbor) {
        // @start region="testReading"
        final ToolRunResult<NpcSpots> result = ModuleTester.of(NpcModule.class)
                .reading(MapsModule.class)
                .tool(NpcAgent.SPOTS_READ)
                .documents(new ProjectDocument<>(MapsModule.MAP, "m1", "Harbor", harbor))
                .call(new ReadSpots("m1"));
        // @end
        return result;
    }

    /**
     * Reads one tile of a scene.
     *
     * @param call the call of a tool of a scene module
     * @param map  the scene
     * @return the tile at 3, 4
     */
    public static int readGrid(@NotNull final ToolCall<?> call, @NotNull final DocumentRef map) {
        // @start region="readGrid"
        final Grid ground = call.grid(map, SceneParts.TILES, "ground");
        final int tile = ground.get(3, 4);
        // @end
        return tile;
    }

    /**
     * Reads the markers of a scene.
     *
     * @param call the call of a tool of a scene module
     * @param map  the scene
     * @return the markers
     */
    @NotNull
    public static ObjectSet<Pin> readObjects(@NotNull final ToolCall<?> call, @NotNull final DocumentRef map) {
        // @start region="readObjects"
        final ObjectSet<Pin> pins = call.objects(map, SceneParts.PINS, "markers");
        // @end
        return pins;
    }

    /**
     * Lists the values the write guard checks when a glossary changes.
     *
     * @param before the glossary before the write
     * @param after  the glossary after it
     * @return the changed leaves
     */
    @NotNull
    public static List<DocumentPath> changedLeaves(@NotNull final Glossary before, @NotNull final Glossary after) {
        // @start region="changedLeaves"
        final List<DocumentPath> changed = ModuleTester.of(GlossaryModule.class).scopes(GlossaryModule.GLOSSARY)
                .changedLeaves(before, after);
        // @end
        return changed;
    }

    /**
     * Runs the change tool for a translator who may change only Japanese, with a German change, and returns what the
     * server's write guard refuses for them.
     *
     * @param glossary the fixture glossary, with a German text {@code Schwert} for the term {@code sword}
     * @return the refused values
     */
    @NotNull
    public static List<DocumentPath> narrowedRun(@NotNull final Glossary glossary) {
        // @start region="testNarrowedCaller"
        final List<DocumentPath> refused = ModuleTester.of(GlossaryModule.class)
                .tool(GlossaryApi.TERMS_CHANGE)
                .narrowedTo(GlossaryApi.LANGUAGE, "ja")
                .documents(new ProjectDocument<>(GlossaryModule.GLOSSARY, "g1", "Weapons", glossary))
                .call(new SetTerms("g1", List.of(new SetTerms.Item("sword", "de", Optional.of("Schwert"), "Degen"))))
                .applied()
                .outOfScope();
        // @end
        return refused;
    }

    /**
     * Reads the glossary after the host applied a test run's edits.
     *
     * @param result the test run
     * @return the glossary as the host would store it
     */
    @NotNull
    public static Glossary applied(@NotNull final ToolRunResult<?> result) {
        // @start region="testAppliedEdits"
        final Glossary after = result.applied().assertStored().document(GlossaryModule.GLOSSARY, "g1");
        // @end
        return after;
    }
}
