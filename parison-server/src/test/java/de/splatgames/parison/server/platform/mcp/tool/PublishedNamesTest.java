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

package de.splatgames.parison.server.platform.mcp.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import de.splatgames.parison.module.api.ModuleId;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link PublishedNames}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PublishedNamesTest {

    /**
     * What a model's tool name may be.
     */
    @NotNull
    private static final Pattern MODEL_NAME = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    @Test
    @DisplayName("a core module's tool drops the namespace, others join their segments with underscores")
    void publishesModuleTools() {
        assertThat(PublishedNames.publish("core.translation.strings_read")).hasValue("translation__strings_read");
        assertThat(PublishedNames.publish("core.map.cells_set")).hasValue("map__cells_set");
        assertThat(PublishedNames.publish("acme.shelf.notes_change")).hasValue("acme_shelf__notes_change");
        assertThat(PublishedNames.publish("core.tiled-export.write")).hasValue("tiled-export__write");
        assertThat(PublishedNames.publish("core.a.b.read")).hasValue("core_a_b__read");
    }

    @Test
    @DisplayName("a core tool is published as it is, and never with a double underscore")
    void publishesCoreTools() {
        assertThat(PublishedNames.publish("projects_read")).hasValue("projects_read");
        assertThat(PublishedNames.publish("projects__read")).isEmpty();
        assertThat(PublishedNames.id("projects_read")).hasValue("projects_read");
    }

    @Test
    @DisplayName("published names map back to their ids")
    void mapsBack() {
        assertThat(PublishedNames.id("translation__strings_read")).hasValue("core.translation.strings_read");
        assertThat(PublishedNames.id("acme_shelf__notes_change")).hasValue("acme.shelf.notes_change");
        assertThat(PublishedNames.id("core_a_b__read")).hasValue("core.a.b.read");
        assertThat(PublishedNames.id("tiled-export__write")).hasValue("core.tiled-export.write");
        assertThat(PublishedNames.id("shelf__notes__change")).hasValue("core.shelf.notes__change");
    }

    @Test
    @DisplayName("names no publication produces are refused")
    void refusesForeignNames() {
        assertThat(PublishedNames.id("core_shelf__read")).as("a core module of two segments drops core").isEmpty();
        assertThat(PublishedNames.id("Shelf__read")).isEmpty();
        assertThat(PublishedNames.id("shelf.read")).isEmpty();
        assertThat(PublishedNames.id("__read")).isEmpty();
        assertThat(PublishedNames.id("shelf__")).isEmpty();
        assertThat(PublishedNames.id("")).isEmpty();
        assertThat(PublishedNames.publish("acme..x.read")).isEmpty();
        assertThat(PublishedNames.publish("shelf.read")).as("a module id has two segments").isEmpty();
        assertThat(PublishedNames.publish("acme.shelf.Read")).isEmpty();
    }

    @Test
    @DisplayName("a name at 64 characters is published and one over is not")
    void limitsLength() {
        final String tool = "t".repeat(64 - "acme_shelf__".length());
        assertThat(PublishedNames.publish("acme.shelf." + tool)).hasValueSatisfying(name ->
                assertThat(name).hasSize(64));
        assertThat(PublishedNames.publish("acme.shelf." + tool + "t")).isEmpty();
        assertThat(PublishedNames.publish("c".repeat(64))).isPresent();
        assertThat(PublishedNames.publish("c".repeat(65))).isEmpty();
    }

    @Test
    @DisplayName("null is refused")
    void refusesNull() {
        assertThatNullPointerException().isThrownBy(() -> PublishedNames.publish(null));
        assertThatNullPointerException().isThrownBy(() -> PublishedNames.id(null));
    }

    @Test
    @DisplayName("for random valid tool ids the published name fits a model, maps back and never collides")
    void roundTripsRandomIds() {
        final Map<String, String> seen = new HashMap<>();
        for (long seed = 1; seed <= 400; seed++) {
            final Random random = new Random(seed);
            final String id = randomId(random);
            assertThat(ModuleId.of(id.substring(0, id.lastIndexOf('.'))).value()).as("seed %d", seed).isNotEmpty();
            final String published = PublishedNames.publish(id).orElse(null);
            if (published == null) {
                assertThat(id.length()).as("seed %d: only an id too long to publish is left out", seed)
                        .isGreaterThan(59);
                continue;
            }
            assertThat(published).as("seed %d", seed).matches(MODEL_NAME);
            assertThat(PublishedNames.id(published)).as("seed %d", seed).hasValue(id);
            final String before = seen.put(published, id);
            assertThat(before == null || before.equals(id)).as("seed %d: %s and %s collide", seed, before, id)
                    .isTrue();
        }
    }

    /**
     * Builds a random valid tool id.
     *
     * @param random the source
     * @return the id
     */
    @NotNull
    private static String randomId(@NotNull final Random random) {
        final StringBuilder id = new StringBuilder(random.nextInt(3) == 0 ? "core" : segment(random));
        final int segments = 1 + random.nextInt(3);
        for (int index = 0; index < segments; index++) {
            id.append('.').append(segment(random));
        }
        id.append('.').append((char) ('a' + random.nextInt(26)));
        final int length = random.nextInt(12);
        for (int index = 0; index < length; index++) {
            id.append("abc_1".charAt(random.nextInt(5)));
        }
        return id.toString();
    }

    /**
     * Builds a random module id segment.
     *
     * @param random the source
     * @return the segment
     */
    @NotNull
    private static String segment(@NotNull final Random random) {
        final StringBuilder segment = new StringBuilder().append((char) ('a' + random.nextInt(3)));
        final int length = random.nextInt(4);
        for (int index = 0; index < length; index++) {
            segment.append("ab9".charAt(random.nextInt(3)));
        }
        if (random.nextBoolean()) {
            segment.append("-x");
        }
        return segment.toString();
    }
}
