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
package de.splatgames.parison.server.platform.modules.agent.scope;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.scope.ScopeValue;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.platform.modules.agent.AgentContentFixtures;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ShelfModule;
import de.splatgames.parison.server.testing.AgentFixtures;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests how the server lists module scopes and their values and asks resolvers which values a change touches,
 * including resolvers and listings that fail.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleScopesTest {

    /**
     * The project.
     */
    private static final UUID PROJECT = UUID.fromString("00000000-0000-7000-8000-000000000002");

    /**
     * The service under test, with the languages en and ja.
     */
    private static final ModuleScopes SCOPES = new ModuleScopes(AgentContentFixtures.DEFINITIONS,
            projectId -> new ProjectLanguages(Optional.of("en"), List.of("en", "ja")));

    @Test
    @DisplayName("lists the scopes the active modules declare")
    void listsScopes() {
        assertThat(SCOPES.declared()).containsExactly(new ModuleScope("acme.shelf", "line", "Line"),
                new ModuleScope("acme.shelf", "shelf", "Shelf"));
        assertThat(SCOPES.declared("acme.other")).isEmpty();
        assertThat(SCOPES.find("acme.shelf", "shelf")).contains(new ModuleScope("acme.shelf", "shelf", "Shelf"));
        assertThat(SCOPES.find("acme.shelf", "region")).isEmpty();
    }

    @Test
    @DisplayName("asks the type's resolver, combines touches, and needs no resolver to touch nothing")
    void resolves() {
        final DocumentPlace notes = place("notes");

        assertThat(SCOPES.touched(notes, leaf("/lines"))).isEqualTo(ScopeTouch.all(ShelfModule.LINE));
        assertThat(SCOPES.touched(notes, leaf("/title"))).isEqualTo(ScopeTouch.of(ShelfModule.SHELF, "top"));
        assertThat(SCOPES.touched(notes, new ScopeTarget.ObjectFields("pins", "top", "o1", Set.of("x"))))
                .isEqualTo(ScopeTouch.of(ShelfModule.LINE, "object"));
        assertThat(SCOPES.touched(notes, List.of(leaf("/title"), leaf("/lines"), leaf("/other"))))
                .isEqualTo(new ScopeTouch(Map.of("shelf", Set.of("top")), Set.of("line")));
        assertThat(SCOPES.touched(notes, leaf("/other"))).isEqualTo(ScopeTouch.none());
        assertThat(SCOPES.touched(place("cards"), leaf("/lines"))).isEqualTo(ScopeTouch.none());
        assertThat(SCOPES.touched(new DocumentPlace(PROJECT, new UUID(0, 1), "acme.gone", "notes", null),
                leaf("/lines"))).isEqualTo(ScopeTouch.none());
    }

    @Test
    @DisplayName("a resolver that throws or answers nothing touches every scope of its module as a whole")
    void containsBrokenResolvers() {
        final ScopeTouch everything = new ScopeTouch(Map.of(), Set.of("line", "shelf"));

        assertThat(SCOPES.touched(place("notes"), leaf("/boom"))).isEqualTo(everything);
        assertThat(SCOPES.touched(place("notes"), leaf("/null"))).isEqualTo(everything);
        assertThat(SCOPES.touched(place("notes"), List.of(leaf("/title"), leaf("/boom")))).isEqualTo(everything);
    }

    @Test
    @DisplayName("lists a scope's values from the project's languages and the documents the person may read")
    void listsValues() {
        final UUID readable = new UUID(0, 1);
        final AgentContentFixtures.Memory memory = new AgentContentFixtures.Memory()
                .add(readable, "acme.shelf", "notes", "Readable", AgentContentFixtures.content("a"))
                .add(new UUID(0, 2), "acme.shelf", "notes", "Hidden", AgentContentFixtures.content("b"));
        final AgentContentFixtures.Access access = new AgentContentFixtures.Access()
                .module(ShelfModule.ID, ModuleAccess.CHANGE).read(readable);
        final AgentContentFixtures.Calls calls = new AgentContentFixtures.Calls(PROJECT, Set.of(ShelfModule.ID),
                memory);
        final Actor owner = Actor.of(AgentFixtures.person("aiko"));

        try (ModuleCall call = calls.open(access, owner, PROJECT, ShelfModule.ID)) {
            assertThat(SCOPES.values(call, "line")).containsExactly(new ScopeValue("en", "en"),
                    new ScopeValue("ja", "ja"), new ScopeValue(readable.toString(), readable.toString()));
            assertThat(SCOPES.values(call, "shelf")).isEmpty();
            assertThat(SCOPES.values(call, "region")).isEmpty();
        }
    }

    /**
     * Returns the place of a shelf document of a type.
     *
     * @param type the type's name
     * @return the place
     */
    @NotNull
    private static DocumentPlace place(@NotNull final String type) {
        return new DocumentPlace(PROJECT, new UUID(0, 1), "acme.shelf", type, null);
    }

    /**
     * Returns the target of a value at a path.
     *
     * @param path the path
     * @return the target
     */
    @NotNull
    private static ScopeTarget leaf(@NotNull final String path) {
        return new ScopeTarget.Leaf(DocumentPath.parse(path));
    }
}
