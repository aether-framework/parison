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

import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceUri;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.platform.modules.agent.AgentContentFixtures;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ModuleCodeFailure;
import de.splatgames.parison.server.platform.modules.agent.ShelfModule;
import de.splatgames.parison.server.testing.AgentFixtures;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests listing and reading module resources for an actor: listed addresses are the listing kind's own in the
 * project, an address that names nothing the actor may read reads as a missing one, and failing providers are
 * contained.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleResourcesTest {

    /**
     * The project.
     */
    private static final UUID PROJECT = UUID.fromString("00000000-0000-7000-8000-000000000004");

    /**
     * A document the actor may read.
     */
    private static final UUID READABLE = new UUID(0, 1);

    /**
     * A document the actor may not read.
     */
    private static final UUID HIDDEN = new UUID(0, 2);

    /**
     * Who asks.
     */
    private static final Actor ACTOR = AgentFixtures.actor(AgentFixtures.person("aiko"), AgentFixtures.agent("Claude"));

    /**
     * The calls of the tests.
     */
    private final AgentContentFixtures.Calls calls = new AgentContentFixtures.Calls(PROJECT, Set.of(ShelfModule.ID),
            new AgentContentFixtures.Memory()
                    .add(READABLE, "acme.shelf", "notes", "Readable", AgentContentFixtures.content("one", "two"))
                    .add(HIDDEN, "acme.shelf", "notes", "Hidden", AgentContentFixtures.content("secret")));

    /**
     * The service under test.
     */
    private final ModuleResources resources = new ModuleResources(AgentContentFixtures.DEFINITIONS, this.calls);

    /**
     * The actor's access.
     */
    private final AgentContentFixtures.Access access = new AgentContentFixtures.Access()
            .module(ShelfModule.ID, ModuleAccess.READ).read(READABLE);

    @Test
    @DisplayName("lists the kinds of resource with their full address templates")
    void listsKinds() {
        assertThat(this.resources.declared(Set.of(ShelfModule.ID))).extracting(ModuleResource::uriTemplate)
                .containsExactly("parison://projects/{project}/modules/acme.shelf/boards/{board}/{layer}.txt",
                        "parison://projects/{project}/modules/acme.shelf/raw/{board}.txt",
                        "parison://projects/{project}/modules/acme.shelf/stray/{notes}.txt",
                        "parison://projects/{project}/modules/acme.shelf/notes/{notes}.txt");
    }

    @Test
    @DisplayName("lists readable documents' resources and only the addresses a kind may list")
    void listsCapped() {
        assertThat(this.resources.list(this.access, ACTOR, PROJECT)).extracting(ResourceEntry::uri)
                .containsExactly(text(READABLE.toString()),
                        ShelfModule.STRAY.uri(PROJECT.toString(), Map.of("notes", "own")));
        assertThat(this.resources.list(new AgentContentFixtures.Access(), ACTOR, PROJECT)).isEmpty();
        assertThat(this.calls.opened()).noneMatch(ModuleCall::isOpen);
    }

    @Test
    @DisplayName("reads a readable resource; a hidden, foreign or unmatched address reads as a missing one")
    void readsCapped() throws ToolFailure {
        assertThat(this.resources.read(this.access, ACTOR, text(READABLE.toString())))
                .isEqualTo(ResourceContent.text("one\ntwo", "text/plain"));
        assertThatThrownBy(() -> this.resources.read(this.access, ACTOR, text(HIDDEN.toString())))
                .isInstanceOf(ToolFailure.class).hasMessage("There are no notes with the id " + HIDDEN);
        assertThatThrownBy(() -> this.resources.read(this.access, ACTOR, text(new UUID(0, 9).toString())))
                .isInstanceOf(ToolFailure.class).hasMessage("There are no notes with the id " + new UUID(0, 9));
        final ResourceUri unmatched = ResourceUri.module(PROJECT.toString(), ShelfModule.ID, "nothing/here");
        final ResourceUri foreign = ShelfModule.TEXT.uri(new UUID(0, 7).toString(), Map.of("notes", "x"));
        final ResourceUri notUuid = ShelfModule.TEXT.uri("p1", Map.of("notes", "x"));
        final ResourceUri document = ResourceUri.document(PROJECT.toString(), READABLE.toString());
        for (final ResourceUri uri : new ResourceUri[] {unmatched, foreign, notUuid, document}) {
            assertThatThrownBy(() -> this.resources.read(this.access, ACTOR, uri)).as(uri.value())
                    .isInstanceOf(ToolFailure.class).hasMessage(ModuleResources.missing(uri));
        }
        assertThatThrownBy(() -> this.resources.read(new AgentContentFixtures.Access(), ACTOR,
                text(READABLE.toString()))).isInstanceOf(ToolFailure.class)
                .hasMessage(ModuleResources.missing(text(READABLE.toString())));
    }

    @Test
    @DisplayName("contains a provider that throws or returns nothing")
    void containsFailures() {
        assertThatThrownBy(() -> this.resources.read(this.access, ACTOR, text("boom")))
                .isInstanceOf(ModuleCodeFailure.class).hasMessage("Reading the resource acme.shelf.text failed");
        assertThatThrownBy(() -> this.resources.read(this.access, ACTOR,
                ShelfModule.STRAY.uri(PROJECT.toString(), Map.of("notes", "null"))))
                .isInstanceOf(ModuleCodeFailure.class)
                .hasMessage("Reading the resource acme.shelf.stray returned nothing");
        assertThat(this.calls.opened()).noneMatch(ModuleCall::isOpen);
    }

    /**
     * Returns the text address of a notes document in the project.
     *
     * @param notes the notes' id
     * @return the address
     */
    @NotNull
    private static ResourceUri text(@NotNull final String notes) {
        return ShelfModule.TEXT.uri(PROJECT.toString(), Map.of("notes", notes));
    }
}
