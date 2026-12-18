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
package de.splatgames.parison.server.platform.modules.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.content.document.notes.Notes;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Checks over seeded random projects that module code sees exactly the documents its caller may read: the person's
 * documents of a visible module, of the asked type, that the effective access lets the actor read, and nothing else.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CappedDocumentsTest {

    /**
     * The module accesses the random projects draw from.
     */
    private static final List<ModuleAccess> ACCESSES = List.of(ModuleAccess.NONE, ModuleAccess.READ,
            ModuleAccess.CHANGE);

    /**
     * The seeds of the random projects.
     */
    private static final int SEEDS = 300;

    /**
     * A module that is not active on the server.
     */
    private static final ModuleId GONE = ModuleId.of("acme.gone");

    /**
     * The project.
     */
    private static final UUID PROJECT = UUID.fromString("00000000-0000-7000-8000-000000000001");

    @Test
    @DisplayName("module code sees exactly the readable documents of the asked type, sorted, read once")
    void seesExactlyWhatTheActorMayRead() {
        for (int seed = 0; seed < SEEDS; seed++) {
            final Random random = new Random(seed);
            final AgentContentFixtures.Memory memory = new AgentContentFixtures.Memory();
            final AgentContentFixtures.Access access = new AgentContentFixtures.Access();
            final ModuleAccess shelfAccess = ACCESSES.get(random.nextInt(ACCESSES.size()));
            access.module(ShelfModule.ID, shelfAccess).module(GONE, ModuleAccess.CHANGE);
            final boolean enabled = random.nextInt(5) > 0;
            final List<Expected> expected = new ArrayList<>();
            final int count = random.nextInt(9);
            for (int index = 0; index < count; index++) {
                final UUID id = new UUID(seed, index);
                final String module = random.nextInt(6) == 0 ? GONE.value() : ShelfModule.ID.value();
                final String type = random.nextBoolean() ? "notes" : "cards";
                final String name = "doc" + random.nextInt(4);
                final boolean readable = random.nextBoolean();
                final boolean decodes = random.nextInt(8) > 0;
                memory.add(id, module, type, name, decodes ? AgentContentFixtures.content("line " + index) : null);
                if (readable) {
                    access.read(id);
                }
                if (enabled && shelfAccess != ModuleAccess.NONE && readable && decodes
                        && module.equals(ShelfModule.ID.value()) && type.equals("notes")) {
                    expected.add(new Expected(id.toString(), name, "line " + index));
                }
            }
            expected.sort(Comparator.comparing(Expected::name).thenComparing(Expected::id));
            final CappedDocuments documents = new CappedDocuments(PROJECT,
                    enabled ? Set.of(ShelfModule.ID, GONE) : Set.of(GONE), access, AgentContentFixtures.DEFINITIONS,
                    memory, () -> true);

            final List<Optional<ProjectDocument<Notes>>> found = new ArrayList<>();
            for (int index = 0; index <= count; index++) {
                final UUID id = new UUID(seed, index);
                final List<UUID> before = memory.reads();
                found.add(documents.only(ShelfModule.ID).find(ShelfModule.NOTES, DocumentRef.of(id.toString())));
                assertThat(memory.reads().subList(before.size(), memory.reads().size())).as("seed %d", seed)
                        .isSubsetOf(id);
            }
            assertThat(documents.only(GONE).find(ShelfModule.NOTES, DocumentRef.of(new UUID(seed, 0).toString())))
                    .as("seed %d", seed).isEmpty();

            assertThat(memory.listings()).as("seed %d, finds alone list nothing", seed).isZero();
            final List<ProjectDocument<Notes>> seen = documents.only(ShelfModule.ID).documents(ShelfModule.NOTES);

            assertThat(seen).as("seed %d", seed).extracting(ProjectDocument::id)
                    .containsExactlyElementsOf(expected.stream().map(Expected::id).toList());
            assertThat(seen).as("seed %d", seed).extracting(document -> document.content().lines().getFirst())
                    .containsExactlyElementsOf(expected.stream().map(Expected::line).toList());
            assertThat(documents.only(GONE).documents(ShelfModule.NOTES)).as("seed %d", seed).isEmpty();
            assertThat(documents.documents(ShelfModule.NOTES)).as("seed %d", seed).isEqualTo(seen);
            for (int index = 0; index <= count; index++) {
                final DocumentRef ref = DocumentRef.of(new UUID(seed, index).toString());
                assertThat(found.get(index)).as("seed %d, document %d", seed, index)
                        .isEqualTo(seen.stream().filter(note -> note.id().equals(ref.id())).findFirst())
                        .isEqualTo(documents.only(ShelfModule.ID).find(ShelfModule.NOTES, ref));
            }
            documents.documents(ShelfModule.CARDS);
            assertThat(memory.listings()).as("seed %d", seed).isLessThanOrEqualTo(1);
            final int lookups = memory.lookups();
            for (int index = 0; index <= count; index++) {
                documents.only(ShelfModule.ID).find(ShelfModule.NOTES,
                        DocumentRef.of(new UUID(seed, index).toString()));
            }
            if (memory.listings() == 1) {
                assertThat(memory.lookups()).as("seed %d, a find after a listing asks nobody", seed)
                        .isEqualTo(lookups);
            }
            final CappedDocuments alone = new CappedDocuments(PROJECT,
                    enabled ? Set.of(ShelfModule.ID, GONE) : Set.of(GONE), access, AgentContentFixtures.DEFINITIONS,
                    memory, () -> true).only(ShelfModule.ID);
            for (int index = 0; index <= count; index++) {
                final DocumentRef one = DocumentRef.of(new UUID(seed, index).toString());
                assertThat(alone.find(ShelfModule.NOTES, one)).as("seed %d, document %d found alone", seed, index)
                        .isEqualTo(seen.stream().filter(document -> document.id().equals(one.id())).findFirst());
            }
            assertThat(alone.find(ShelfModule.NOTES, DocumentRef.of("no id"))).isEmpty();
        }
    }

    @Test
    @DisplayName("documents refuse to be read after the call ended or from another thread")
    void areBoundToTheirCall() throws InterruptedException {
        final AgentContentFixtures.Memory memory = new AgentContentFixtures.Memory()
                .add(new UUID(0, 1), ShelfModule.ID.value(), "notes", "n", AgentContentFixtures.content("a"));
        final AgentContentFixtures.Access access = new AgentContentFixtures.Access()
                .module(ShelfModule.ID, ModuleAccess.READ).read(new UUID(0, 1));
        final ModuleCall.Lifetime lifetime = new ModuleCall.Lifetime();
        final CappedDocuments documents = new CappedDocuments(PROJECT, Set.of(ShelfModule.ID), access,
                AgentContentFixtures.DEFINITIONS, memory, lifetime::isOpen);
        final AtomicReference<Throwable> elsewhere = new AtomicReference<>();

        assertThat(documents.documents(ShelfModule.NOTES)).hasSize(1);
        final Thread other = Thread.ofPlatform().start(() -> {
            try {
                documents.documents(ShelfModule.NOTES);
            } catch (final RuntimeException exception) {
                elsewhere.set(exception);
            }
        });
        assertThat(other.join(Patience.of(Duration.ofSeconds(10)))).isTrue();
        assertThat(elsewhere.get()).isInstanceOf(IllegalStateException.class);
        assertThat(documents.find(ShelfModule.NOTES, DocumentRef.of("not-a-document"))).isEmpty();
        lifetime.end();
        assertThatThrownBy(() -> documents.find(ShelfModule.NOTES, DocumentRef.of(new UUID(0, 1).toString())))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> documents.documents(ShelfModule.NOTES)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("after the call ended or from another thread");
    }

    @Test
    @DisplayName("parts of a readable document come decoded by kind and layer; others have none")
    void readsCappedParts() {
        final UUID board = new UUID(1, 1);
        final UUID hidden = new UUID(1, 2);
        final UUID notes = new UUID(1, 3);
        final AgentContentFixtures.Memory memory = new AgentContentFixtures.Memory()
                .add(board, "acme.shelf", "boards", "Board", null)
                .add(hidden, "acme.shelf", "boards", "Hidden", null)
                .add(notes, "acme.shelf", "notes", "Notes", AgentContentFixtures.content("a"))
                .part(board, "chunks/ground/0,0", chunk(1, 2))
                .part(board, "chunks/ground/1,0", chunk(3))
                .part(board, "chunks/groundwater/0,0", chunk(9))
                .part(board, "chunks/top/0,0", chunk(7))
                .part(board, "chunks/ground/bad", chunkless())
                .part(hidden, "chunks/ground/0,0", chunk(5));
        final AgentContentFixtures.Access access = new AgentContentFixtures.Access()
                .module(ShelfModule.ID, ModuleAccess.READ).read(board, notes);
        final CappedDocuments documents = new CappedDocuments(PROJECT, Set.of(ShelfModule.ID), access,
                AgentContentFixtures.DEFINITIONS, memory, () -> true).only(ShelfModule.ID);

        assertThat(documents.parts(DocumentRef.of(board.toString()), ShelfModule.CHUNKS, "ground"))
                .containsExactly(Map.entry(PartKey.of("chunks/ground/0,0"), new ShelfModule.Chunk(List.of(1, 2))),
                        Map.entry(PartKey.of("chunks/ground/1,0"), new ShelfModule.Chunk(List.of(3))));
        assertThat(documents.parts(DocumentRef.of(hidden.toString()), ShelfModule.CHUNKS, "ground")).isEmpty();
        assertThat(documents.parts(DocumentRef.of("not-a-document"), ShelfModule.CHUNKS, "ground")).isEmpty();
        assertThat(documents.only(GONE).parts(DocumentRef.of(board.toString()), ShelfModule.CHUNKS, "ground"))
                .isEmpty();
        assertThatThrownBy(() -> documents.parts(DocumentRef.of(notes.toString()), ShelfModule.CHUNKS, "ground"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("is stored whole");
        assertThatThrownBy(() -> documents.parts(DocumentRef.of(board.toString()),
                PartKind.of("rows", ShelfModule.Chunk.class), "ground"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("have no parts of the kind rows");
        assertThatThrownBy(() -> documents.parts(DocumentRef.of(board.toString()), ShelfModule.CHUNKS, "a/b"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("is not one segment");
    }

    /**
     * Encodes a chunk as stored.
     *
     * @param cells the cells
     * @return the stored content
     */
    @NotNull
    private static JsonNode chunk(@NotNull final Integer... cells) {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (final Integer cell : cells) {
            array.add(cell);
        }
        return JsonNodeFactory.instance.objectNode().set("cells", array);
    }

    /**
     * Returns stored content that is no chunk.
     *
     * @return the content
     */
    @NotNull
    private static JsonNode chunkless() {
        return JsonNodeFactory.instance.objectNode().put("cells", "none");
    }

    /**
     * A document a test expects module code to see.
     *
     * @param id   its id
     * @param name its name
     * @param line its first line
     */
    private record Expected(@NotNull String id, @NotNull String name, @NotNull String line) {
    }
}
