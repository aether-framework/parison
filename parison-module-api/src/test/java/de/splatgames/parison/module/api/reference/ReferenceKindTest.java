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

package de.splatgames.parison.module.api.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Tests {@link ReferenceKind}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class ReferenceKindTest {

    /**
     * The module of the cases.
     */
    private static final ModuleId MAPS = ModuleId.of("acme.maps");

    /**
     * A label.
     */
    private static final LocalizedText LABEL = LocalizedText.of("Location");

    @Test
    @DisplayName("a module's kind is named by the module id and its name; the core's file kind is asset")
    void ids() {
        final ReferenceKind location = ReferenceKind.of(MAPS, "location", LABEL);

        assertThat(location.id()).isEqualTo("acme.maps/location");
        assertThat(location.owner()).contains(MAPS);
        assertThat(location.label()).isEqualTo(LABEL);
        assertThat(location).hasToString("ReferenceKind[acme.maps/location]");
        assertThat(ReferenceKind.ASSET.id()).isEqualTo("asset");
        assertThat(ReferenceKind.ASSET.owner()).isEmpty();
        assertThat(ReferenceKind.ASSET.label().in("de")).isEqualTo("Datei");
    }

    @Test
    @DisplayName("two kinds with the same id are equal whatever their labels")
    void equality() {
        final ReferenceKind first = ReferenceKind.of(MAPS, "location", LABEL);
        final ReferenceKind second = ReferenceKind.of(MAPS, "location", LocalizedText.of("Place"));

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
        assertThat(first).isNotEqualTo(ReferenceKind.of(MAPS, "region", LABEL));
    }

    @ParameterizedTest
    @ValueSource(strings = {"location", "a", "spawn-point", "layer2", "abcdefghijklmnopqrstuvwxyz012345"})
    @DisplayName("a name of lower-case letters, digits and inner hyphens up to 32 characters is accepted")
    void acceptsNames(@NotNull final String name) {
        assertThat(ReferenceKind.of(MAPS, name, LABEL).id()).isEqualTo("acme.maps/" + name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Location", "2d", "-a", "a-", "a--b", "a_b", "a/b", "ort-ä",
        "abcdefghijklmnopqrstuvwxyz0123456"})
    @DisplayName("an empty, too long or malformed name is refused")
    void refusesNames(@NotNull final String name) {
        assertThatThrownBy(() -> ReferenceKind.of(MAPS, name, LABEL)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid reference kind name");
    }

    @Test
    @DisplayName("null arguments are refused")
    void refusesNull() {
        assertThatThrownBy(() -> ReferenceKind.of(null, "a", LABEL)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ReferenceKind.of(MAPS, null, LABEL)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ReferenceKind.of(MAPS, "a", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ReferenceKind.ASSET.codec(null, value -> "x"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ReferenceKind.ASSET.codec(Codecs.STRING, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a marked codec encodes and decodes as the codec it marks")
    void markedCodecDelegates() {
        final Codec<String> marked = ReferenceKind.of(MAPS, "location", LABEL).codec(Codecs.STRING, value -> value);

        assertThat(marked.encodeStart(JsonNodeOps.INSTANCE, "harbor").result())
                .contains(JsonNodeFactory.instance.stringNode("harbor"));
        assertThat(marked.parse(JsonNodeOps.INSTANCE, JsonNodeFactory.instance.stringNode("harbor")).result())
                .contains("harbor");
    }

    @Test
    @DisplayName("a marked codec refuses a value whose target is blank, too long or cannot be named")
    void markedCodecChecksTargets() {
        final ReferenceKind kind = ReferenceKind.of(MAPS, "location", LABEL);
        final Codec<String> asIs = kind.codec(Codecs.STRING, value -> value);
        final Codec<String> failing = kind.codec(Codecs.STRING, value -> {
            throw new IllegalStateException("no map");
        });

        assertThat(asIs.parse(JsonNodeOps.INSTANCE, JsonNodeFactory.instance.stringNode(" ")).error())
                .hasValueSatisfying(message -> assertThat(message).contains("names its target"));
        assertThat(asIs.parse(JsonNodeOps.INSTANCE, JsonNodeFactory.instance.stringNode("x".repeat(256))).error())
                .hasValueSatisfying(message -> assertThat(message).contains("at most 255"));
        assertThat(asIs.parse(JsonNodeOps.INSTANCE, JsonNodeFactory.instance.stringNode("x".repeat(255))).result())
                .isPresent();
        assertThat(failing.parse(JsonNodeOps.INSTANCE, JsonNodeFactory.instance.stringNode("x")).error())
                .hasValueSatisfying(message -> assertThat(message).contains("no map"));
    }
}
