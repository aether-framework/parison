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

package de.splatgames.parison.server.workspace.project.permission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.workspace.project.service.AccessSource;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the values of the permission model: which ways a rule may name, and that rules and touches keep copies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PermissionValuesTest {

    @Test
    @DisplayName("a rule names a direct membership or a team, never an organization's owners")
    void accessWays() {
        final UUID row = UUID.randomUUID();
        assertThat(new AccessWay(AccessSource.DIRECT, row).sourceId()).isEqualTo(row);
        assertThat(new AccessWay(AccessSource.TEAM, row).source()).isEqualTo(AccessSource.TEAM);
        assertThatThrownBy(() -> new AccessWay(AccessSource.ORGANIZATION, row))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AccessWay(null, row)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("scope rules and touches keep copies of their values")
    void copies() {
        final Set<String> values = new HashSet<>(Set.of("ja"));
        final ScopeRule rule = new ScopeRule(UUID.randomUUID(), UUID.randomUUID(),
                new AccessWay(AccessSource.DIRECT, UUID.randomUUID()), "translation", "language", values);
        final Map<String, Set<String>> touched = new HashMap<>();
        touched.put("language", values);
        final ScopeTouch touch = new ScopeTouch("translation", touched);
        values.add("de");
        touched.put("other", Set.of());

        assertThat(rule.values()).containsExactly("ja");
        assertThat(touch.values()).containsOnlyKeys("language");
        assertThat(touch.values().get("language")).containsExactly("ja");
        assertThat(ScopeTouch.none("map").values()).isEmpty();
    }

    @Test
    @DisplayName("module access is ordered from least to most")
    void moduleAccessOrder() {
        assertThat(ModuleAccess.NONE).isLessThan(ModuleAccess.READ);
        assertThat(ModuleAccess.READ).isLessThan(ModuleAccess.CHANGE);
    }
}
