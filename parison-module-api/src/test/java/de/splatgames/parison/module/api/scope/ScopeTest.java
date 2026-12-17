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
package de.splatgames.parison.module.api.scope;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the values of the scope package: {@link ScopeRef}, {@link ScopeTouch}, {@link ScopeValue} and
 * {@link ScopeTarget}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScopeTest {

    /**
     * The language scope of the tests.
     */
    private static final ScopeRef LANGUAGE = ScopeRef.of(ModuleId.of("core.translation"), "language");

    @Test
    @DisplayName("touches are sorted, drop empty scopes and combine")
    void touches() {
        final ScopeTouch touch = ScopeTouch.of(LANGUAGE, "ja", "de").plus(new ScopeTouch(Map.of("region",
                Set.of("north"), "empty", Set.of())));

        assertThat(touch.values()).containsExactly(Map.entry("language", Set.of("de", "ja")),
                Map.entry("region", Set.of("north")));
        assertThat(touch.values().get("language")).containsExactly("de", "ja");
        assertThat(ScopeTouch.none().isEmpty()).isTrue();
        assertThat(touch).isEqualTo(ScopeTouch.of(LANGUAGE, "de", "ja").plus(new ScopeTouch(Map.of("region",
                Set.of("north")))));
    }

    @Test
    @DisplayName("refuses bad scope ids, blank values and empty rectangles")
    void refusesBadValues() {
        assertThat(LANGUAGE).hasToString("core.translation/language");
        assertThatThrownBy(() -> ScopeRef.of(ModuleId.of("a.b"), "Language"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScopeRef.of(ModuleId.of("a.b"), "a--b")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ScopeValue(" ", "x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ScopeTarget.Cells("tiles", "ground", 0, 0, 0, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new ScopeTarget.ObjectFields("spawns", "objects", "o1", Set.of("name")).fields())
                .containsExactly("name");
    }
}
