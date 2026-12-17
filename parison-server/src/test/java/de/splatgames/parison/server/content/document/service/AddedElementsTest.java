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

package de.splatgames.parison.server.content.document.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.server.content.document.guard.DocumentChange;
import de.splatgames.parison.server.content.document.guard.DocumentChanges;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Tests {@link AddedElements}: which elements of a write count as added, and what is left of the write without them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AddedElementsTest {

    /**
     * The stored content of every test.
     */
    @NotNull
    private static final String STORED = "{\"title\":\"T\",\"rows\":[{\"id\":\"a\",\"text\":\"A\","
            + "\"marks\":[]}]}";

    /**
     * Creates the test.
     */
    AddedElementsTest() {
        // Nothing to initialize.
    }

    @Test
    @DisplayName("only an element the stored content lacks is asked for, once and as its outermost element")
    void asksForOutermostNew() {
        final List<String> asked = new ArrayList<>();
        final JsonNode written = json("{\"title\":\"U\",\"rows\":[{\"id\":\"a\",\"text\":\"B\","
                + "\"marks\":[{\"id\":\"m\",\"n\":1}]},"
                + "{\"id\":\"b\",\"text\":\"B\",\"marks\":[{\"id\":\"n\",\"n\":1}]}]}");
        final AddedElements added = AddedElements.of(json(STORED), DocumentChanges.whole(json(STORED), written),
                place -> {
                    asked.add(place.toString());
                    return place.toString().equals("/rows/{b}");
                });
        assertThat(asked).containsExactlyInAnyOrder("/rows/{a}/marks/{m}", "/rows/{b}");
        assertThat(added.places()).containsExactly(DocumentPath.parse("/rows/{b}"));
        assertThat(added.without(written)).isEqualTo(json("{\"title\":\"U\",\"rows\":[{\"id\":\"a\",\"text\":\"B\","
                + "\"marks\":[{\"id\":\"m\",\"n\":1}]}]}"));
        assertThat(DocumentChanges.whole(json(STORED), written).stream().filter(added::holds)
                .map(change -> ((DocumentChange.Leaf) change).path().toString()))
                .isNotEmpty().allMatch(path -> path.startsWith("/rows/{b}/"));
    }

    @Test
    @DisplayName("a removed, moved or changed element never counts as added")
    void nothingElseCounts() {
        for (final String written : List.of("{\"title\":\"T\",\"rows\":[]}",
                "{\"title\":\"T\",\"rows\":[{\"id\":\"a\",\"text\":\"Z\",\"marks\":[]}]}", STORED)) {
            final AddedElements added = AddedElements.of(json(STORED), DocumentChanges.whole(json(STORED),
                    json(written)), place -> true);
            assertThat(added.places()).as(written).isEmpty();
            final JsonNode content = json(written);
            assertThat(added.without(content)).isSameAs(content);
        }
    }

    /**
     * Reads a JSON text.
     *
     * @param text the text
     * @return the content
     */
    @NotNull
    private static JsonNode json(@NotNull final String text) {
        return new ObjectMapper().readTree(text);
    }
}
