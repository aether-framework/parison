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

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests how a module test runs an action as another module's action runs it, and what it answers about documents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("ModuleTester: calling module and document rights")
final class ModuleTesterCallerTest {

    /**
     * The module under test.
     */
    static final ModuleId ID = ModuleId.of("test.porter");

    /**
     * A module that calls the porter.
     */
    static final ModuleId GUEST = ModuleId.of("test.guest");

    /**
     * The porter's notes.
     */
    static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    /**
     * Tells who asks; runs only inside actions and tools.
     */
    static final ActionRef<Ask, Said> WHO = ActionRef.of(ID, "who", 1, Ask.class, Said.class);

    /**
     * Runs {@link #WHO} as the porter's own action.
     */
    static final ActionRef<Ask, Said> RELAY = ActionRef.of(ID, "relay", 1, Ask.class, Said.class);

    /**
     * Creates the test class.
     */
    ModuleTesterCallerTest() {
    }

    @Test
    @DisplayName("a nested-only action run as from the browser fails without running and changes nothing")
    void nestedOnlyNeedsACaller() {
        final ActionRunResult<Said> result = ModuleTester.of(PorterModule.class).action(WHO).run(new Ask("n1"));

        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).contains("runs only inside the actions and tools of modules",
                "nothing was changed");
        assertThat(result.edits()).isEmpty();
    }

    @Test
    @DisplayName("calledBy names the calling module, and the lenient default gives it every unknown document")
    void calledByNamesTheModule() {
        final ActionRunResult<Said> result = ModuleTester.of(PorterModule.class).action(WHO).calledBy(GUEST)
                .run(new Ask("elsewhere"));

        assertThat(result.requireOutput().text()).isEqualTo("test.guest; test.guest/change");
    }

    @Test
    @DisplayName("fixtures belong to their type's module; stated rights and unreadable documents win")
    void rightsOfDocuments() {
        final ProjectDocument<Notes> notes = new ProjectDocument<>(NOTES, "n1", "Notes", new Notes(List.of()));
        final ActionRun<Ask, Said> run = ModuleTester.of(PorterModule.class).action(WHO).documents(notes)
                .calledBy(GUEST);

        assertThat(run.run(new Ask("n1")).requireOutput().text()).isEqualTo("test.guest; test.porter/change");
        assertThat(run.rights(DocumentRef.of("n1"), DocumentRights.read(ID)).run(new Ask("n1")).requireOutput()
                .text()).isEqualTo("test.guest; test.porter/read");
        assertThat(run.unreadable(DocumentRef.of("n1")).run(new Ask("n1")).requireOutput().text())
                .isEqualTo("test.guest; none");
    }

    @Test
    @DisplayName("a nested action sees the module of the action that ran it, and the top action sees none")
    void nestedSeesTheRunningModule() {
        final ActionRunResult<Said> result = ModuleTester.of(PorterModule.class).action(RELAY)
                .run(new Ask("elsewhere"));

        assertThat(result.requireOutput().text()).isEqualTo("test.porter; test.porter/change | top: browser");
    }

    /**
     * Answers who runs the action and what the person may do with the asked document.
     *
     * @param call the call
     * @return the answer
     */
    @NotNull
    private static Said who(@NotNull final ActionCall<Ask> call) {
        final String caller = call.callingModule().map(ModuleId::value).orElse("browser");
        final String rights = call.rights(DocumentRef.of(call.input().document()))
                .map(found -> found.module().value() + "/" + (found.mayChange() ? "change" : "read")).orElse("none");
        return new Said(caller + "; " + rights);
    }

    /**
     * Which document to ask about.
     *
     * @param document the document's id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ask(@ToolField("The document's id") @NotNull String document) {
    }

    /**
     * What the action says.
     *
     * @param text the answer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Said(@ToolField("The answer") @NotNull String text) {
    }

    /**
     * The module under test.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class PorterModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public PorterModule() {
        }

        /**
         * Declares the notes and the actions.
         *
         * @param module the module's spec
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Porter");
            module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                    .initial(Notes::empty);
            module.action(WHO, ModuleTesterCallerTest::who).title("Tell who asks").intent(ToolIntent.READ)
                    .nestedOnly();
            module.action(RELAY, call -> {
                final Said inner = call.actions().run(WHO, call.input());
                return new Said(inner.text() + " | top: " + call.callingModule().map(ModuleId::value)
                        .orElse("browser"));
            }).title("Relay").intent(ToolIntent.READ);
        }
    }
}
