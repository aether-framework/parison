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

package de.splatgames.parison.map.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.map.api.extension.PassageKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.property.Property;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of {@link VariantValues} and {@link PassageKind}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class VariantsAndPassagesTest {

    @Test
    @DisplayName("variant values keep their order, copy their map and reject empty names")
    void variantValues() {
        final Map<String, String> values = new LinkedHashMap<>();
        values.put("season", "winter");
        values.put("time", "night");
        final VariantValues variant = VariantValues.of(values);
        values.clear();

        assertThat(variant.values().keySet()).containsExactly("season", "time");
        assertThat(variant.value("season")).contains("winter");
        assertThat(variant.value("weather")).isEmpty();
        assertThat(variant.with("season", "spring").value("season")).contains("spring");
        assertThat(variant.value("season")).contains("winter");
        assertThat(VariantValues.BASE.values()).isEmpty();
        assertThatThrownBy(() -> VariantValues.of(Map.of("", "winter"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> VariantValues.of(Map.of("season", ""))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> variant.values().put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> VariantValues.of(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a passage kind names an object kind <module>:<name> and the property its target is in")
    void passageKinds() {
        final PassageKind door = new PassageKind("core.map:door", "target", true);

        assertThat(door.twoWay()).isTrue();
        assertThatThrownBy(() -> new PassageKind("door", "target", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PassageKind("Core.Map:door", "target", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PassageKind("core.map:door", " ", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PassageKind(null, "target", false)).isInstanceOf(NullPointerException.class);
        assertThat(door.twoWayProperty()).isEmpty();
    }

    @Test
    @DisplayName("a passage kind may let each object say whether it leads back, its own value as the fallback")
    void twoWayPerObject() {
        final PassageKind passage = new PassageKind("core.world:passage", "target", true).withTwoWayProperty("back");
        final PassageKind oneWay = new PassageKind("core.world:passage", "target", false, Optional.of("back"));

        assertThat(passage.twoWayProperty()).contains("back");
        assertThat(passage.twoWayFor(object())).isTrue();
        assertThat(oneWay.twoWayFor(object())).isFalse();
        assertThat(passage.twoWayFor(object(Property.of("back", "bool", "false")))).isFalse();
        assertThat(oneWay.twoWayFor(object(Property.of("back", "bool", "true")))).isTrue();
        assertThat(passage.twoWayFor(object(Property.of("back", "bool", "maybe")))).isTrue();
        assertThat(passage.twoWayFor(object(Property.of("other", "bool", "false")))).isTrue();
        assertThat(new PassageKind("core.world:passage", "target", true)
                .twoWayFor(object(Property.of("back", "bool", "false")))).isTrue();
        assertThatThrownBy(() -> passage.withTwoWayProperty(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PassageKind("core.world:passage", "target", true, null))
                .isInstanceOf(NullPointerException.class);
    }

    /**
     * Makes a point object with properties.
     *
     * @param properties the properties
     * @return the object
     */
    @NotNull
    private static MapObject object(@NotNull final Property... properties) {
        return new MapObject(0, 0, 1, "a", "", "passage", ObjectShape.POINT, 0, 0, 0, 0, true, 1.0,
                Optional.empty(), List.of(), Optional.empty(), List.of(properties), Optional.empty());
    }
}
