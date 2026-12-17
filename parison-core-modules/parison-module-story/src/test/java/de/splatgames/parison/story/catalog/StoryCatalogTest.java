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

package de.splatgames.parison.story.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the catalog the module ships and the rules its data file must keep.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StoryCatalogTest {

    @Test
    @DisplayName("The shipped catalog keeps the ids that stories store")
    void keepsStoredIds() {
        final StoryCatalog catalog = StoryCatalog.shipped();

        assertThat(catalog.questions()).extracting(StarterQuestion::id)
                .containsExactly("setting", "lead", "opposition", "logline", "change", "ending");
        assertThat(catalog.endings()).extracting(Ending::id).containsExactly("well", "badly", "open", "");
        assertThat(catalog.shapes()).extracting(Shape::id)
                .containsExactly("spine", "three-acts", "four-part", "seasons");
        assertThat(catalog.shapes()).flatExtracting(Shape::slots).extracting(ShapeSlot::id)
                .containsExactly("spine-before", "spine-push", "spine-away", "spine-harder", "spine-price",
                        "spine-after", "three-acts-situation", "three-acts-no-return", "three-acts-turn",
                        "three-acts-lowest", "three-acts-ending", "four-part-normal", "four-part-closer",
                        "four-part-new-view", "four-part-together", "seasons-arrival", "seasons-returning",
                        "seasons-trust", "seasons-hard-time", "seasons-next-round");
    }

    @Test
    @DisplayName("Every shipped text differs between English, German and Japanese")
    void translatesEveryText() {
        final List<LocalizedText> texts = new ArrayList<>();
        for (final StarterQuestion question : StoryCatalog.shipped().questions()) {
            texts.addAll(List.of(question.question(), question.hint(), question.example()));
        }
        StoryCatalog.shipped().endings().forEach(ending -> texts.add(ending.label()));
        for (final Shape shape : StoryCatalog.shipped().shapes()) {
            texts.addAll(List.of(shape.name(), shape.fits(), shape.exampleGame()));
            shape.slots().forEach(slot -> texts.addAll(List.of(slot.label(), slot.question(), slot.example())));
        }

        assertThat(texts).allSatisfy(text -> {
            assertThat(text.translations()).containsOnlyKeys("de", "ja");
            assertThat(List.of(text.text(), text.in("de"), text.in("ja"))).doesNotHaveDuplicates();
        });
    }

    @Test
    @DisplayName("An unknown id finds nothing instead of failing")
    void answersUnknownIds() {
        assertThat(StoryCatalog.shipped().question("gone")).isEmpty();
        assertThat(StoryCatalog.shipped().shape("gone")).isEmpty();
        assertThat(StoryCatalog.shipped().slot("gone")).isEmpty();
        assertThat(StoryCatalog.shipped().slot("seasons-trust")).isPresent();
    }

    @Test
    @DisplayName("A text without one of the three languages is refused")
    void refusesMissingLanguage() {
        final String json = """
                {"endings": [{"id": "well", "shape": "s", "label": {"en": "Well", "de": "Gut"}}]}
                """;

        assertThatIllegalArgumentException()
                .isThrownBy(() -> StoryCatalog.parse(JsonMapper.builder().build().readTree(json)))
                .withMessageContaining("\"ja\"");
    }

    @Test
    @DisplayName("Two slots with the same id in different shapes are refused")
    void refusesRepeatedSlots() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StoryCatalog(List.of(), List.of(), List.of(shape("one"), shape("two"))))
                .withMessageContaining("Two slots have the id \"same\"");
    }

    @Test
    @DisplayName("An ending that suggests an unknown shape is refused")
    void refusesUnknownShape() {
        assertThatIllegalArgumentException().isThrownBy(() -> new StoryCatalog(List.of(),
                        List.of(new Ending("well", "gone", text())), List.of(shape("one"))))
                .withMessageContaining("unknown shape \"gone\"");
    }

    /**
     * Returns a shape whose only slot always has the same id.
     *
     * @param id the id of the shape
     * @return the shape
     */
    @NotNull
    private static Shape shape(@NotNull final String id) {
        return new Shape(id, text(), text(), text(), List.of(new ShapeSlot("same", text(), text(), text())));
    }

    /**
     * Returns any valid text.
     *
     * @return the text
     */
    @NotNull
    private static LocalizedText text() {
        return LocalizedText.of("Text", Map.of("de", "Wort"));
    }
}
