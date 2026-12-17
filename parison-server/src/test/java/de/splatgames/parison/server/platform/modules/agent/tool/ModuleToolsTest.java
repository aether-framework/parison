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

package de.splatgames.parison.server.platform.modules.agent.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.data.RecordSchemas;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.module.api.tool.internal.EditApplier;
import de.splatgames.parison.server.content.document.notes.Notes;
import de.splatgames.parison.server.content.document.notes.NotesData;
import de.splatgames.parison.server.content.document.notes.NotesModule;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests loading module tools: what is published, how arguments become inputs and outputs become structured content,
 * that the JSON Schema validator the protocol library brings agrees with the input decoding, and that edits apply with
 * the module's declarations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleToolsTest {

    /**
     * The test module's id.
     */
    static final ModuleId ID = NotesModule.ID;

    /**
     * The notes type of the test module.
     */
    static final DocumentType<Notes> NOTES = NotesModule.NOTES;

    /**
     * Finds lines.
     */
    static final ToolRef<Find, Found> FIND = ToolRef.of(ID, "lines_find", 1, Find.class, Found.class);

    /**
     * Reads JSON.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * How a search matches.
     */
    public enum Match {

        /**
         * The line contains the text.
         */
        CONTAINS,

        /**
         * The line starts with the text.
         */
        STARTS
    }

    /**
     * The input of the find tool.
     *
     * @param text  the text
     * @param limit the most lines
     * @param match how to match
     * @param notes the notes to search, all if absent
     */
    public record Find(@ToolField(value = "The text", maxLength = 5, example = "abc") String text,
                       @ToolField(value = "The most lines", min = 1, max = 20) int limit,
                       @ToolField("How to match") Match match,
                       @ToolField(value = "Ids of notes", maxItems = 2) Optional<List<String>> notes) {
    }

    /**
     * The output of the find tool.
     *
     * @param lines the lines found
     */
    public record Found(@ToolField(value = "The lines found", maxItems = 3) List<String> lines) {
    }

    /**
     * A module with one tool.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ToolsModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public ToolsModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Tools");
            module.document(NOTES).data(NotesData.CURRENT, new NotesData()).initial(Notes::empty);
            module.tool(FIND, call -> ToolResult.of(new Found(List.of()))).title("Find lines")
                    .description("Finds lines of notes.").intent(ToolIntent.READ).idempotent(true);
        }
    }

    /**
     * Loads the tools of the test module.
     *
     * @return the tools
     */
    @NotNull
    private static ModuleTools tools() {
        return new ModuleTools(List.of(ModuleDefinition.of(new ToolsModule())));
    }

    /**
     * Returns the find tool, typed.
     *
     * @return the tool
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static ModuleTool<Find, Found> find() {
        return (ModuleTool<Find, Found>) tools().find("acme.notes.lines_find").orElseThrow();
    }

    @Test
    @DisplayName("publishes a module tool under its id with its declaration and the derived schemas")
    void publishesTools() {
        final ModuleTools tools = tools();
        final RegisteredTool registered = tools.all().getFirst().registered();

        assertThat(tools.all()).hasSize(1);
        assertThat(tools.of("acme.notes")).hasSize(1);
        assertThat(tools.of("other")).isEmpty();
        assertThat(tools.find("acme.notes.missing")).isEmpty();
        assertThat(registered.name()).isEqualTo("acme.notes.lines_find");
        assertThat(registered.title()).isEqualTo("Find lines");
        assertThat(registered.description()).isEqualTo("Finds lines of notes.");
        assertThat(registered.intent()).isEqualTo(ToolIntent.READ);
        assertThat(registered.idempotent()).isTrue();
        assertThat(registered.moduleId()).isEqualTo("acme.notes");
        assertThat(registered.inputSchema()).isEqualTo(RecordSchemas.derive(Find.class));
        assertThat(registered.outputSchema()).isEqualTo(RecordSchemas.derive(Found.class));
    }

    @Test
    @DisplayName("refuses two modules that offer a tool of the same name")
    void refusesDuplicateNames() {
        assertThatThrownBy(() -> new ModuleTools(List.of(ModuleDefinition.of(new ToolsModule()),
                ModuleDefinition.of(new ToolsModule()))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Two modules offer a tool named acme.notes.lines_find");
    }

    @Test
    @DisplayName("decodes arguments within the schema and names the field of arguments outside it")
    void decodesInputs() {
        final ModuleTool<Find, Found> tool = find();

        assertThat(tool.input(JSON.readTree("{\"text\": \"ab\", \"limit\": 3.0, \"match\": \"STARTS\"}")))
                .isEqualTo(new Find("ab", 3, Match.STARTS, Optional.empty()));
        assertThatThrownBy(() -> tool.input(JSON.readTree("{\"text\": \"abcdef\", \"limit\": 3, \"match\": "
                + "\"STARTS\"}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("The arguments of acme.notes.lines_find do not fit its input schema")
                .hasMessageContaining("Find.text: has 6 characters; the most are 5");
        assertThatThrownBy(() -> tool.input(null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Missing field 'text'");
        assertThat(tool.output(new Found(List.of("a")))).isEqualTo(JSON.readTree("{\"lines\": [\"a\"]}"));
        assertThatThrownBy(() -> tool.output(new Found(List.of("a", "b", "c", "d"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not fit its output schema");
    }

    @Test
    @DisplayName("the protocol library's JSON Schema validator accepts exactly the arguments the tool decodes")
    void validatorAgreesWithDecoding() {
        final ModuleTool<Find, Found> tool = find();
        final Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                .getSchema(tool.registered().inputSchema());
        final Random random = new Random(20_261_205L);
        int valid = 0;
        for (int index = 0; index < 2_000; index++) {
            final JsonNode arguments = candidate(random);
            final boolean accepted = schema.validate(arguments).isEmpty();
            boolean decoded;
            try {
                tool.input(arguments);
                decoded = true;
            } catch (final IllegalArgumentException refused) {
                decoded = false;
            }
            assertThat(decoded).as("arguments %s, validator %s", arguments, schema.validate(arguments))
                    .isEqualTo(accepted);
            valid += accepted ? 1 : 0;
        }
        assertThat(valid).isBetween(100, 1_900);
    }

    /**
     * Generates arguments near the find tool's schema.
     *
     * @param random the source of chance
     * @return the arguments
     */
    @NotNull
    private static JsonNode candidate(@NotNull final Random random) {
        final JsonNodeFactory nodes = JsonNodeFactory.instance;
        final ObjectNode arguments = nodes.objectNode();
        if (random.nextInt(10) != 0) {
            arguments.put("text", "abcdefg😀".substring(0, random.nextInt(8)));
        }
        if (random.nextInt(10) != 0) {
            switch (random.nextInt(6)) {
                case 0 -> arguments.put("limit", random.nextInt(25) - 2);
                case 1 -> arguments.put("limit", random.nextInt(22) + 0.5);
                case 2 -> arguments.put("limit", (double) random.nextInt(22));
                case 3 -> arguments.put("limit", "3");
                default -> arguments.put("limit", 1 + random.nextInt(20));
            }
        }
        if (random.nextInt(10) != 0) {
            arguments.put("match", random.nextInt(6) == 0 ? "ENDS" : random.nextBoolean() ? "STARTS" : "CONTAINS");
        }
        if (random.nextBoolean()) {
            final ArrayNode notes = arguments.putArray("notes");
            for (int index = random.nextInt(4); index > 0; index--) {
                if (random.nextInt(8) == 0) {
                    notes.add(index);
                } else {
                    notes.add("n" + index);
                }
            }
        }
        if (random.nextInt(8) == 0) {
            arguments.putNull(random.nextBoolean() ? "notes" : "extra");
        }
        return arguments;
    }

    @Test
    @DisplayName("applies edits with the module's declarations and the host's names for created documents")
    void appliesEdits() {
        final ModuleTool<Find, Found> tool = find();
        final DocumentRef notes = DocumentRef.of("n1");
        final EditApplier.Applied applied = tool.applier(ref -> ref.equals(notes) ? NOTES : null,
                (creation, index) -> DocumentRef.of("server-" + index)).apply(
                Map.of(notes, JSON.readTree("{\"lines\": [\"a\"]}")),
                List.of(new Edit.PathEdit(notes, DocumentPath.ROOT.property("lines"), JSON.readTree("[\"a\"]"),
                                JSON.readTree("[\"a\", \"b\"]")),
                        new Edit.DocumentEdit(Edit.DocumentAction.CREATE, null, 0, NOTES, null, "New",
                                JSON.readTree("{\"lines\": []}"))));

        assertThat(applied.outcomes()).extracting(EditApplier.Outcome::kind)
                .containsOnly(EditApplier.Kind.APPLIED);
        assertThat(applied.documents()).containsOnlyKeys(notes, DocumentRef.of("server-1"));
    }
}
