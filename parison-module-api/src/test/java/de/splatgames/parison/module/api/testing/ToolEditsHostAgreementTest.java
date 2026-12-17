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

package de.splatgames.parison.module.api.testing;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.Plot;
import de.splatgames.parison.module.api.fixture.Seeds;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import de.splatgames.parison.module.api.tool.internal.EditApplier;
import de.splatgames.parison.module.api.tool.internal.JsonEditApplier;
import de.splatgames.parison.module.api.tool.internal.ModuleEditContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks for random calls that {@link ToolRunResult#applied()} is what the host stores: the host's applier with the
 * host's context, all or nothing, and that every stored document is in the canonical form its codec writes, so the
 * documents a test sees are the documents the server keeps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ToolEditsHostAgreementTest {

    /**
     * The calls per seed.
     */
    private static final int CALLS = 150;

    /**
     * The node factory.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The tool that replays the edits a test sets.
     */
    static final ToolRef<Replay, Replayed> REPLAY = ToolRef.of(ModuleTesterAppliedTest.ID, "replay", 1, Replay.class,
            Replayed.class);

    /**
     * The edits the replaying tool returns, set by the test before each call.
     */
    private static final ThreadLocal<List<Edit>> EDITS = ThreadLocal.withInitial(List::of);

    /**
     * The object ids the generator uses.
     */
    @NotNull
    private static final String[] IDS = {"019a0000-0000-7000-8000-000000000001", "019a0000-0000-7000-8000-000000000002",
        "019a0000-0000-7000-8000-000000000003"};

    /**
     * The input of the replaying tool.
     *
     * @param note a label, unused
     */
    public record Replay(@ToolField("A label") String note) {
    }

    /**
     * The output of the replaying tool.
     *
     * @param edits how many edits it returned
     */
    public record Replayed(@ToolField("How many edits") int edits) {
    }

    /**
     * A module with notes, plots and the replaying tool.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ReplayModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public ReplayModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ModuleTesterAppliedTest.ID).version("1.0.0").requiresHost("^0.1").displayName("Replay");
            module.document(ModuleTesterAppliedTest.NOTES).data(new DataVersion(1),
                    TestBootstraps.schemas(ModuleTesterAppliedTest.NOTES.typeReference(), 1)).initial(Notes::empty);
            module.document(ModuleTesterAppliedTest.PLOT).data(new DataVersion(1),
                            TestBootstraps.schemas(ModuleTesterAppliedTest.PLOT.typeReference(), 1))
                    .initial(() -> new Plot(new Plot.Head(64, 48), new Grid(), new ObjectSet<>()))
                    .parts(Plot.PARTS);
            module.tool(REPLAY, ToolEditsHostAgreementTest::replay).title("Replay").description("Replays edits.")
                    .intent(ToolIntent.DELETE);
        }
    }

    /**
     * Returns the edits the test set, through the tool's own edit builder.
     *
     * @param call the call
     * @return the number of edits
     */
    @NotNull
    static ToolResult<Replayed> replay(@NotNull final ToolCall<Replay> call) {
        final ToolEdits edits = call.edits();
        for (final Edit edit : EDITS.get()) {
            switch (edit) {
                case final Edit.PathEdit path -> edits.set(path.document(), path.path(), path.base(), path.value());
                case final Edit.CellEdit cell -> edits.cells(cell.document(), Plot.TILES, cell.layer())
                        .paint(cell.x(), cell.y(), cell.base(), cell.value());
                case final Edit.ObjectEdit object -> {
                    final var objects = edits.objects(object.document(), Plot.SPOTS, object.layer());
                    switch (object.action()) {
                        case CREATE -> objects.create(object.id(), (ObjectNode) object.content());
                        case UPDATE -> objects.update(object.id(), (ObjectNode) object.content(),
                                (ObjectNode) object.base());
                        case MOVE -> objects.move(object.id(), object.content().get("x").doubleValue(),
                                object.content().get("y").doubleValue(), (ObjectNode) object.base());
                        case DELETE -> objects.delete(object.id(), (ObjectNode) object.base());
                    }
                }
                case final Edit.DocumentEdit document -> {
                    switch (document.action()) {
                        case CREATE -> edits.createDocument(document.type(), document.folder(), document.name(),
                                document.content());
                        case CREATE_ONCE -> edits.createDocumentOnce(document.document(), document.type(),
                                document.folder(), document.name(), document.content());
                        case DELETE -> edits.deleteDocument(document.document(), document.version());
                        case RENAME -> edits.renameDocument(document.document(), document.version(), document.name());
                        case MOVE -> edits.moveDocument(document.document(), document.version(), document.folder());
                    }
                }
            }
        }
        return ToolResult.of(new Replayed(EDITS.get().size()), edits);
    }

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 5L, 50_505L, 8_191L, 271_828L, 3_141_592L, 99L, 12_345L, 6_700_417L);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the test kit's applied documents are what the host stores, in canonical form")
    void testKitAgreesWithTheHost(final long seed) {
        final Random random = new Random(seed);
        final ModuleTester tester = ModuleTester.of(ReplayModule.class);
        final ModuleDefinition module = tester.definition();
        int stored = 0;
        int refused = 0;
        for (int index = 0; index < CALLS; index++) {
            final List<ProjectDocument<?>> fixtures = fixtures(random);
            final List<Edit> edits = new ArrayList<>();
            final int count = 1 + random.nextInt(5);
            for (int edit = 0; edit < count; edit++) {
                edits.add(randomEdit(random));
            }
            EDITS.set(edits);
            final AppliedEdits applied;
            try {
                applied = tester.tool(REPLAY).documents(fixtures.toArray(ProjectDocument<?>[]::new))
                        .call(new Replay("x")).applied();
            } finally {
                EDITS.remove();
            }
            final String where = "seed " + seed + ", call " + index + ", " + edits;

            final Map<DocumentRef, JsonNode> encoded = new LinkedHashMap<>();
            final Map<DocumentRef, DocumentType<?>> types = new HashMap<>();
            for (final ProjectDocument<?> fixture : fixtures) {
                encoded.put(DocumentRef.of(fixture.id()), encode(module, fixture));
                types.put(DocumentRef.of(fixture.id()), fixture.type());
            }
            final EditApplier.Applied host = new JsonEditApplier(ModuleEditContext.of(module, types::get))
                    .apply(encoded, edits);
            final List<Edit> hostRefused = host.outcomes().stream()
                    .filter(outcome -> outcome.kind() == EditApplier.Kind.REFUSED)
                    .map(EditApplier.Outcome::edit)
                    .toList();
            assertThat(applied.refused()).as(where).isEqualTo(hostRefused);
            final Map<DocumentRef, JsonNode> kept = hostRefused.isEmpty() ? host.documents() : encoded;
            for (final Map.Entry<DocumentRef, JsonNode> document : kept.entrySet()) {
                assertThat(applied.json(document.getKey())).as(where).isEqualTo(document.getValue());
                final DocumentType<?> type = types.containsKey(document.getKey()) ? types.get(document.getKey())
                        : ModuleTesterAppliedTest.NOTES;
                assertThat(canonical(module, type, document.getValue())).as("canonical, %s", where)
                        .isEqualTo(document.getValue());
            }
            if (hostRefused.isEmpty()) {
                stored++;
            } else {
                refused++;
            }
        }
        assertThat(stored).as("seed %d: stored calls", seed).isPositive();
        assertThat(refused).as("seed %d: refused calls", seed).isPositive();
    }

    /**
     * Encodes a fixture with its type's codec.
     *
     * @param <T>     the content type
     * @param module  the module
     * @param fixture the fixture
     * @return the JSON
     */
    @NotNull
    private static <T> JsonNode encode(@NotNull final ModuleDefinition module,
                                       @NotNull final ProjectDocument<T> fixture) {
        return module.document(fixture.type()).orElseThrow().codec()
                .encodeStart(JsonNodeOps.INSTANCE, fixture.content()).getOrThrow(AssertionError::new);
    }

    /**
     * Decodes and encodes a document again with its type's codec.
     *
     * @param <T>    the content type
     * @param module the module
     * @param type   the document type
     * @param json   the stored JSON
     * @return the JSON the codec writes for it
     */
    @NotNull
    private static <T> JsonNode canonical(@NotNull final ModuleDefinition module, @NotNull final DocumentType<T> type,
                                          @NotNull final JsonNode json) {
        final DocumentDefinition<T> definition = module.document(type).orElseThrow();
        final Codec<T> codec = definition.codec();
        return codec.encodeStart(JsonNodeOps.INSTANCE, codec.parse(JsonNodeOps.INSTANCE, json)
                .getOrThrow(AssertionError::new)).getOrThrow(AssertionError::new);
    }

    /**
     * Generates fixtures: notes and a plot with random content.
     *
     * @param random the source of chance
     * @return the fixtures
     */
    @NotNull
    private static List<ProjectDocument<?>> fixtures(@NotNull final Random random) {
        final List<String> lines = new ArrayList<>();
        for (int index = random.nextInt(3); index > 0; index--) {
            lines.add("l" + random.nextInt(3));
        }
        final Grid ground = new Grid();
        ground.set(random.nextInt(4), random.nextInt(4), 1 + random.nextInt(3));
        final ObjectSet<Plot.Spot> spots = new ObjectSet<>();
        if (random.nextBoolean()) {
            spots.put(IDS[0], new Plot.Spot("Well", random.nextInt(3) * 600.0, 2.0));
        }
        return List.of(new ProjectDocument<>(ModuleTesterAppliedTest.NOTES, "n1", "Notes", new Notes(lines)),
                new ProjectDocument<>(ModuleTesterAppliedTest.PLOT, "p1", "Plot",
                        new Plot(new Plot.Head(64, 48), ground, spots)));
    }

    /**
     * Generates one edit of any kind, with bases that hold or not.
     *
     * @param random the source of chance
     * @return the edit
     */
    @NotNull
    private static Edit randomEdit(@NotNull final Random random) {
        final DocumentRef notes = DocumentRef.of("n1");
        final DocumentRef plot = DocumentRef.of("p1");
        final String id = IDS[random.nextInt(IDS.length)];
        final ObjectNode spot = NODES.objectNode().put("name", random.nextBoolean() ? "Well" : "Gate")
                .put("x", random.nextInt(3) * 600.0).put("y", 2.0);
        return switch (random.nextInt(9)) {
            case 0 -> new Edit.PathEdit(notes, DocumentPath.ROOT.property("lines"),
                    random.nextBoolean() ? NODES.arrayNode() : NODES.arrayNode().add("l0"),
                    NODES.arrayNode().add("new"));
            case 1 -> new Edit.PathEdit(notes, DocumentPath.ROOT.property("lines"), null, NODES.arrayNode());
            case 2, 3 -> new Edit.CellEdit(plot, "tiles", "ground", random.nextInt(70), random.nextInt(4), 0,
                    random.nextInt(3));
            case 4 -> new Edit.ObjectEdit(plot, "spots", "spots", id, Edit.ObjectAction.CREATE, spot, null);
            case 5 -> new Edit.ObjectEdit(plot, "spots", "spots", id, Edit.ObjectAction.UPDATE,
                    NODES.objectNode().put("name", "Pond"), NODES.objectNode().put("name", "Well"));
            case 6 -> new Edit.ObjectEdit(plot, "spots", "spots", id, Edit.ObjectAction.MOVE,
                    NODES.objectNode().put("x", 1200.0).put("y", 2.0),
                    NODES.objectNode().put("x", 0.0).put("y", 2.0));
            case 7 -> new Edit.ObjectEdit(plot, "spots", "spots", id, Edit.ObjectAction.DELETE, null, spot);
            default -> random.nextBoolean()
                    ? new Edit.DocumentEdit(Edit.DocumentAction.CREATE, null, 0, ModuleTesterAppliedTest.NOTES,
                            null, "New", NODES.objectNode().set("lines", NODES.arrayNode().add("x")))
                    : new Edit.DocumentEdit(Edit.DocumentAction.DELETE, notes, 1, null, null, null, null);
        };
    }
}
