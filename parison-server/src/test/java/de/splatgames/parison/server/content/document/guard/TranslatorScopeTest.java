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

package de.splatgames.parison.server.content.document.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.guard.lingo.LingoModule;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.parts.PartedDocument;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionDraft;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import de.splatgames.parison.server.content.suggestion.service.SuggestionStatus;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * A translator who may change only Japanese can never store another language, through any path that writes a module
 * document: the whole save over HTTP, a save of parts, a restore of a whole document or of parts, and an import, as
 * herself and through her agent. A refused write stores nothing and names exactly the refused places.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslatorScopeTest extends LingoServer {

    /**
     * The document service every path ends in.
     */
    @Autowired
    private DocumentService documents;

    /**
     * The suggestions agents make.
     */
    @Autowired
    private Suggestions suggestions;

    /**
     * Creates the test class.
     */
    TranslatorScopeTest() {
        // JUnit instantiates it.
    }

    /**
     * Creates the people and the project, and narrows the translator to Japanese.
     */
    @BeforeEach
    void translatorForJapanese() {
        this.start();
        this.narrow(List.of("ja"));
    }

    @Test
    @DisplayName("a whole save over HTTP stores her Japanese and refuses German with the refused path, storing nothing")
    void wholeSaveOverHttp() {
        final DocumentEntity table = this.table(table("Greetings", Map.of("en", "Hello", "de", "Hallo", "ja", "")));
        final String content = this.project + "/documents/" + table.id() + "/content";

        final HttpTestClient.Answer stored = this.translator.send("PUT", content, HttpTestClient.json(Map.of(
                "content", content(table("Greetings", Map.of("en", "Hello", "de", "Hallo", "ja", "こんにちは"))),
                "version", table.version(), "dataVersion", 1)));
        assertThat(stored.status()).as(stored.body()).isEqualTo(200);
        final long version = this.documents.read(this.projectId, table.id(), this.olga()).document().version();

        final HttpTestClient.Answer refused = this.translator.send("PUT", content, HttpTestClient.json(Map.of(
                "content", content(table("Grüße", Map.of("en", "Hello", "de", "Servus", "ja", "やあ"))),
                "version", version, "dataVersion", 1)));
        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.contentType()).startsWith("application/problem+json");
        final JsonNode problem = refused.tree();
        assertThat(problem.get("type").stringValue()).isEqualTo("urn:parison:problem:write-refused");
        assertThat(problem.get("refused").size()).as("only German is refused; the title and Japanese are not")
                .isEqualTo(1);
        assertThat(problem.get("refused").get(0).get("path").stringValue()).isEqualTo("/entries/{e0}/texts/de");

        final DocumentContent after = this.documents.read(this.projectId, table.id(), this.olga());
        assertThat(after.document().version()).as("nothing stored").isEqualTo(version);
        assertThat(after.content()).isEqualTo(content(table("Greetings", Map.of("en", "Hello", "de", "Hallo", "ja",
                "こんにちは"))));
    }

    @Test
    @DisplayName("adding or removing an entry touches every language, so she may not")
    void entriesAreWholeLanguageChanges() {
        final DocumentEntity table = this.table(table("Greetings", Map.of("en", "Hello", "ja", "")));
        assertThatThrownBy(() -> this.documents.replace(this.projectId, table.id(), content(table("Greetings",
                Map.of("en", "Hello", "ja", ""), Map.of("ja", "新しい"))), 1, table.version(), this.aiko()))
                .isInstanceOfSatisfying(WriteRefused.class, refusal -> assertThat(refusal.refused())
                        .contains(new DocumentChange.Leaf(DocumentPath.parse("/entries/{e1}/id"))));
        assertThatThrownBy(() -> this.documents.replace(this.projectId, table.id(), content(table("Greetings")), 1,
                table.version(), this.aiko())).isInstanceOf(WriteRefused.class);
        assertThat(this.documents.read(this.projectId, table.id(), this.olga()).document().version())
                .isEqualTo(table.version());
    }

    @Test
    @DisplayName("a save of parts stores her Japanese lines and refuses German ones, naming the part")
    void partsSave() {
        final DocumentEntity sheet = this.sheet();
        final PartedDocument.Saved saved = this.documents.saveParts(this.projectId, sheet.id(), save(
                "lines/ja/1", 0, "こんにちは"), ContentChangeKind.EDIT, this.aiko());
        assertThat(saved.document().version()).isGreaterThan(sheet.version());

        assertThatThrownBy(() -> this.documents.saveParts(this.projectId, sheet.id(), save("lines/de/1", 0, "Hallo"),
                ContentChangeKind.EDIT, this.aiko())).isInstanceOfSatisfying(WriteRefused.class, refusal ->
                assertThat(refusal.refused()).containsExactly(new DocumentChange.Part(PartKey.of("lines/de/1"),
                        null)));
        assertThat(this.keys(sheet.id())).containsExactly("lines/ja/1");
    }

    @Test
    @DisplayName("restoring a whole document or its parts may not bring back another language")
    void restores() {
        final DocumentEntity table = this.table(table("Greetings", Map.of("de", "Hallo", "ja", "")));
        final DocumentContent changed = this.documents.replace(this.projectId, table.id(), content(table("Greetings",
                Map.of("de", "Servus", "ja", ""))), 1, table.version(), this.olga());
        assertThatThrownBy(() -> this.documents.replace(this.projectId, table.id(), content(table("Greetings",
                Map.of("de", "Hallo", "ja", ""))), 1, changed.document().version(), ContentChangeKind.RESTORE, false,
                null, null, this.aiko())).isInstanceOf(WriteRefused.class);

        final DocumentEntity sheet = this.sheet();
        final Instant before = this.documents.saveParts(this.projectId, sheet.id(), save("lines/ja/1", 0, "古い"),
                ContentChangeKind.EDIT, this.olga()).document().updatedAt();
        this.documents.saveParts(this.projectId, sheet.id(), save("lines/de/1", 0, "Hallo"), ContentChangeKind.EDIT,
                this.olga());
        assertThatThrownBy(() -> this.documents.restoreParts(this.projectId, sheet.id(), before, null, this.aiko()))
                .as("the whole restore would remove a German part").isInstanceOfSatisfying(WriteRefused.class,
                        refusal -> assertThat(refusal.refused()).containsExactly(new DocumentChange.Part(
                                PartKey.of("lines/de/1"), null)));
        assertThat(this.keys(sheet.id())).containsExactly("lines/de/1", "lines/ja/1");
        this.documents.restoreParts(this.projectId, sheet.id(), before, "lines/ja/1", this.aiko());
    }

    @Test
    @DisplayName("an import may bring a document only when every value it holds is hers to change")
    void imports() {
        assertThatThrownBy(() -> this.importTable(table("Imported", Map.of("en", "Hello")), this.aiko()))
                .isInstanceOf(WriteRefused.class);
        assertThat(this.documents.list(this.projectId, this.olga())).isEmpty();
        assertThat(this.importTable(table("Empty"), this.aiko()).name()).isEqualTo("Empty");
    }

    @Test
    @DisplayName("her agent is held to her languages and to its own grant, on every path")
    void agent() {
        final DocumentEntity table = this.table(table("Greetings", Map.of("de", "Hallo", "ja", "")));
        final Actor unlimited = this.agent(null);
        assertThatThrownBy(() -> this.asAgent(unlimited, () -> this.documents.replace(this.projectId, table.id(),
                content(table("Greetings", Map.of("de", "Servus", "ja", ""))), 1, table.version(), this.aiko())))
                .as("an agent is never wider than its person").isInstanceOf(WriteRefused.class);

        this.narrow(null);
        final Actor japanese = this.agent(List.of("ja"));
        assertThatThrownBy(() -> this.asAgent(japanese, () -> this.documents.replace(this.projectId, table.id(),
                content(table("Greetings", Map.of("de", "Servus", "ja", ""))), 1, table.version(), this.aiko())))
                .as("the grant narrows the agent below its person").isInstanceOf(WriteRefused.class);
        final DocumentContent stored = this.asAgent(japanese, () -> this.documents.replace(this.projectId,
                table.id(), content(table("Greetings", Map.of("de", "Hallo", "ja", "やあ"))), 1, table.version(),
                this.aiko()));
        assertThat(stored.content()).isEqualTo(content(table("Greetings", Map.of("de", "Hallo", "ja", "やあ"))));
        assertThat(this.documents.replace(this.projectId, table.id(), content(table("Greetings", Map.of("de",
                "Servus", "ja", "やあ"))), 1, stored.document().version(), this.aiko()).content().get("entries")
                .get(0).get("texts").get("de").stringValue()).as("she herself is no longer narrowed").isEqualTo(
                "Servus");

        final DocumentEntity sheet = this.sheet();
        assertThatThrownBy(() -> this.asAgent(japanese, () -> this.documents.saveParts(this.projectId, sheet.id(),
                save("lines/en/1", 0, "Hello"), ContentChangeKind.EDIT, this.aiko())))
                .isInstanceOf(WriteRefused.class);
        assertThatThrownBy(() -> this.asAgent(japanese, () -> this.importTable(table("Imported", Map.of("en",
                "Hello")), this.aiko()))).isInstanceOf(WriteRefused.class);
        assertThat(this.keys(sheet.id())).isEmpty();
    }

    @Test
    @DisplayName("her agent cannot suggest outside its languages either, while its Japanese suggestions wait as usual")
    void agentSuggestionsKeepToItsLanguages() {
        this.narrow(null);
        final DocumentEntity table = this.table(table("Greetings", Map.of("de", "Hallo", "ja", "")));
        final Actor japanese = this.agent(List.of("ja"));

        for (final String path : List.of("/entries/{e0}/texts/de", "/entries/{e0}/id")) {
            assertThatThrownBy(() -> this.suggestions.propose(japanese, new SuggestionDraft(this.projectId,
                    table.id(), SuggestionKind.PATH, JsonNodeFactory.instance.objectNode().put("path", path),
                    JsonNodeFactory.instance.stringNode("Hallo"), JsonNodeFactory.instance.stringNode("Servus"),
                    null))).as(path).isInstanceOf(ApiException.class)
                    .satisfies(refused -> assertThat(((ApiException) refused).status().value()).isEqualTo(403));
        }
        final Suggestion waiting = this.suggestions.propose(japanese, new SuggestionDraft(this.projectId,
                table.id(), SuggestionKind.PATH, JsonNodeFactory.instance.objectNode().put("path",
                "/entries/{e0}/texts/ja"), JsonNodeFactory.instance.stringNode(""),
                JsonNodeFactory.instance.stringNode("やあ"), null));

        assertThat(waiting.status()).isEqualTo(SuggestionStatus.OPEN);
        assertThat(this.suggestions.open(Actor.of(this.olga()), this.projectId, table.id())).extracting(
                found -> found.target().path("path").asString()).containsExactly("/entries/{e0}/texts/ja");
    }

    @Test
    @DisplayName("without rules nothing is refused: the owner and an unnarrowed editor store every language")
    void withoutRulesNothingChanges() {
        this.narrow(null);
        final DocumentEntity table = this.table(table("Greetings", Map.of("de", "Hallo")));
        final DocumentContent stored = this.documents.replace(this.projectId, table.id(), content(table("Grüße",
                Map.of("de", "Servus", "en", "Hi"), Map.of("fr", "Salut"))), 1, table.version(), this.aiko());
        assertThat(stored.content().get("entries").size()).isEqualTo(2);
        final DocumentEntity sheet = this.sheet();
        this.documents.saveParts(this.projectId, sheet.id(), save("lines/de/1", 0, "Hallo"), ContentChangeKind.EDIT,
                this.aiko());
        assertThat(this.keys(sheet.id())).containsExactly("lines/de/1");
    }

    /**
     * Runs a call as an agent.
     *
     * @param <T>   the result's type
     * @param agent the agent
     * @param call  the call
     * @return the result
     */
    @NotNull
    private <T> T asAgent(@NotNull final Actor agent, @NotNull final java.util.function.Supplier<T> call) {
        return ActingAs.call(agent, call::get);
    }

    /**
     * Creates a table as the owner and stores its content.
     *
     * @param table the content
     * @return the stored document
     */
    @NotNull
    private DocumentEntity table(@NotNull final LingoModule.Table table) {
        final UserEntity olga = this.olga();
        final DocumentEntity created = this.documents.create(this.projectId, LingoModule.ID.value(), "table",
                "Table " + UUID.randomUUID().toString().substring(0, 4), olga);
        return this.documents.replace(this.projectId, created.id(), content(table), 1, created.version(), olga)
                .document();
    }

    /**
     * Creates a sheet as the owner.
     *
     * @return the document
     */
    @NotNull
    private DocumentEntity sheet() {
        return this.documents.create(this.projectId, LingoModule.ID.value(), "sheet", "Sheet "
                + UUID.randomUUID().toString().substring(0, 4), this.olga());
    }

    /**
     * Imports a table, as an archive import does.
     *
     * @param table the content
     * @param user  who imports
     * @return the new document
     */
    @NotNull
    private DocumentEntity importTable(@NotNull final LingoModule.Table table, @NotNull final UserEntity user) {
        return this.documents.createWithContent(this.projectId, null, null, LingoModule.ID.value(), "table",
                table.title(), 1, content(table), Map.of(), Map.of(), Map.of(), lost -> { }, user);
    }

    /**
     * Lists the parts of a sheet.
     *
     * @param sheet the sheet
     * @return the part keys
     */
    @NotNull
    private List<String> keys(@NotNull final UUID sheet) {
        return this.documents.partIndex(this.projectId, sheet, null, null, this.olga()).parts().stream()
                .map(PartedDocument.Part::key).toList();
    }

    /**
     * Describes a save of one line part.
     *
     * @param key  the part's key
     * @param base the revision it is based on
     * @param line the one line it holds
     * @return the save
     */
    @NotNull
    private static PartedDocument.Save save(@NotNull final String key, final long base, @NotNull final String line) {
        final ObjectNode part = JsonNodeFactory.instance.objectNode();
        part.putArray("texts").add(line);
        return new PartedDocument.Save(1, null, List.of(new PartedDocument.PartChange(key, part, base)), null);
    }
}
