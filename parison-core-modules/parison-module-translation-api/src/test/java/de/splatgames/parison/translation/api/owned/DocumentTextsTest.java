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

package de.splatgames.parison.translation.api.owned;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordSchemas;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.translation.api.StringRef;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests what a document says about its texts, and how one broken element is kept from holding up the others.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentTextsTest {

    /**
     * Creates the test.
     */
    DocumentTextsTest() {
        // Nothing to initialize.
    }

    @Test
    @DisplayName("texts keep their order and what the document says about each")
    void order() {
        final DocumentTexts texts = DocumentTexts.builder().slot(OwnedSlot.of("step.a.text")
                        .speaker(DocumentRef.of("mira")).context("Scene 1, at the gate").maxLength(80))
                .within("step.b.", inner -> inner.slot(OwnedSlot.of("step.b.text")).slot(OwnedSlot.of("step.b.alt")))
                .build();

        assertThat(texts.slots()).extracting(OwnedSlot::name).containsExactly("step.a.text", "step.b.text",
                "step.b.alt");
        assertThat(texts.slots().getFirst().context()).hasValue("Scene 1, at the gate");
        assertThat(texts.slots().getFirst().maxLength()).hasValue(80);
        assertThat(texts.mayHold("step.b.alt")).isTrue();
        assertThat(texts.mayHold("step.c.text")).isFalse();
    }

    @Test
    @DisplayName("an element that throws, misses a class, names a foreign slot or one twice is kept, not emptied")
    void brokenElement() {
        final DocumentTexts texts = DocumentTexts.builder()
                .within("a.", inner -> {
                    inner.slot(OwnedSlot.of("a.one"));
                    throw new IllegalStateException("no such step");
                })
                .within("b.", inner -> {
                    throw new NoClassDefFoundError("gone");
                })
                .within("c.", inner -> inner.slot(OwnedSlot.of("d.one")))
                .within("e.", inner -> inner.slot(OwnedSlot.of("e.one")).slot(OwnedSlot.of("e.one")))
                .slot(OwnedSlot.of("f.one")).build();

        assertThat(texts.items().subList(0, 4)).containsExactly(new DocumentTexts.Kept("a."),
                new DocumentTexts.Kept("b."), new DocumentTexts.Kept("c."), new DocumentTexts.Kept("e."));
        assertThat(texts.slots()).extracting(OwnedSlot::name).containsExactly("f.one");
        assertThat(texts.mayHold("a.one")).isTrue();
    }

    @Test
    @DisplayName("a slot twice is refused, because the second line would show the words of the first")
    void twice() {
        final DocumentTexts.Builder builder = DocumentTexts.builder().slot(OwnedSlot.of("a")).slot(OwnedSlot.of("a"));

        assertThatIllegalArgumentException().isThrownBy(builder::build).withMessageContaining("a");
    }

    @Test
    @DisplayName("an answer of a dialog node fits a slot, and a context that is too long is cut instead of refused")
    void limits() {
        final String id = "019a0000-0000-7000-8000-000000000001";

        assertThat(OwnedSlot.of("n." + id + ".a." + id).name()).hasSize(77);
        assertThat(OwnedSlot.of("a").context("x".repeat(5_000)).context().orElseThrow())
                .hasSize(OwnedSlot.MAX_CONTEXT_LENGTH);
        assertThatIllegalArgumentException().isThrownBy(() -> OwnedSlot.of("a").maxLength(0));
        assertThatIllegalArgumentException().isThrownBy(() -> OwnedSlot.of("not a slot"));
    }

    @Test
    @DisplayName("a write can name the string it was pasted from, and its schema says what the codec reads")
    void pasted() {
        final StringRef from = StringRef.of("019a0000-0000-7000-8000-000000000002",
                "019a0000-0000-7000-8000-000000000003");
        final OwnedText.Slot slot = new OwnedText.Slot("a", "Hello", null).copyOf(from);

        assertThat(slot.copy()).isEqualTo(Optional.of(from));
        assertThat(RecordSchemas.derive(OwnedText.class).toString()).contains(StringRef.SCHEMA.toString());
        assertThat(StringRef.CODEC.encodeStart(JsonNodeOps.INSTANCE, from).getOrThrow(AssertionError::new)
                .propertyNames()).containsExactlyInAnyOrderElementsOf(List.of("table", "entry"));
        assertThat(StringRef.SCHEMA.get("properties").propertyNames())
                .containsExactlyInAnyOrderElementsOf(List.of("table", "entry"));
    }
}
