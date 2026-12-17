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
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.prompt.PromptMessage;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.prompt.PromptRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.resource.ResourceCall;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceProvider;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.resource.ResourceUri;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.scope.ScopeValue;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.StringNode;

/**
 * Tests the parts of {@link ModuleTester} for what a module offers agents: tools, prompts, resources and scopes, and
 * the declaration checks that run before any of them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleTesterToolTest {

    /**
     * The id of the fixture modules.
     */
    static final ModuleId ID = ModuleId.of("test.notes");

    /**
     * The fixture document type.
     */
    static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    /**
     * A tool whose input is fully described.
     */
    static final ToolRef<AddLine, Added> ADD_LINE = ToolRef.of(ID, "line_add", 1, AddLine.class, Added.class);

    /**
     * A tool whose input lacks descriptions.
     */
    static final ToolRef<Undescribed, Added> UNDESCRIBED = ToolRef.of(ID, "undescribed", 1, Undescribed.class,
            Added.class);

    /**
     * The fixture scope.
     */
    static final ScopeRef LINE = ScopeRef.of(ID, "line");

    @Test
    @DisplayName("a tool whose input fields lack descriptions fails with every undescribed field named")
    void failsForUndescribedFields() {
        assertThatThrownBy(() -> ModuleTester.of(UndescribedModule.class).tool(UNDESCRIBED))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("The component Undescribed.count of the input of tool test.notes.undescribed "
                        + "has no description; an agent knows a field only from it, so annotate it with "
                        + "@ToolField(\"what the value is and where it comes from\")")
                .hasMessageContaining("The component Undescribed.items[].name of the input of tool "
                        + "test.notes.undescribed has no description")
                .hasMessageContaining("The description of Undescribed.note of the input of tool "
                        + "test.notes.undescribed is blank")
                .hasMessageNotContaining("Undescribed.items of");
    }

    @Test
    @DisplayName("names a missing title, description and intent, a foreign document type and an undeclared scope")
    void namesDeclarationProblems() {
        assertThatThrownBy(() -> ModuleTester.of(CarelessModule.class).definition())
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("The title of tool test.notes.line_add is missing; declare it with "
                        + ".title(\"Set translations\")")
                .hasMessageContaining("The description of tool test.notes.line_add is missing")
                .hasMessageContaining("The intent of tool test.notes.line_add is declared 2 times; declare it once")
                .hasMessageContaining("names the document type other.notes:notes of another module")
                .hasMessageContaining("names the scope test.notes/line, which the module does not declare")
                .hasMessageContaining("The tool test.notes.line_add is offered more than once");
    }

    @Test
    @DisplayName("runs a tool on fixture documents and returns its output and edits as proposed")
    void runsATool() {
        final ToolRunResult<Added> result = ModuleTester.of(NotesModule.class).tool(ADD_LINE)
                .documents(new ProjectDocument<>(NOTES, "n1", "Notes", new Notes(List.of("first"))))
                .call(new AddLine("n1", "second"));

        assertThat(result.failed()).isFalse();
        assertThat(result.requireOutput()).isEqualTo(new Added(1));
        assertThat(result.suggested()).isTrue();
        assertThat(result.edits()).containsExactly(new Edit.PathEdit(DocumentRef.of("n1"),
                DocumentPath.ROOT.property("last"), StringNode.valueOf("first"), StringNode.valueOf("second")));
    }

    @Test
    @DisplayName("a tool failure is the agent's answer; a missing document is one")
    void returnsAToolFailure() {
        final ToolRunResult<Added> result = ModuleTester.of(NotesModule.class).tool(ADD_LINE)
                .call(new AddLine("missing", "second"));

        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).isEqualTo("There are no notes with the id missing");
        assertThat(result.edits()).isEmpty();
        assertThatThrownBy(result::requireOutput).isInstanceOf(AssertionError.class)
                .hasMessage("The tool failed: There are no notes with the id missing");
    }

    @Test
    @DisplayName("a reading tool that returns edits, and a tool that throws, fail the run")
    void failsWhereTheServerRefuses() {
        assertThatThrownBy(() -> ModuleTester.of(ReadOnlyModule.class).tool(ADD_LINE)
                .documents(new ProjectDocument<>(NOTES, "n1", "Notes", new Notes(List.of("first"))))
                .call(new AddLine("n1", "second")))
                .isInstanceOf(AssertionError.class)
                .hasMessage("The tool test.notes.line_add is declared ToolIntent.READ but returned 1 edits; the "
                        + "server refuses such a call");
        assertThatThrownBy(() -> ModuleTester.of(ReadOnlyModule.class).tool(ADD_LINE)
                .documents(new ProjectDocument<>(NOTES, "n1", "Notes", new Notes(List.of("first"))))
                .call(new AddLine("n1", "boom")))
                .isInstanceOf(AssertionError.class)
                .hasMessageStartingWith("The tool test.notes.line_add failed with java.lang.IllegalStateException");
    }

    @Test
    @DisplayName("names a tool the module does not offer")
    void namesAMissingTool() {
        assertThatThrownBy(() -> ModuleTester.of(NotesModule.class).tool(UNDESCRIBED))
                .isInstanceOf(AssertionError.class)
                .hasMessageStartingWith("Module test.notes offers no tool test.notes.undescribed v1");
    }

    @Test
    @DisplayName("renders a prompt, lists and reads resources, and lists scope values")
    void runsPromptsResourcesAndScopes() throws ToolFailure {
        final ModuleTester tester = ModuleTester.of(NotesModule.class);
        final ProjectDocument<Notes> notes = new ProjectDocument<>(NOTES, "n1", "Notes", new Notes(List.of("a")));

        final PromptMessages messages = tester.prompt(NotesModule.SUMMARIZE).documents(notes)
                .render(new Summarize("n1", Optional.empty()));
        final ResourceRun resources = tester.resource(NotesModule.TEXT).documents(notes);

        assertThat(messages.messages()).containsExactly(
                new PromptMessage(PromptMessage.Role.USER, "Summarize these notes.", null),
                new PromptMessage(PromptMessage.Role.USER, null, ResourceUri.document("test-project", "n1")));
        assertThat(resources.list()).extracting(entry -> entry.uri().value())
                .containsExactly("parison://projects/test-project/modules/test.notes/notes/n1.txt");
        assertThat(resources.read(Map.of("notes", "n1"))).isEqualTo(ResourceContent.text("a", "text/plain"));
        assertThatThrownBy(() -> resources.read(Map.of())).isInstanceOf(AssertionError.class)
                .hasMessage("The template notes/{notes}.txt has the variable notes, which the read does not give");
        assertThat(tester.scopeValues(LINE, new ProjectLanguages(Optional.of("en"), List.of("en", "ja")),
                ProjectDocuments.none())).containsExactly(new ScopeValue("first", "First line"));
    }

    @Test
    @DisplayName("asks the scope resolver and lists every value it leaves unscoped")
    void checksScopes() {
        final ScopeRun<Notes> scopes = ModuleTester.of(NotesModule.class).scopes(NOTES);

        assertThat(scopes.resolve(new ScopeTarget.Leaf(DocumentPath.parse("/lines"))))
                .isEqualTo(ScopeTouch.of(LINE, "all"));
        scopes.assertEveryLeafResolved(new Notes(List.of("a", "b")));
        assertThatThrownBy(() -> ModuleTester.of(ReadOnlyModule.class).scopes(NOTES))
                .isInstanceOf(AssertionError.class)
                .hasMessage("Document type test.notes:notes declares no scope resolver; declare it with "
                        + "module.document(...).scopes(target -> ...)");
    }

    @Test
    @DisplayName("a prompt argument that is not text is a problem of the declaration")
    void refusesNonTextPromptArguments() {
        assertThatThrownBy(() -> ModuleTester.of(CountingPromptModule.class).definition())
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("The component Counted.count of the arguments of prompt test.notes.count has the "
                        + "type int; clients fill prompt arguments as text");
    }

    /**
     * Declares the module's id, version, host range, name and notes type.
     *
     * @param module the specification
     */
    static void basics(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Notes");
        module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                .initial(Notes::empty);
    }

    /**
     * The input of the line tool.
     *
     * @param notes the notes' id
     * @param line  the line to add
     */
    public record AddLine(@ToolField("Id of the notes") String notes, @ToolField("The line to add") String line) {
    }

    /**
     * The output of the line tool.
     *
     * @param added how many lines were proposed
     */
    public record Added(@ToolField("How many lines were proposed") int added) {
    }

    /**
     * An input without descriptions.
     *
     * @param count a number
     * @param items nested records
     * @param note  a blank description
     */
    public record Undescribed(int count,
                              @ToolField("The items") List<Item> items,
                              @ToolField(" ") String note) {

        /**
         * A nested record without a description.
         *
         * @param name a name
         */
        public record Item(String name) {
        }
    }

    /**
     * The arguments of the summary prompt.
     *
     * @param notes the notes' id
     * @param focus what to focus on
     */
    public record Summarize(@ToolField("Id of the notes") String notes,
                            @ToolField("What to focus on") Optional<String> focus) {
    }

    /**
     * Prompt arguments that are not text.
     *
     * @param count a number
     */
    public record Counted(@ToolField("A number") int count) {
    }

    /**
     * Adds a line against the last one.
     *
     * @param call the call
     * @return the result
     * @throws ToolFailure if the notes are missing
     */
    @NotNull
    static ToolResult<Added> addLine(@NotNull final ToolCall<AddLine> call)
            throws ToolFailure {
        final Notes notes = call.find(NOTES, DocumentRef.of(call.input().notes()))
                .orElseThrow(() -> new ToolFailure("There are no notes with the id " + call.input().notes()))
                .content();
        if ("boom".equals(call.input().line())) {
            throw new IllegalStateException("boom");
        }
        call.edits().setText(DocumentRef.of(call.input().notes()), DocumentPath.ROOT.property("last"),
                notes.lines().getLast(), call.input().line()).suggest();
        return ToolResult.of(new Added(1), call.edits());
    }

    /**
     * A module with a tool, a prompt, a resource and a scope.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class NotesModule implements ParisonModule {

        /**
         * The summary prompt.
         */
        static final PromptRef<Summarize> SUMMARIZE = PromptRef.of(ID, "summarize", 1, Summarize.class);

        /**
         * The notes as text.
         */
        static final ResourceRef TEXT = ResourceRef.of(ID, "notes_text", "notes/{notes}.txt", "text/plain");

        /**
         * Creates the module.
         */
        public NotesModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Notes");
            module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                    .initial(Notes::empty)
                    .scopes(target -> ScopeTouch.of(LINE, "all"));
            module.scope(LINE).title("Line").values(context -> List.of(new ScopeValue("first", "First line")));
            module.tool(ADD_LINE, ModuleTesterToolTest::addLine).title("Add a line")
                    .description("Adds a line to notes.").intent(ToolIntent.CHANGE).documents(NOTES).scope(LINE);
            module.prompt(SUMMARIZE, call -> PromptMessages.user("Summarize these notes.")
                            .resource(ResourceUri.document(call.project(), call.input().notes())))
                    .title("Summarize").description("Summarizes notes.");
            module.resource(TEXT, new NotesText()).title("Notes as text").description("The lines of notes.");
        }
    }

    /**
     * Offers notes as plain text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class NotesText implements ResourceProvider {

        /**
         * Creates the provider.
         */
        public NotesText() {
        }

        /**
         * Lists one resource per notes document.
         *
         * @param call what the caller may read
         * @return the resources
         */
        @NotNull
        @Override
        public List<ResourceEntry> list(@NotNull final ResourceCall call) {
            return call.documents().documents(NOTES).stream()
                    .map(notes -> new ResourceEntry(ResourceUri.module(call.project(), ID,
                            "notes/" + notes.id() + ".txt"), notes.name(), null, "text/plain"))
                    .toList();
        }

        /**
         * Reads one notes document as lines of text.
         *
         * @param call      what the caller may read
         * @param variables the notes' id
         * @return the text
         * @throws ToolFailure if there are no such notes
         */
        @NotNull
        @Override
        public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
                throws ToolFailure {
            final Notes notes = call.documents().documents(NOTES).stream()
                    .filter(document -> document.id().equals(variables.get("notes")))
                    .findFirst()
                    .orElseThrow(() -> new ToolFailure("No notes"))
                    .content();
            return ResourceContent.text(String.join("\n", notes.lines()), "text/plain");
        }
    }

    /**
     * A module whose tool lacks descriptions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class UndescribedModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public UndescribedModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            basics(module);
            module.tool(UNDESCRIBED, call -> ToolResult.of(new Added(0))).title("Undescribed")
                    .description("Has no field descriptions.").intent(ToolIntent.READ);
        }
    }

    /**
     * A module whose tool declaration breaks several rules.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class CarelessModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public CarelessModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            basics(module);
            module.tool(ADD_LINE, ModuleTesterToolTest::addLine).intent(ToolIntent.READ).intent(ToolIntent.CHANGE)
                    .documents(DocumentType.of(ModuleId.of("other.notes"), "notes", Notes.class)).scope(LINE);
            module.tool(ADD_LINE, ModuleTesterToolTest::addLine).title("Again").description("Again.")
                    .intent(ToolIntent.CHANGE);
        }
    }

    /**
     * A module whose line tool is declared as reading only.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ReadOnlyModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public ReadOnlyModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            basics(module);
            module.tool(ADD_LINE, ModuleTesterToolTest::addLine).title("Add a line").description("Adds a line.")
                    .intent(ToolIntent.READ);
        }
    }

    /**
     * A module whose prompt takes a number.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class CountingPromptModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public CountingPromptModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            basics(module);
            module.prompt(PromptRef.of(ID, "count", 1, Counted.class), call -> PromptMessages.user("Count."))
                    .title("Count").description("Counts.");
        }
    }
}
