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

package de.splatgames.parison.server.content.folder.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the limits only an agent's {@link FolderAccess.RowScope} has: the projects the rows must belong to and the
 * projects whose top-level rows are not seen.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RowScopeLimitsTest {

    @Test
    @DisplayName("a person's scope reads exactly as before and admits every top-level row")
    void personUnchanged() {
        final FolderAccess.RowScope scope = new FolderAccess.RowScope(false, Set.of(), Set.of(), Set.of());

        assertThat(scope.limitsProjects()).isFalse();
        assertThat(scope.condition("p", "f")).isEqualTo("(p in (:scopeOpen) or f is null or f in (:scopeSeen))");
        assertThat(scope.projectsParameter()).isEmpty();
        assertThat(scope.admits(UUID.randomUUID(), null)).isTrue();
    }

    @Test
    @DisplayName("an agent's scope names its projects and its rootless projects, and admits accordingly")
    void agentLimits() {
        final UUID granted = UUID.randomUUID();
        final UUID rootless = UUID.randomUUID();
        final UUID folder = UUID.randomUUID();
        final FolderAccess.RowScope scope = new FolderAccess.RowScope(false, Set.of(granted), Set.of(folder),
                Set.of("core.map"), Set.of(granted, rootless), Set.of(rootless));

        assertThat(scope.limitsProjects()).isTrue();
        assertThat(scope.condition("p", "f", "m")).isEqualTo("(((p in (:scopeOpen) or (f is null and p not in "
                + "(:scopeRootless)) or f in (:scopeSeen)) and p in (:scopeProjects)) and m not in "
                + "(:scopeHiddenModules))");
        assertThat(scope.admits(granted, null)).isTrue();
        assertThat(scope.admits(granted, UUID.randomUUID())).as("an open project").isTrue();
        assertThat(scope.admits(rootless, null)).isFalse();
        assertThat(scope.admits(rootless, folder)).isTrue();
        assertThat(scope.admits(rootless, UUID.randomUUID())).isFalse();
        assertThat(scope.admits(UUID.randomUUID(), null)).as("a project not granted").isFalse();
        assertThat(scope.admits(granted, null, "core.map")).isFalse();
        assertThat(new FolderAccess.RowScope(false, Set.of(), Set.of(), Set.of(), Set.of(), Set.of())
                .projectsParameter()).as("no project at all binds an id no row has").hasSize(1);
    }

    @Test
    @DisplayName("a scope of every row has no project limits")
    void everythingHasNoLimits() {
        assertThatThrownBy(() -> new FolderAccess.RowScope(true, Set.of(), Set.of(), Set.of(), Set.of(), Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
