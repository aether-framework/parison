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

package de.splatgames.parison.translation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceFailure;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.StringStatus;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import de.splatgames.parison.translation.api.owned.AsideReason;
import de.splatgames.parison.translation.table.TranslationTable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests Translation's service {@link TranslationApi#STRINGS} and the contributions other modules keep on entries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationStringsTest {

    /**
     * Reads the JSON of the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The calling test module.
     */
    private static final ModuleId CAST = ModuleId.of("acme.cast");

    /**
     * The calling module's payload type.
     */
    private static final PayloadType LINE = PayloadType.of(CAST, "line");

    /**
     * Another module's payload type.
     */
    private static final PayloadType TAKE = PayloadType.of(ModuleId.of("acme.voices"), "take");

    @Test
    @DisplayName("Translation publishes the service in version 1.0")
    void publishesTheService() {
        final ModuleDefinition translation = ModuleDefinition.of(new TranslationModule());

        assertThat(translation.services()).singleElement().satisfies(service -> {
            assertThat(service.ref().id()).isEqualTo("core.translation/strings@1");
            assertThat(service.version()).hasToString("1.0.0");
        });
        assertThat(translation.apiPackages()).containsExactly("de.splatgames.parison.translation.api");
    }

    @Test
    @DisplayName("finds a key in every visible table, by table name, with its source text and each language's state")
    void findsKeys() {
        final TranslationStrings strings = strings(List.of(document("02", "Villagers", table("Hi", "Hallo")),
                document("01", "Harbor", table("Ahoy", ""))));

        final List<StringInfo> found = strings.find("greeting");

        assertThat(found).containsExactly(
                new StringInfo("01", "Harbor", "019a0000-0000-7000-8000-000000000001", "greeting", "en",
                        Optional.of("Ahoy"), Map.of("de", StringStatus.MISSING)),
                new StringInfo("02", "Villagers", "019a0000-0000-7000-8000-000000000001", "greeting", "en",
                        Optional.of("Hi"), Map.of("de", StringStatus.DONE)));
        assertThat(strings.find("farewell")).isEmpty();
        assertThat(strings.string("02", "019a0000-0000-7000-8000-000000000001")).contains(found.get(1));
        assertThat(strings.string("02", "019a0000-0000-7000-8000-000000000009")).isEmpty();
        assertThat(strings.string("03", "019a0000-0000-7000-8000-000000000001")).isEmpty();
    }

    @Test
    @DisplayName("hands out a string's text in every language that has one, the source language included")
    void handsOutTexts() {
        final TranslationStrings strings = strings(List.of(document("02", "Villagers", table("Hi", "Hallo")),
                document("01", "Harbor", table("Ahoy", ""))));

        assertThat(strings.texts("02", "019a0000-0000-7000-8000-000000000001"))
                .containsExactlyInAnyOrderEntriesOf(Map.of("en", "Hi", "de", "Hallo"));
        assertThat(strings.texts("01", "019a0000-0000-7000-8000-000000000001"))
                .containsExactlyInAnyOrderEntriesOf(Map.of("en", "Ahoy"));
        assertThat(strings.texts("02", "019a0000-0000-7000-8000-000000000009")).isEmpty();
        assertThat(strings(List.of()).texts("02", "019a0000-0000-7000-8000-000000000001")).isEmpty();
    }

    @Test
    @DisplayName("a module gets every text it owns in its document, joined over tables, and no other text")
    void handsOutOwnedTexts() {
        final OwnerRef line = OwnerRef.of("d1", "n.a", CAST);
        final TranslationStrings strings = strings(List.of(
                document("01", "Harbor", owned(table("Ahoy", ""), new TranslationTable.Owner(line))),
                document("02", "More", owned(table("Hi", "Hallo"), new TranslationTable.Owner(line))),
                document("03", "Empty", owned(table("", ""),
                        new TranslationTable.Owner(OwnerRef.of("d1", "n.b", CAST)))),
                document("04", "Other", owned(table("No", ""),
                        new TranslationTable.Owner(OwnerRef.of("d2", "n.c", CAST)))),
                document("05", "Foreign", owned(table("No", ""),
                        new TranslationTable.Owner(OwnerRef.of("d1", "n.d", ModuleId.of("acme.other"))))),
                document("06", "Aside", owned(table("No", ""), new TranslationTable.Owner(
                        OwnerRef.of("d1", "n.e", CAST), Set.of(AsideReason.OWNER_TRASHED)))),
                document("07", "Free", table("No", ""))));

        assertThat(strings.owned(DocumentRef.of("d1"))).contains(Map.of("n.a", Map.of("en", "Ahoy", "de", "Hallo"),
                "n.b", Map.of()));
        assertThat(strings.owned(DocumentRef.of("d3"))).contains(Map.of());
        assertThat(strings.ownedTwice(DocumentRef.of("d1"))).contains(Set.of("n.a"));
        assertThat(strings.ownedTwice(DocumentRef.of("d3"))).contains(Set.of());
    }

    @Test
    @DisplayName("where a document's texts are held is Parison's answer for the tables, which the service hands on")
    void tellsWhereOwnedTextsAreHeld() {
        final List<ServiceFailure> failures = new ArrayList<>();
        final ServiceCall hidden = ServiceCall.of("project-1", new ServiceCaller("person-1", CAST),
                ProjectDocuments.of(List.of())).withElsewhere(HeldElsewhere.HIDDEN);
        final TranslationStrings strings = Services.of(hidden, ModuleDefinition.of(new TranslationModule())
                .services(), failures::add).find(TranslationApi.STRINGS, "^1.0").orElseThrow();

        assertThat(strings.ownedHeld(DocumentRef.of("d1"))).contains(HeldElsewhere.HIDDEN);
        assertThat(failures).isEmpty();
        assertThat(strings(List.of()).ownedHeld(DocumentRef.of("d1"))).contains(HeldElsewhere.NOWHERE);
    }

    /**
     * Gives the only string of a table an owner.
     *
     * @param table the table
     * @param owner the owner
     * @return the table with the owned string
     */
    @NotNull
    private static TranslationTable owned(@NotNull final TranslationTable table,
                                          @NotNull final TranslationTable.Owner owner) {
        return table.withEntries(List.of(table.entries().getFirst().withOwner(Optional.of(owner))));
    }

    @Test
    @DisplayName("a table the call does not list is never found, so a hidden table behaves as a missing one")
    void hidesWhatTheCallDoesNotList() {
        final TranslationStrings visible = strings(List.of(document("01", "Harbor", table("Ahoy", ""))));
        final TranslationStrings none = strings(List.of());

        assertThat(visible.find("greeting")).hasSize(1);
        assertThat(none.find("greeting")).isEmpty();
        assertThat(none.string("01", "019a0000-0000-7000-8000-000000000001")).isEmpty();
        assertThat(none.payload("01", "019a0000-0000-7000-8000-000000000001", LINE)).isEmpty();
    }

    @Test
    @DisplayName("hands a module only its own payloads")
    void handsOutOwnPayloads() {
        final ContributedPayload line = new ContributedPayload(LINE, new DataVersion(2), json("{\"mood\":\"calm\"}"));
        final ContributedPayload take = new ContributedPayload(TAKE, new DataVersion(1), json("\"a.ogg\""));
        final TranslationTable table = table("Hi", "Hallo");
        final TranslationTable withPayloads = table.withEntries(List.of(table.entries().getFirst()
                .withContributions(List.of(line, take))));
        final TranslationStrings strings = strings(List.of(document("01", "Harbor", withPayloads)));

        assertThat(strings.payload("01", "019a0000-0000-7000-8000-000000000001", LINE)).contains(line);
        assertThat(strings.payload("01", "019a0000-0000-7000-8000-000000000001", TAKE)).isEmpty();
        assertThat(strings.payload("01", "019a0000-0000-7000-8000-000000000001", PayloadType.of(CAST, "other")))
                .isEmpty();
        assertThat(strings.payload("02", "019a0000-0000-7000-8000-000000000001", LINE)).isEmpty();
    }

    @Test
    @DisplayName("an entry stores its contributions after its known fields, keeps them through edits, one per type")
    void storesContributions() {
        final ContributedPayload line = new ContributedPayload(LINE, new DataVersion(2), json("{\"mood\":\"calm\"}"));
        final TranslationTable.Entry entry = table("Hi", "Hallo").entries().getFirst()
                .withContributions(List.of(line));

        final JsonNode stored = TranslationTable.CODEC.encodeStart(JsonNodeOps.INSTANCE,
                table("Hi", "Hallo").withEntries(List.of(entry))).getOrThrow(AssertionError::new);

        assertThat(stored.get("entries").get(0).get("contributions").toString()).isEqualTo(
                "[{\"$payload\":\"acme.cast:line\",\"version\":2,\"data\":{\"mood\":\"calm\"}}]");
        assertThat(TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE, stored).getOrThrow(AssertionError::new)
                .entries().getFirst().contributions()).containsExactly(line);
        assertThat(entry.withNote(Optional.of("Greeting")).withSpeaker(Optional.of("Mira"))
                .withTexts(Map.of("en", TranslationTable.Text.of("Hello"))).contributions()).containsExactly(line);
        assertThat(entry.contribution(LINE)).contains(line);
        assertThat(entry.contribution(TAKE)).isEmpty();
        assertThatThrownBy(() -> entry.withContributions(List.of(line, line)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The entry greeting holds two contributions of type acme.cast:line; an entry holds one per "
                        + "type");
    }

    @Test
    @DisplayName("contributions that do not read are kept as they were stored and written back unchanged")
    void keepsUnreadableContributions() {
        for (final String unreadable : List.of(
                "[{\"$payload\":\"acme.cast:line\",\"version\":0,\"data\":{}}]",
                "[{\"$payload\":\"acme.cast:line\",\"version\":1,\"data\":{},\"since\":\"2.0\"}]",
                "[{\"$payload\":\"acme.cast:line\",\"version\":1,\"data\":1},"
                        + "{\"$payload\":\"acme.cast:line\",\"version\":2,\"data\":2}]",
                "{\"acme.cast:line\":1}")) {
            final JsonNode stored = json("{\"sourceLocale\":\"en\",\"locales\":[\"en\"],\"entries\":[{\"id\":"
                    + "\"019a0000-0000-7000-8000-000000000001\",\"key\":\"greeting\",\"texts\":{\"en\":{\"text\":"
                    + "\"Hi\"}},\"contributions\":" + unreadable + "}]}");

            final TranslationTable table = TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE, stored)
                    .getOrThrow(AssertionError::new);

            assertThat(table.entries().getFirst().contributions()).isEmpty();
            assertThat(table.entries().getFirst().unknownFields()).containsOnlyKeys("contributions");
            assertThat(TranslationTable.CODEC.encodeStart(JsonNodeOps.INSTANCE, table).getOrThrow(AssertionError::new))
                    .isEqualTo(stored);
            final ContributedPayload line = new ContributedPayload(LINE, new DataVersion(2), json("{}"));
            assertThat(table.entries().getFirst().withContributions(List.of(line)).unknownFields()).isEmpty();
        }
    }

    @Test
    @DisplayName("a table stored before entries had contributions reads and writes back byte for byte")
    void readsTablesWithoutContributions() throws IOException {
        final ObjectNode golden = (ObjectNode) MAPPER.readTree(
                Files.readString(Path.of(System.getProperty("basedir", "."))
                        .resolve("src/test/resources/contract/table.json")));
        golden.get("entries").forEach(entry -> ((ObjectNode) entry)
                .remove("contributions"));

        final TranslationTable table = TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE, golden)
                .getOrThrow(AssertionError::new);

        assertThat(table.entries()).allSatisfy(entry -> assertThat(entry.contributions()).isEmpty());
        assertThat(TranslationTable.CODEC.encodeStart(JsonNodeOps.INSTANCE, table).getOrThrow(AssertionError::new)
                .toString()).isEqualTo(golden.toString());
    }

    /**
     * Opens Translation's service for one call, as Parison does, and fails the test on any failure of it.
     *
     * @param tables the tables the call lists
     * @return the guarded service
     */
    @NotNull
    private static TranslationStrings strings(@NotNull final List<ProjectDocument<?>> tables) {
        final List<ServiceFailure> failures = new ArrayList<>();
        final ServiceCall call = ServiceCall.of("project-1", new ServiceCaller("person-1", CAST),
                ProjectDocuments.of(tables));
        final TranslationStrings strings = Services.of(call, ModuleDefinition.of(new TranslationModule()).services(),
                failures::add).find(TranslationApi.STRINGS, "^1.0").orElseThrow();
        assertThat(failures).isEmpty();
        return strings;
    }

    /**
     * Returns a table document.
     *
     * @param id    the document id
     * @param name  the document name
     * @param table the content
     * @return the document
     */
    @NotNull
    private static ProjectDocument<?> document(@NotNull final String id,
                                               @NotNull final String name,
                                               @NotNull final TranslationTable table) {
        return new ProjectDocument<>(TranslationModule.TABLE, id, name, table);
    }

    /**
     * Returns a table in English and German with the key {@code greeting}.
     *
     * @param english the English text
     * @param german  the German text, empty for none
     * @return the table
     */
    @NotNull
    private static TranslationTable table(@NotNull final String english, @NotNull final String german) {
        return new TranslationTable("en", List.of("en", "de"), List.of(new TranslationTable.Entry(
                "019a0000-0000-7000-8000-000000000001", "greeting", german.isEmpty()
                ? Fixtures.texts("en", english) : Fixtures.texts("en", english, "de", german), Optional.empty())));
    }

    /**
     * Reads JSON.
     *
     * @param text the JSON
     * @return the tree
     */
    @NotNull
    private static JsonNode json(@NotNull final String text) {
        return MAPPER.readTree(text);
    }
}
