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

package de.splatgames.parison.module.api.extension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.fixture.maps.api.MapsApi;
import de.splatgames.parison.module.api.fixture.maps.api.SpawnKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the ids, rules and equality of {@link ExtensionPoint}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExtensionPointTest {

    @Test
    @DisplayName("builds the id from owner, name and major and keeps the type")
    void buildsId() {
        final ExtensionPoint<SpawnKind> point = MapsApi.SPAWN_KINDS;

        assertThat(point.id()).isEqualTo("acme.maps/spawn-kinds@1");
        assertThat(point.owner()).isEqualTo(ModuleId.of("acme.maps"));
        assertThat(point.name()).isEqualTo("spawn-kinds");
        assertThat(point.major()).isEqualTo(1);
        assertThat(point.type()).isSameAs(SpawnKind.class);
        assertThat(point).hasToString("ExtensionPoint[acme.maps/spawn-kinds@1 " + SpawnKind.class.getName() + "]");
    }

    @Test
    @DisplayName("is equal to a point of the same id and type, and differs by major or type")
    void comparesIdAndType() {
        final ExtensionPoint<SpawnKind> same = ExtensionPoint.of(MapsApi.ID, "spawn-kinds", 1, SpawnKind.class);
        final ExtensionPoint<Object> otherType = ExtensionPoint.of(MapsApi.ID, "spawn-kinds", 1, Object.class);

        assertThat(same).isEqualTo(MapsApi.SPAWN_KINDS).hasSameHashCodeAs(MapsApi.SPAWN_KINDS);
        assertThat(otherType).isNotEqualTo(MapsApi.SPAWN_KINDS);
        assertThat(MapsApi.SPAWN_KINDS_2).isNotEqualTo(MapsApi.SPAWN_KINDS);
        assertThat(MapsApi.SPAWN_KINDS).isNotEqualTo("acme.maps/spawn-kinds@1");
    }

    @Test
    @DisplayName("refuses invalid names, majors below 1, primitive and array types, and nulls")
    void refusesInvalidParts() {
        assertThatThrownBy(() -> ExtensionPoint.of(MapsApi.ID, "Spawn", 1, SpawnKind.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid extension point name \"Spawn\": use 1 to 48 lower-case letters a-z, digits and "
                        + "single inner hyphens, starting with a letter, for example spawn-kinds");
        assertThatThrownBy(() -> ExtensionPoint.of(MapsApi.ID, "spawn-kinds", 0, SpawnKind.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The major version of extension point acme.maps/spawn-kinds is 0; majors start at 1");
        assertThatThrownBy(() -> ExtensionPoint.of(MapsApi.ID, "counts", 1, int.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The type of extension point acme.maps/counts@1 is int; use an interface or a class of "
                        + "the module's API");
        assertThatThrownBy(() -> ExtensionPoint.of(MapsApi.ID, "kinds", 1, SpawnKind[].class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExtensionPoint.of(null, "kinds", 1, SpawnKind.class))
                .isInstanceOf(NullPointerException.class).hasMessage("owner");
        assertThatThrownBy(() -> ExtensionPoint.of(MapsApi.ID, null, 1, SpawnKind.class))
                .isInstanceOf(NullPointerException.class).hasMessage("name");
        assertThatThrownBy(() -> ExtensionPoint.of(MapsApi.ID, "kinds", 1, null))
                .isInstanceOf(NullPointerException.class).hasMessage("type");
    }

    @Test
    @DisplayName("accepts names of 1 to 48 characters with single inner hyphens")
    void checksNames() {
        assertThat(ExtensionPoint.isValidName("a")).isTrue();
        assertThat(ExtensionPoint.isValidName("columns2")).isTrue();
        assertThat(ExtensionPoint.isValidName("export-columns")).isTrue();
        assertThat(ExtensionPoint.isValidName("a".repeat(48))).isTrue();
        assertThat(ExtensionPoint.isValidName("a".repeat(49))).isFalse();
        assertThat(ExtensionPoint.isValidName("")).isFalse();
        assertThat(ExtensionPoint.isValidName("2d")).isFalse();
        assertThat(ExtensionPoint.isValidName("-a")).isFalse();
        assertThat(ExtensionPoint.isValidName("a-")).isFalse();
        assertThat(ExtensionPoint.isValidName("a--b")).isFalse();
        assertThat(ExtensionPoint.isValidName("a_b")).isFalse();
        assertThat(ExtensionPoint.isValidName("a.b")).isFalse();
        assertThat(ExtensionPoint.isValidName("ä")).isFalse();
    }

    @Test
    @DisplayName("accepts ids of a module, a name and a major without leading zeros")
    void checksIds() {
        assertThat(ExtensionPoint.isValidId("acme.maps/spawn-kinds@1")).isTrue();
        assertThat(ExtensionPoint.isValidId("core.translation/export-columns@12")).isTrue();
        assertThat(ExtensionPoint.isValidId("acme.maps/spawn-kinds@0")).isFalse();
        assertThat(ExtensionPoint.isValidId("acme.maps/spawn-kinds@01")).isFalse();
        assertThat(ExtensionPoint.isValidId("acme.maps/spawn-kinds@")).isFalse();
        assertThat(ExtensionPoint.isValidId("acme.maps/spawn-kinds")).isFalse();
        assertThat(ExtensionPoint.isValidId("acme.maps/spawn-kinds@1x")).isFalse();
        assertThat(ExtensionPoint.isValidId("acme.maps/spawn-kinds@1234567890")).isFalse();
        assertThat(ExtensionPoint.isValidId("maps/spawn-kinds@1")).isFalse();
        assertThat(ExtensionPoint.isValidId("shell/places@1")).isFalse();
        assertThat(ExtensionPoint.isValidId("acme.maps@1/spawn-kinds")).isFalse();
        assertThat(ExtensionPoint.isValidId("acme.maps/Spawn@1")).isFalse();
    }
}
