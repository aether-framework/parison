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
package de.splatgames.parison.server.platform.modules.agent.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.prompt.PromptMessage;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceUri;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.platform.modules.agent.AgentContentFixtures;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ShelfModule;
import de.splatgames.parison.server.testing.AgentFixtures;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Checks over seeded random projects and rights that module prompts and resources leak nothing: no listed resource,
 * read, rendered prompt or completion shows a document the actor may not read, and asking for such a document gives
 * exactly the answer a document that does not exist gives.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleContentCapTest {

    /**
     * The module accesses the random projects draw from.
     */
    private static final List<ModuleAccess> ACCESSES = List.of(ModuleAccess.NONE, ModuleAccess.READ,
            ModuleAccess.CHANGE);

    /**
     * The seeds of the random projects.
     */
    private static final int SEEDS = 200;

    /**
     * The project.
     */
    private static final UUID PROJECT = UUID.fromString("00000000-0000-7000-8000-000000000005");

    /**
     * Who asks.
     */
    private static final Actor ACTOR = AgentFixtures.actor(AgentFixtures.person("aiko"), AgentFixtures.agent("Claude"));

    @Test
    @DisplayName("prompts and resources show only readable documents, and a hidden one answers as a missing one")
    void leaksNothing() throws ToolFailure {
        for (int seed = 0; seed < SEEDS; seed++) {
            final Random random = new Random(seed);
            final AgentContentFixtures.Memory memory = new AgentContentFixtures.Memory();
            final AgentContentFixtures.Access access = new AgentContentFixtures.Access();
            final ModuleAccess moduleAccess = ACCESSES.get(random.nextInt(ACCESSES.size()));
            access.module(ShelfModule.ID, moduleAccess);
            final List<UUID> all = new ArrayList<>();
            final Set<UUID> readable = new LinkedHashSet<>();
            final int count = 1 + random.nextInt(6);
            for (int index = 0; index < count; index++) {
                final UUID id = new UUID(seed, index);
                all.add(id);
                memory.add(id, "acme.shelf", random.nextInt(4) == 0 ? "cards" : "notes", "doc" + index,
                        AgentContentFixtures.content("secret " + seed + "/" + index));
                if (random.nextBoolean()) {
                    access.read(id);
                    if (moduleAccess != ModuleAccess.NONE) {
                        readable.add(id);
                    }
                }
            }
            final AgentContentFixtures.Calls calls = new AgentContentFixtures.Calls(PROJECT, Set.of(ShelfModule.ID),
                    memory);
            final ModuleResources resources = new ModuleResources(AgentContentFixtures.DEFINITIONS, calls);
            final ModulePrompts prompts = new ModulePrompts(AgentContentFixtures.DEFINITIONS, calls);
            final String absent = new UUID(seed, 99).toString();

            final Set<String> listedIds = new LinkedHashSet<>();
            for (final ResourceEntry entry : resources.list(access, ACTOR, PROJECT)) {
                listedIds.add(entry.name());
            }
            for (final UUID id : all) {
                final boolean visible = readable.contains(id) && memoryType(memory, id).equals("notes");
                final ResourceUri uri = ShelfModule.TEXT.uri(PROJECT.toString(), Map.of("notes", id.toString()));
                if (visible) {
                    assertThat(resources.read(access, ACTOR, uri).text()).as("seed %d", seed)
                            .isEqualTo("secret " + seed + "/" + all.indexOf(id));
                    assertThat(prompts.render(access, ACTOR, PROJECT, "acme.shelf.review", Map.of("notes",
                            id.toString())).messages()).as("seed %d", seed).extracting(PromptMessage::text)
                            .anySatisfy(text -> assertThat(text).contains("secret"));
                } else {
                    assertThat(failure(() -> resources.read(access, ACTOR, uri))).as("seed %d", seed)
                            .isEqualTo(failure(() -> resources.read(access, ACTOR, ShelfModule.TEXT.uri(
                                    PROJECT.toString(), Map.of("notes", absent))))
                                    .replace(absent, id.toString()));
                    if (moduleAccess != ModuleAccess.NONE) {
                        assertThat(failure(() -> prompts.render(access, ACTOR, PROJECT, "acme.shelf.review",
                                Map.of("notes", id.toString())))).as("seed %d", seed)
                                .isEqualTo("There are no notes with the id " + id);
                    }
                }
            }
            assertThat(listedIds).as("seed %d", seed).allSatisfy(name -> assertThat(name.equals("Own")
                    || readable.stream().anyMatch(id -> name.equals("doc" + all.indexOf(id)))).isTrue());
            if (moduleAccess != ModuleAccess.NONE) {
                assertThat(prompts.complete(access, ACTOR, PROJECT, "acme.shelf.review", "notes", ""))
                        .as("seed %d", seed).allSatisfy(id -> assertThat(readable).contains(UUID.fromString(id)));
            } else {
                assertThatThrownBy(() -> prompts.complete(access, ACTOR, PROJECT, "acme.shelf.review", "notes", ""))
                        .isInstanceOf(IllegalArgumentException.class);
            }
            assertThat(calls.opened()).as("seed %d", seed).noneMatch(ModuleCall::isOpen);
        }
    }

    @Test
    @DisplayName("parts reach prompts and resources only for readable boards, also boards too large to read whole")
    void partsLeakNothing() throws ToolFailure {
        for (int seed = 0; seed < SEEDS; seed++) {
            final Random random = new Random(seed);
            final AgentContentFixtures.Memory memory = new AgentContentFixtures.Memory();
            final AgentContentFixtures.Access access = new AgentContentFixtures.Access()
                    .module(ShelfModule.ID, ModuleAccess.READ);
            final List<UUID> boards = new ArrayList<>();
            final Set<UUID> readable = new LinkedHashSet<>();
            final int count = 1 + random.nextInt(5);
            for (int index = 0; index < count; index++) {
                final UUID id = new UUID(seed, 100 + index);
                boards.add(id);
                memory.add(id, "acme.shelf", "boards", "board" + index,
                        random.nextBoolean() ? null : AgentContentFixtures.content());
                final int chunks = random.nextInt(4);
                for (int chunk = 0; chunk < chunks; chunk++) {
                    memory.part(id, "chunks/ground/" + chunk + ",0", chunk(seed, index, chunk));
                }
                memory.part(id, "chunks/top/0,0", chunk(seed, index, 99));
                if (random.nextBoolean()) {
                    access.read(id);
                    readable.add(id);
                }
            }
            final AgentContentFixtures.Calls calls = new AgentContentFixtures.Calls(PROJECT, Set.of(ShelfModule.ID),
                    memory);
            final ModuleResources resources = new ModuleResources(AgentContentFixtures.DEFINITIONS, calls);
            final ModulePrompts prompts = new ModulePrompts(AgentContentFixtures.DEFINITIONS, calls);
            final String absent = new UUID(seed, 999).toString();

            final List<ResourceUri> listed = resources.list(access, ACTOR, PROJECT).stream().map(ResourceEntry::uri)
                    .filter(uri -> uri.modulePath().orElse("").startsWith("boards/")).toList();
            assertThat(listed).as("seed %d", seed).containsExactlyInAnyOrderElementsOf(readable.stream()
                    .map(id -> layer(id.toString())).toList());
            for (final UUID id : boards) {
                final int index = boards.indexOf(id);
                if (readable.contains(id)) {
                    final String text = resources.read(access, ACTOR, layer(id.toString())).text();
                    final String pattern = "chunks/ground/\\d+,0=\\[" + seed + ", " + index + ", \\d+]";
                    assertThat(text.lines()).as("seed %d", seed).allMatch(line -> line.matches(pattern));
                    assertThat(prompts.render(access, ACTOR, PROJECT, "acme.shelf.count", Map.of("notes",
                            id.toString())).messages().getFirst().text()).as("seed %d", seed)
                            .startsWith("board" + index + " has ");
                } else {
                    assertThat(resources.read(access, ACTOR, ShelfModule.RAW.uri(PROJECT.toString(),
                            Map.of("board", id.toString()))).text()).as("seed %d", seed).isEqualTo("[]");
                    assertThat(failure(() -> resources.read(access, ACTOR, layer(id.toString())))).as("seed %d", seed)
                            .isEqualTo(failure(() -> resources.read(access, ACTOR, layer(absent)))
                                    .replace(absent, id.toString()));
                    assertThat(failure(() -> prompts.render(access, ACTOR, PROJECT, "acme.shelf.count",
                            Map.of("notes", id.toString())))).as("seed %d", seed)
                            .isEqualTo("There is no board " + id);
                }
            }
            assertThat(calls.opened()).as("seed %d", seed).noneMatch(ModuleCall::isOpen);
        }
    }

    /**
     * Returns the ground layer address of a board.
     *
     * @param board the board's id
     * @return the address
     */
    @NotNull
    private static ResourceUri layer(@NotNull final String board) {
        return ShelfModule.LAYER.uri(PROJECT.toString(), Map.of("board", board, "layer", "ground"));
    }

    /**
     * Encodes a chunk whose cells name the seed, the board and the chunk.
     *
     * @param seed  the seed
     * @param board the board's index
     * @param chunk the chunk's index
     * @return the stored content
     */
    @NotNull
    private static JsonNode chunk(final int seed, final int board, final int chunk) {
        final ArrayNode cells = JsonNodeFactory.instance.arrayNode().add(seed).add(board).add(chunk);
        return JsonNodeFactory.instance.objectNode().set("cells", cells);
    }

    /**
     * Returns the type of a document held in memory.
     *
     * @param memory the documents
     * @param id     the document
     * @return the type's name
     */
    @NotNull
    private static String memoryType(@NotNull final AgentContentFixtures.Memory memory, @NotNull final UUID id) {
        return memory.list().stream().filter(stored -> stored.id().equals(id)).findFirst().orElseThrow().typeName();
    }

    /**
     * Runs a read that must fail with a tool failure and returns its message.
     *
     * @param read the read
     * @return the failure's message
     */
    @NotNull
    private static String failure(@NotNull final Read read) {
        try {
            read.run();
        } catch (final ToolFailure failure) {
            return failure.getMessage();
        }
        throw new AssertionError("The read succeeded, but the document is hidden");
    }

    /**
     * A read that may fail with a tool failure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Read {

        /**
         * Runs the read.
         *
         * @throws ToolFailure if there is nothing to read
         */
        void run() throws ToolFailure;
    }
}
