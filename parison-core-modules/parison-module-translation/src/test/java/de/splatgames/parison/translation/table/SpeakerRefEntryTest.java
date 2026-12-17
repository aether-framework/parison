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
package de.splatgames.parison.translation.table;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.translation.Fixtures;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.SpeakerRef;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.UnaryOperator;
import org.assertj.core.groups.Tuple;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the speaker reference of an entry: stored beside the typed speaker, indexed, and never lost by an edit of
 * another field.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SpeakerRefEntryTest {

    /**
     * Reads the JSON of the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The reference of the tests.
     */
    private static final SpeakerRef MIRA = SpeakerRef.of("char-mira");

    @Test
    @DisplayName("an entry stores its speaker reference after its other fields and reads it back")
    void storedForm() {
        final TranslationTable.Entry entry = entry();

        final JsonNode stored = TranslationTable.Entry.CODEC.encodeStart(JsonNodeOps.INSTANCE, entry)
                .getOrThrow(AssertionError::new);

        assertThat(stored.toString()).isEqualTo("{\"id\":\"" + Fixtures.START_ID + "\",\"key\":\"dialogue.hello\","
                + "\"texts\":{\"en\":{\"text\":\"Hello!\"}},\"speaker\":\"Mira\",\"owner\":{\"document\":\"d1\","
                + "\"slot\":\"line\",\"module\":\"core.npc\"},\"speakerRef\":{\"speaker\":{\"document\":"
                + "\"char-mira\"}},\"later\":1}");
        assertThat(TranslationTable.Entry.CODEC.parse(JsonNodeOps.INSTANCE, stored).getOrThrow(AssertionError::new))
                .isEqualTo(entry);
    }

    @Test
    @DisplayName("the reference index finds the speaker of an entry inside a stored table")
    void indexed() {
        final TranslationTable table = Fixtures.table().withEntries(List.of(entry()));
        final JsonNode stored = TranslationTable.CODEC.encodeStart(JsonNodeOps.INSTANCE, table)
                .getOrThrow(AssertionError::new);

        assertThat(References.find(TranslationTable.CODEC, stored).getOrThrow(AssertionError::new))
                .extracting(FoundReference::kind, FoundReference::target, FoundReference::path)
                .contains(Tuple.tuple("core.translation/speaker", "char-mira", "/entries/0/speakerRef"),
                        Tuple.tuple(ReferenceKind.DOCUMENT.id(), "char-mira", "/entries/0/speakerRef/speaker"));
    }

    @Test
    @DisplayName("a speaker reference that is not one fails decoding with a sentence naming the field")
    void brokenReference() {
        final JsonNode stored = MAPPER.readTree("{\"id\":\"" + Fixtures.START_ID + "\",\"key\":\"a\","
                + "\"texts\":{},\"speakerRef\":\"char-mira\"}");

        assertThat(TranslationTable.Entry.CODEC.parse(JsonNodeOps.INSTANCE, stored).error().orElseThrow())
                .contains("speakerRef");
    }

    @Test
    @DisplayName("every edit of another field keeps the speaker reference and the typed speaker")
    void editsKeepTheReference() {
        final TranslationTable.Entry entry = entry();
        final List<UnaryOperator<TranslationTable.Entry>> edits = List.of(
                e -> e.withTexts(Fixtures.texts("en", "Hi!")),
                e -> e.withNote(Optional.of("a note")),
                e -> e.withSpeaker(Optional.of("Mira the Bold")),
                e -> e.withMaxLength(OptionalInt.of(20)),
                e -> e.withEarlierSources(Map.of()),
                e -> e.withContributions(List.of()),
                e -> e.withOwner(Optional.empty()),
                e -> e.withKey("dialogue.hi"));

        for (final UnaryOperator<TranslationTable.Entry> edit : edits) {
            final TranslationTable.Entry edited = edit.apply(entry);
            assertThat(edited.speakerRef()).contains(MIRA);
            assertThat(edited.speaker()).isPresent();
        }
        assertThat(entry.withSpeakerRef(Optional.empty()).speakerRef()).isEmpty();
        assertThat(entry.withSpeakerRef(Optional.empty()).speaker()).contains("Mira");
    }

    @Test
    @DisplayName("entries made with the shorter constructors have no speaker reference")
    void shorterConstructors() {
        final TranslationTable.Entry entry = new TranslationTable.Entry(Fixtures.START_ID, "a", Map.of(),
                Optional.empty(), Optional.of("Mira"), OptionalInt.empty(), Map.of(), Map.of(), List.of(),
                Optional.empty());

        assertThat(entry.speakerRef()).isEmpty();
        assertThat(entry.speaker()).contains("Mira");
    }

    /**
     * Returns an owned entry with a typed speaker, a speaker reference and an unknown field.
     *
     * @return the entry
     */
    @NotNull
    private static TranslationTable.Entry entry() {
        return new TranslationTable.Entry(Fixtures.START_ID, "dialogue.hello", Fixtures.texts("en", "Hello!"),
                Optional.empty(), Optional.of("Mira"), OptionalInt.empty(), Map.of(),
                Map.of("later", MAPPER.readTree("1")), List.of(),
                Optional.of(new TranslationTable.Owner(OwnerRef.of("d1", "line", ModuleId.of("core.npc")))),
                Optional.of(MIRA));
    }
}
