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

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the SQL conditions of {@link FolderAccess.RowScope}, with and without hidden modules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RowScopeTest {

    @Test
    @DisplayName("a scope without hidden modules gives the same condition with or without a module column")
    void withoutHiddenModules() {
        final FolderAccess.RowScope scope = new FolderAccess.RowScope(false, Set.of(UUID.randomUUID()), Set.of());

        assertThat(scope.hiddenModules()).isEmpty();
        assertThat(scope.condition("d.project_id", "d.folder_id")).isEqualTo(
                "(d.project_id in (:scopeOpen) or d.folder_id is null or d.folder_id in (:scopeSeen))");
        assertThat(scope.condition("d.project_id", "d.folder_id", "d.module_id")).isEqualTo(
                scope.condition("d.project_id", "d.folder_id"));
        assertThat(scope.hiddenModulesParameter()).isEmpty();
        assertThat(FolderAccess.RowScope.everything().condition("p", "f", "m")).isEqualTo("1 = 1");
    }

    @Test
    @DisplayName("hidden modules add a module condition, with the modules sorted as the parameter")
    void withHiddenModules() {
        final FolderAccess.RowScope scope = new FolderAccess.RowScope(false, Set.of(), Set.of(),
                Set.of("translation", "map"));

        assertThat(scope.condition("d.project_id", "d.folder_id", "d.module_id")).isEqualTo(
                "((d.project_id in (:scopeOpen) or d.folder_id is null or d.folder_id in (:scopeSeen)) and "
                        + "d.module_id not in (:scopeHiddenModules))");
        assertThat(scope.condition("d.project_id", "d.folder_id")).isEqualTo(
                "(d.project_id in (:scopeOpen) or d.folder_id is null or d.folder_id in (:scopeSeen))");
        assertThat(scope.hiddenModulesParameter()).containsExactly("map", "translation");
        assertThat(new FolderAccess.RowScope(true, Set.of(), Set.of(), Set.of("map")).condition("p", "f", "m"))
                .isEqualTo("(1 = 1 and m not in (:scopeHiddenModules))");
    }
}
