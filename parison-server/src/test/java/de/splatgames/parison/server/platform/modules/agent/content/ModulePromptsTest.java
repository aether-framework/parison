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
import de.splatgames.parison.module.api.resource.ResourceUri;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.internal.PromptArguments;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.platform.modules.agent.AgentContentFixtures;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ModuleCodeFailure;
import de.splatgames.parison.server.platform.modules.agent.ShelfModule;
import de.splatgames.parison.server.testing.AgentFixtures;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests listing, rendering and completing module prompts for an actor: what the actor may not read stays out, the
 * arguments a client sends are checked, and failing module code is contained.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModulePromptsTest {

    /**
     * The project.
     */
    private static final UUID PROJECT = UUID.fromString("00000000-0000-7000-8000-000000000003");

    /**
     * A document the actor may read.
     */
    private static final UUID READABLE = new UUID(0, 1);

    /**
     * A document the actor may not read.
     */
    private static final UUID HIDDEN = new UUID(0, 2);

    /**
     * Who asks: an agent of Aiko.
     */
    private static final Actor ACTOR = AgentFixtures.actor(AgentFixtures.person("aiko"), AgentFixtures.agent("Claude"));

    /**
     * The calls of the tests, over one readable and one hidden notes document.
     */
    private final AgentContentFixtures.Calls calls = new AgentContentFixtures.Calls(PROJECT, Set.of(ShelfModule.ID),
            new AgentContentFixtures.Memory()
                    .add(READABLE, "acme.shelf", "notes", "Readable", AgentContentFixtures.content("one", "two"))
                    .add(HIDDEN, "acme.shelf", "notes", "Hidden", AgentContentFixtures.content("secret")));

    /**
     * The service under test.
     */
    private final ModulePrompts prompts = new ModulePrompts(AgentContentFixtures.DEFINITIONS, this.calls);

    /**
     * The actor's access: the shelf, and the readable document.
     */
    private final AgentContentFixtures.Access access = new AgentContentFixtures.Access()
            .module(ShelfModule.ID, ModuleAccess.READ).read(READABLE);

    @Test
    @DisplayName("lists the prompts of the given modules with their arguments")
    void lists() {
        assertThat(this.prompts.declared(Set.of(ShelfModule.ID))).extracting(ModulePrompt::name)
                .containsExactly("acme.shelf.broken", "acme.shelf.count", "acme.shelf.review");
        assertThat(this.prompts.declared(Set.of())).isEmpty();
        assertThat(this.prompts.find("acme.shelf.review").orElseThrow().arguments()).containsExactly(
                new PromptArguments.Argument("notes", "Id of the notes", true),
                new PromptArguments.Argument("focus", "What to look at first", false));
        assertThat(this.prompts.find("acme.shelf.unknown")).isEmpty();
    }

    @Test
    @DisplayName("renders with what the actor may read; a hidden document reads as a missing one")
    void rendersCapped() throws ToolFailure {
        assertThat(this.prompts.render(this.access, ACTOR, PROJECT, "acme.shelf.review",
                Map.of("notes", READABLE.toString())).messages()).containsExactly(
                new PromptMessage(PromptMessage.Role.USER, "Review Readable: one / two", null),
                new PromptMessage(PromptMessage.Role.USER, null, ResourceUri.document(PROJECT.toString(),
                        READABLE.toString())));
        assertThatThrownBy(() -> this.prompts.render(this.access, ACTOR, PROJECT, "acme.shelf.review",
                Map.of("notes", HIDDEN.toString()))).isInstanceOf(ToolFailure.class)
                .hasMessage("There are no notes with the id " + HIDDEN);
        assertThatThrownBy(() -> this.prompts.render(new AgentContentFixtures.Access(), ACTOR, PROJECT,
                "acme.shelf.review", Map.of("notes", READABLE.toString())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("There is no prompt acme.shelf.review in this project");
        assertThat(this.calls.opened()).isNotEmpty().noneMatch(ModuleCall::isOpen);
    }

    @Test
    @DisplayName("refuses arguments a client got wrong, with a message for the person")
    void checksArguments() {
        assertThatThrownBy(() -> this.prompts.render(this.access, ACTOR, PROJECT, "acme.shelf.review", Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The argument notes is required: Id of the notes");
        assertThatThrownBy(() -> this.prompts.render(this.access, ACTOR, PROJECT, "acme.shelf.review",
                Map.of("notes", "n", "note", "x"))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The prompt has no argument \"note\"");
    }

    @Test
    @DisplayName("contains a prompt that throws or attaches another project's resource")
    void containsFailures() {
        assertThatThrownBy(() -> this.prompts.render(this.access, ACTOR, PROJECT, "acme.shelf.broken",
                Map.of("notes", "boom"))).isInstanceOf(ModuleCodeFailure.class)
                .hasMessage("The prompt acme.shelf.broken failed")
                .satisfies(failure -> assertThat(((ModuleCodeFailure) failure).moduleId()).isEqualTo("acme.shelf"));
        assertThatThrownBy(() -> this.prompts.render(this.access, ACTOR, PROJECT, "acme.shelf.broken",
                Map.of("notes", "x"))).isInstanceOf(ModuleCodeFailure.class)
                .hasMessage("The prompt acme.shelf.broken attaches a resource of another project");
    }

    @Test
    @DisplayName("completes from readable documents only, at most a hundred, and nothing for a failing completer")
    void completes() {
        assertThat(this.prompts.complete(this.access, ACTOR, PROJECT, "acme.shelf.review", "notes", ""))
                .containsExactly(READABLE.toString());
        assertThat(this.prompts.complete(this.access, ACTOR, PROJECT, "acme.shelf.review", "notes", "many"))
                .hasSize(ModulePrompts.MAX_COMPLETIONS);
        assertThat(this.prompts.complete(this.access, ACTOR, PROJECT, "acme.shelf.review", "notes", "boom"))
                .isEmpty();
        assertThat(this.prompts.complete(this.access, ACTOR, PROJECT, "acme.shelf.review", "focus", ""))
                .isEmpty();
        assertThat(this.calls.opened()).noneMatch(ModuleCall::isOpen);
        assertThat(this.access.asked()).extracting(DocumentPlace::documentId).contains(HIDDEN);
    }
}
