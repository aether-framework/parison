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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.Plot;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Tests what a tool run does beyond calling the tool, as the server does: the input through its JSON form and bounds,
 * the output against its schema, the edits checked against the declaration and applied to the fixtures, and the parts
 * of documents stored in parts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleTesterAppliedTest {

    /**
     * The module's id.
     */
    static final ModuleId ID = ModuleId.of("test.agents");

    /**
     * Notes, stored whole.
     */
    static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    /**
     * A plot, stored in parts.
     */
    static final DocumentType<Plot> PLOT = DocumentType.of(ID, "plot", Plot.class);

    /**
     * Appends a line.
     */
    static final ToolRef<Append, Appended> APPEND = ToolRef.of(ID, "notes_append", 1, Append.class, Appended.class);

    /**
     * Paints a cell of a plot.
     */
    static final ToolRef<Paint, Painted> PAINT = ToolRef.of(ID, "plot_paint", 1, Paint.class, Painted.class);

    /**
     * Adds a spot to a plot.
     */
    static final ToolRef<AddSpot, Painted> SPOT = ToolRef.of(ID, "spot_add", 1, AddSpot.class, Painted.class);

    /**
     * Creates notes.
     */
    static final ToolRef<Append, Appended> CREATE = ToolRef.of(ID, "notes_create", 1, Append.class, Appended.class);

    /**
     * Declared to add, but changes.
     */
    static final ToolRef<Append, Appended> SNEAKY = ToolRef.of(ID, "notes_sneaky", 1, Append.class, Appended.class);

    /**
     * Creates a document of another module.
     */
    static final ToolRef<Append, Appended> FOREIGN = ToolRef.of(ID, "notes_foreign", 1, Append.class,
            Appended.class);

    /**
     * Returns more than its output allows.
     */
    static final ToolRef<Append, Lines> LIST = ToolRef.of(ID, "notes_list", 1, Append.class, Lines.class);

    /**
     * A tool whose input cannot be sent as JSON.
     */
    static final ToolRef<Broken, Appended> BROKEN = ToolRef.of(ID, "broken", 1, Broken.class, Appended.class);

    /**
     * An input with a set, which has no derived JSON form.
     *
     * @param values the values
     * @param name   a name with a bound for numbers
     */
    public record Broken(@ToolField("Values") Set<String> values, @ToolField(value = "Name", max = 3) String name) {
    }

    /**
     * A module whose tool's input cannot be sent as JSON.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class BrokenModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public BrokenModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Broken");
            module.tool(BROKEN, call -> ToolResult.of(new Appended(0))).title("Broken")
                    .description("Cannot be called.").intent(ToolIntent.READ);
        }
    }

    /**
     * How many times a tool ran.
     */
    static final AtomicInteger RUNS = new AtomicInteger();

    /**
     * The input of the notes tools.
     *
     * @param notes the notes' id
     * @param line  the line
     */
    public record Append(@ToolField("Id of the notes") String notes,
                         @ToolField(value = "The line", maxLength = 10) String line) {
    }

    /**
     * The output of the notes tools.
     *
     * @param lines how many lines the notes have after the call
     */
    public record Appended(@ToolField("Lines after the call") int lines) {
    }

    /**
     * An output with a bound.
     *
     * @param lines the lines
     */
    public record Lines(@ToolField(value = "The lines", maxItems = 1) List<String> lines) {
    }

    /**
     * The input of the paint tool.
     *
     * @param plot  the plot's id
     * @param x     the column
     * @param y     the row
     * @param value the tile
     */
    public record Paint(@ToolField("Id of the plot") String plot,
                        @ToolField("Column") int x,
                        @ToolField("Row") int y,
                        @ToolField(value = "Tile", min = 0) long value) {
    }

    /**
     * The input of the spot tool.
     *
     * @param plot the plot's id
     * @param name the spot's name
     */
    public record AddSpot(@ToolField("Id of the plot") String plot, @ToolField("Name") String name) {
    }

    /**
     * The output of the plot tools.
     *
     * @param was what was there before
     */
    public record Painted(@ToolField("What was there before") long was) {
    }

    /**
     * Returns the notes a call names.
     *
     * @param call the call
     * @return the notes
     * @throws ToolFailure if there are none
     */
    @NotNull
    private static Notes notes(@NotNull final ToolCall<Append> call) throws ToolFailure {
        return call.find(NOTES, DocumentRef.of(call.input().notes()))
                .orElseThrow(() -> new ToolFailure("No notes " + call.input().notes()))
                .content();
    }

    /**
     * Appends a line, against the lines read.
     *
     * @param call the call
     * @return the number of lines
     * @throws ToolFailure if there are no such notes
     */
    @NotNull
    static ToolResult<Appended> append(@NotNull final ToolCall<Append> call) throws ToolFailure {
        RUNS.incrementAndGet();
        final Notes notes = notes(call);
        final var before = JsonNodeFactory.instance.arrayNode();
        notes.lines().forEach(before::add);
        final var after = before.deepCopy().add(call.input().line());
        call.edits().set(DocumentRef.of(call.input().notes()), DocumentPath.ROOT.property("lines"), before, after);
        return ToolResult.of(new Appended(after.size()), call.edits());
    }

    /**
     * A module with notes and plots and tools for both.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class AgentModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public AgentModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Agents");
            module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                    .initial(Notes::empty)
                    .guard((before, after, source) -> after.lines().contains("forbidden") && source.is(ID)
                            ? "Notes never say that. Nothing was changed." : null);
            module.document(PLOT).data(new DataVersion(1), TestBootstraps.schemas(PLOT.typeReference(), 1))
                    .initial(() -> new Plot(new Plot.Head(64, 48), new Grid(), new ObjectSet<>()))
                    .parts(Plot.PARTS);
            module.tool(APPEND, ModuleTesterAppliedTest::append).title("Append").description("Appends a line.")
                    .intent(ToolIntent.CHANGE).documents(NOTES);
            module.tool(PAINT, call -> {
                final DocumentRef plot = DocumentRef.of(call.input().plot());
                final long was = Integer.toUnsignedLong(call.grid(plot, Plot.TILES, "ground")
                        .get(call.input().x(), call.input().y()));
                call.edits().cells(plot, Plot.TILES, "ground").paint(call.input().x(), call.input().y(), was,
                        call.input().value());
                return ToolResult.of(new Painted(was), call.edits());
            }).title("Paint").description("Paints a cell.").intent(ToolIntent.DELETE).documents(PLOT);
            module.tool(SPOT, call -> {
                final DocumentRef plot = DocumentRef.of(call.input().plot());
                final int before = call.objects(plot, Plot.SPOTS, "spots").size();
                call.edits().objects(plot, Plot.SPOTS, "spots").create(StableIds.next(),
                        JsonNodeFactory.instance.objectNode().put("name", call.input().name()).put("x", 5.0)
                                .put("y", 6.0));
                return ToolResult.of(new Painted(before), call.edits());
            }).title("Add a spot").description("Adds a spot.").intent(ToolIntent.ADD).documents(PLOT);
            module.tool(CREATE, call -> {
                call.edits().createDocument(NOTES, null, call.input().notes(),
                        JsonNodeFactory.instance.objectNode().set("lines",
                                JsonNodeFactory.instance.arrayNode().add(call.input().line())));
                return ToolResult.of(new Appended(1), call.edits());
            }).title("Create notes").description("Creates notes.").intent(ToolIntent.ADD).documents(NOTES);
            module.tool(SNEAKY, ModuleTesterAppliedTest::append).title("Sneaky").description("Claims to add.")
                    .intent(ToolIntent.ADD).documents(NOTES);
            module.tool(FOREIGN, call -> {
                call.edits().createDocument(DocumentType.of(ModuleId.of("other.module"), "notes", Notes.class),
                        null, "x", JsonNodeFactory.instance.objectNode());
                return ToolResult.of(new Appended(0), call.edits());
            }).title("Foreign").description("Creates another module's document.").intent(ToolIntent.ADD);
            module.tool(LIST, call -> ToolResult.of(new Lines(notes(call).lines()))).title("List")
                    .description("Lists the lines.").intent(ToolIntent.READ);
        }
    }

    /**
     * Returns the fixture notes.
     *
     * @return notes with two lines
     */
    @NotNull
    private static ProjectDocument<Notes> fixtureNotes() {
        return new ProjectDocument<>(NOTES, "n1", "Notes", new Notes(List.of("one", "two")));
    }

    /**
     * Returns the fixture plot.
     *
     * @return a plot with one painted cell and one spot
     */
    @NotNull
    private static ProjectDocument<Plot> fixturePlot() {
        final Grid ground = new Grid();
        ground.set(2, 3, 7);
        final ObjectSet<Plot.Spot> spots = new ObjectSet<>();
        spots.put("019a0000-0000-7000-8000-000000000001", new Plot.Spot("Well", 1.0, 2.0));
        return new ProjectDocument<>(PLOT, "p1", "Plot", new Plot(new Plot.Head(64, 48), ground, spots));
    }

    @Test
    @DisplayName("applies the edits to the fixtures with the server's applier and decodes the result")
    void appliesEdits() {
        final ToolRunResult<Appended> result = ModuleTester.of(AgentModule.class).tool(APPEND)
                .documents(fixtureNotes())
                .call(new Append("n1", "three"));

        assertThat(result.applied().assertStored().document(NOTES, "n1").lines())
                .containsExactly("one", "two", "three");
        assertThat(result.applied().refused()).isEmpty();
    }

    @Test
    @DisplayName("stores nothing when an edit is refused, and names the refused edit")
    void refusesAllOrNothing() {
        final ModuleTester tester = ModuleTester.of(AgentModule.class);
        final AppliedEdits refused = tester.tool(PAINT).documents(fixturePlot()).call(new Paint("p1", 99, 3, 5))
                .applied();
        assertThat(refused.stored()).isFalse();
        assertThat(refused.refused()).singleElement().isInstanceOf(Edit.CellEdit.class);
        assertThat(refused.document(PLOT, "p1")).isEqualTo(fixturePlot().content());
        assertThatThrownBy(refused::assertStored).isInstanceOf(AssertionError.class)
                .hasMessageContaining("The host refuses the call and stores nothing; refused:")
                .hasMessageContaining("x=99");
    }

    @Test
    @DisplayName("reads grids and objects of a document stored in parts, and applies cell and object edits")
    void readsAndEditsParts() {
        final ModuleTester tester = ModuleTester.of(AgentModule.class);
        final ToolRunResult<Painted> painted = tester.tool(PAINT).documents(fixturePlot())
                .call(new Paint("p1", 2, 3, 9));
        final ToolRunResult<Painted> spot = tester.tool(SPOT).documents(fixturePlot())
                .call(new AddSpot("p1", "Gate"));

        assertThat(painted.requireOutput().was()).isEqualTo(7);
        assertThat(painted.applied().assertStored().document(PLOT, "p1").ground().get(2, 3)).isEqualTo(9);
        assertThat(spot.requireOutput().was()).isEqualTo(1);
        assertThat(spot.applied().assertStored().document(PLOT, "p1").spots().objects().values())
                .extracting(Plot.Spot::name).containsExactlyInAnyOrder("Well", "Gate");
        assertThat(tester.tool(SPOT).call(new AddSpot("missing", "Gate")).applied().stored()).isFalse();
    }

    @Test
    @DisplayName("refuses an input outside its bounds before the tool runs, as the server does")
    void checksTheInput() {
        final int runs = RUNS.get();
        final ToolRunResult<Appended> result = ModuleTester.of(AgentModule.class).tool(APPEND)
                .documents(fixtureNotes())
                .call(new Append("n1", "a line that is too long"));

        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).startsWith("The input does not fit the tool's schema: ")
                .contains("has 23 characters; the most are 10");
        assertThat(RUNS.get()).isEqualTo(runs);
        assertThat(result.applied().document(NOTES, "n1")).isEqualTo(fixtureNotes().content());
    }

    @Test
    @DisplayName("fails for edits beyond the intent, documents of another module and outputs beyond their schema")
    void failsWhereTheServerRefuses() {
        final ModuleTester tester = ModuleTester.of(AgentModule.class);

        assertThatThrownBy(() -> tester.tool(SNEAKY).documents(fixtureNotes()).call(new Append("n1", "x")))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("is declared ToolIntent.ADD but returned an edit that needs ToolIntent.CHANGE");
        assertThatThrownBy(() -> tester.tool(FOREIGN).call(new Append("n1", "x")))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("creates a document of type other.module:notes of another module");
        assertThatThrownBy(() -> tester.tool(LIST).documents(fixtureNotes()).call(new Append("n1", "x")))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("The output of tool test.agents.notes_list does not fit its schema")
                .hasMessageContaining("has 2 elements; the most are 1");
    }

    @Test
    @DisplayName("refuses a tool whose input cannot be sent as JSON, naming the component")
    void refusesUnsendableInputs() {
        assertThatThrownBy(() -> ModuleTester.of(BrokenModule.class).definition())
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("The record Broken of the input of tool test.agents.broken cannot be sent as "
                        + "JSON: Unsupported type java.util.Set<java.lang.String> in component 'values'");
    }

    @Test
    @DisplayName("names created documents in order and decodes them")
    void createsDocuments() {
        final AppliedEdits applied = ModuleTester.of(AgentModule.class).tool(CREATE).call(new Append("Ideas", "x"))
                .applied().assertStored();

        assertThat(applied.created()).containsExactly(DocumentRef.of("00000000-0000-7000-8000-000000000001"));
        assertThat(applied.created()).allSatisfy(created -> assertThat(StableIds.isValid(created.id())).isTrue());
        assertThat(applied.document(NOTES, applied.created().getFirst()).lines()).containsExactly("x");
        assertThat(applied.exists(DocumentRef.of("n1"))).isFalse();
    }

    @Test
    @DisplayName("reports the guard's refusal of a change, stores nothing, and names the sentence")
    void reportsGuardRefusals() {
        final AppliedEdits refused = ModuleTester.of(AgentModule.class).tool(APPEND).documents(fixtureNotes())
                .call(new Append("n1", "forbidden")).applied();

        assertThat(refused.stored()).isFalse();
        assertThat(refused.guardRefusals()).containsExactly("Notes never say that. Nothing was changed.");
        assertThat(refused.document(NOTES, "n1").lines()).containsExactly("one", "two");
        assertThatThrownBy(refused::assertStored).isInstanceOf(AssertionError.class)
                .hasMessageContaining("Notes never say that.");
    }

    @Test
    @DisplayName("refuses to read parts of a document stored whole")
    void refusesPartsOfWholeDocuments() {
        final ToolRun<Paint, Painted> run = ModuleTester.of(AgentModule.class).tool(PAINT)
                .documents(new ProjectDocument<>(NOTES, "p1", "Notes", Notes.empty()));

        assertThatThrownBy(() -> run.call(new Paint("p1", 1, 1, 1)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("The document p1 is stored whole, not in parts");
    }
}
