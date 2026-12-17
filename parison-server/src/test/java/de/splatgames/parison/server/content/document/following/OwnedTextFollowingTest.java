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

package de.splatgames.parison.server.content.document.following;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.suggestion.service.AcceptOutcome;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionDraft;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Shows on a running server that the texts a document owns in a translation table follow the document, whoever writes
 * it, and that no text anybody typed is lost when its line is deleted at the same moment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedTextFollowingTest extends StageServer {

    /**
     * The directory with the modules' jars.
     */
    @NotNull
    private static final Path MODULES = StageFixture.build("owned-following-" + System.getProperty(
            "parison.test.fork", "1"));

    /**
     * The agent connections the server knows.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * Keeps and decides suggestions.
     */
    @Autowired
    private Suggestions suggestions;

    /**
     * Creates the test.
     */
    OwnedTextFollowingTest() {
        // Nothing to initialize.
    }

    /**
     * Points the server at the modules.
     *
     * @param registry the registry
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
        // These tests are about what follows, not about how long it may take on a busy machine.
        registry.add("parison.following.budget", () -> "20s");
    }

    /**
     * One person types into a line while a colleague deletes the line, or the block it stands in, in either order.
     *
     * @param order which of the two is stored first, and what is deleted
     */
    @ParameterizedTest
    @ValueSource(strings = {"line, delete first", "line, type first", "block, delete first", "block, type first"})
    @DisplayName("a text typed into a line a colleague deletes is kept aside and comes back whole with the line")
    void typingWhileDeleting(@NotNull final String order) {
        final ObjectNode before = block("b", "1", "2");
        final String scene = this.scene("Harbor", say("a", "calm"), before, say("z", "end"));
        this.write(scene, "s.a.text", "Wait.", "s.b.l.1", "Who is there?", "s.b.l.2", "Nobody.");
        this.translate("s.b.l.1", "Wer da?");

        final Runnable delete = () -> assertThat(this.edit(this.mira, scene, order.startsWith("line")
                ? steps -> steps.stream().map(step -> "b".equals(step.get("id").stringValue()) ? block("b", "2") : step)
                        .toList() : without("b"))).isTrue();
        final Runnable type = () -> {
            final HttpTestClient.Answer typed = this.type(this.olga, scene, "s.b.l.1", "Who is there, at this hour?",
                    "Who is there?");
            assertThat(typed.status()).as("typed text is never refused because its line is gone: " + typed.body())
                    .isEqualTo(200);
        };
        (order.endsWith("delete first") ? List.of(delete, type) : List.of(type, delete)).forEach(Runnable::run);

        assertThat(this.active(scene)).as("a deleted line is not in the game").doesNotContainKey("s.b.l.1");
        assertThat(this.rows(scene).get("s.b.l.1")).as("the typed words").extracting(Row::text, Row::aside)
                .containsExactly("Who is there, at this hour?", "slot-gone");
        assertThat(this.differences(scene)).isEmpty();

        this.edit(this.olga, scene, steps -> with(before, 1).apply(without("b").apply(steps)));
        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait."),
                Map.entry("s.b.l.1", "Who is there, at this hour?"), Map.entry("s.b.l.2", "Nobody."));
        assertThat(this.translation("s.b.l.1")).as("the translation came back as well").isEqualTo("Wer da?");
        assertThat(this.differences(scene)).isEmpty();
    }

    @Test
    @DisplayName("a new line's row knows its note, speaker, limit and place from the first word on, and keeps up")
    void newLineHasItsContext() {
        final String speaker = this.scene("Mira");
        final ObjectNode asked = say("b", "whispers");
        asked.putObject("speaker").put("document", speaker);
        final String scene = this.scene("Harbor", say("a", "calm"), asked, say("c", "end"));
        assertThat(this.hasTable()).as("a line nobody has written yet has no row").isFalse();
        this.write(scene, "s.c.text", "Good night.", "s.b.text", "Who is there?");
        assertThat(this.rows(scene)).containsExactly(
                Map.entry("s.b.text", new Row("Who is there?", "whispers", speaker, 200, "")),
                Map.entry("s.c.text", new Row("Good night.", "end", "", 200, "")));

        this.save(scene, say("c", "shouts"), say("b", "whispers"));
        assertThat(this.rows(scene)).containsExactly(
                Map.entry("s.c.text", new Row("Good night.", "shouts", "", 200, "")),
                Map.entry("s.b.text", new Row("Who is there?", "whispers", "", 200, "")));
    }

    @Test
    @DisplayName("a line deleted before its scene went to the trash is still deleted when the scene comes back")
    void deletedLineStaysDeletedAfterRestore() {
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"));
        this.write(scene, "s.a.text", "Wait.", "s.b.text", "Go.");
        this.save(scene, say("a", "calm"));
        final String deletion = this.trash(scene);
        this.settle();
        assertThat(this.rows(scene).values()).extracting(Row::aside)
                .containsExactly("owner-trashed", "owner-trashed,slot-gone");

        final HttpTestClient.Answer undone = this.olga.send("POST", this.project + "/entries/deletions/" + deletion
                + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        this.settle();
        assertThat(this.rows(scene).values()).extracting(Row::aside).containsExactly("", "slot-gone");
        this.save(scene, say("a", "calm"), say("b", "end"));
        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait."), Map.entry("s.b.text", "Go."));
    }

    @Test
    @DisplayName("without the add-on that knows a step, or when its texts cannot be named, its rows stay as they are")
    void missingAddOnKeepsItsTexts() {
        System.setProperty(StageFixture.INSTALLED, "true");
        final ObjectNode call = step("p", StageFixture.ADD_ON, "on the phone");
        final String scene = this.scene("Harbor", say("a", "calm"), call, say("z", "end"));
        this.write(scene, "s.a.text", "Wait.", "s.p.text", "Hello?", "s.z.text", "Go.");
        final Row phoned = new Row("Hello?", "on the phone", "", 200, "");
        assertThat(this.rows(scene)).containsEntry("s.p.text", phoned);

        System.clearProperty(StageFixture.INSTALLED);
        this.save(scene, say("z", "end"), call);
        assertThat(this.rows(scene)).as("an unknown step").containsEntry("s.p.text", phoned);
        this.save(scene, say("z", "late"), step("p", "broken", "unreadable"));
        assertThat(this.rows(scene)).as("a step that fails").containsEntry("s.p.text", phoned);
        assertThat(this.rows(scene).get("s.z.text").context()).as("the other steps follow").isEqualTo("late");
        assertThat(this.rows(scene).get("s.a.text").aside()).isEqualTo("slot-gone");

        this.save(scene, say("z", "late"));
        assertThat(this.rows(scene).get("s.p.text").aside()).as("the unknown step itself was deleted")
                .isEqualTo("slot-gone");
    }

    @Test
    @DisplayName("an imported scene with a long past keeps its rows in step from the first save on")
    void importStartsFresh() {
        final String scene = this.scene("Harbor");
        for (int save = 0; save < 57; save++) {
            this.save(scene, say("a", "take " + save), say("b", "end"));
        }
        this.write(scene, "s.a.text", "Wait.", "s.b.text", "Go.");
        this.settle();
        assertThat(this.version(scene)).isGreaterThanOrEqualTo(57);

        final String copy = this.imported(scene);
        assertThat(this.active(copy)).containsValues("Wait.", "Go.");
        assertThat(this.differences(copy)).as("after the import").isEmpty();
        this.save(copy, say("a", "first take of the copy"));
        assertThat(this.rows(copy)).containsExactly(
                Map.entry("s.a.text", new Row("Wait.", "first take of the copy", "", 200, "")),
                Map.entry("s.b.text", new Row("Go.", "end", "", 200, "slot-gone")));
        assertThat(this.debts()).isZero();
    }

    @Test
    @DisplayName("the rows follow whoever writes the scene: an agent, a restore, a suggestion, an import, a closed tab")
    void everyWriterFollows() {
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"));
        this.write(scene, "s.a.text", "Wait.", "s.b.text", "Go.");
        final AgentRef agent = this.agent();

        final Actor acting = new Actor(this.account, agent.withCall(UUID.randomUUID()));
        ActingAs.run(acting, () -> this.store(scene, ContentChangeKind.EDIT, say("b", "by the agent")));
        assertThat(this.active(scene)).as("an agent deleted a line").containsExactly(Map.entry("s.b.text", "Go."));
        assertThat(this.differences(scene)).isEmpty();

        this.store(scene, ContentChangeKind.RESTORE, say("a", "calm"), say("b", "end"));
        assertThat(this.active(scene)).as("a restore from the history").containsOnlyKeys("s.a.text", "s.b.text");
        assertThat(this.differences(scene)).isEmpty();

        final Suggestion suggestion = this.suggestions.propose(acting, new SuggestionDraft(this.projectId,
                UUID.fromString(scene), SuggestionKind.PATH, JSON.createObjectNode().put("path", "/steps/{a}/note"),
                JSON.getNodeFactory().stringNode("calm"), JSON.getNodeFactory().stringNode("excited"), null));
        assertThat(this.suggestions.accept(Actor.of(this.account), suggestion.id()).outcome())
                .isEqualTo(AcceptOutcome.ACCEPTED);
        assertThat(this.rows(scene).get("s.a.text").context()).as("an accepted suggestion").isEqualTo("excited");
        assertThat(this.differences(scene)).isEmpty();

        this.holding(this.table(), () -> this.save(scene, say("b", "the last save before the tab was closed")));
        this.settle();
        assertThat(this.active(scene)).as("a save nobody came back to").containsExactly(Map.entry("s.b.text", "Go."));
        assertThat(this.differences(scene)).isEmpty();
        assertThat(this.debts()).isZero();

        final String copy = this.imported(scene);
        assertThat(this.active(copy)).as("an import").containsExactly(Map.entry("s.b.text", "Go."));
        assertThat(this.differences(copy)).isEmpty();
    }

    @Test
    @DisplayName("the first text of a line deleted meanwhile is stored aside, and is there when the line comes back")
    void lateTextOfADeletedStep() {
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"));
        this.write(scene, "s.a.text", "Wait.");
        this.save(scene, say("a", "calm"));
        final HttpTestClient.Answer late = this.type(this.mira, scene, "s.b.text", "Go now!", "");
        assertThat(late.status()).as(late.body()).isEqualTo(200);
        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait."));
        assertThat(this.rows(scene).get("s.b.text")).extracting(Row::text, Row::aside)
                .containsExactly("Go now!", "slot-gone");

        this.save(scene, say("a", "calm"), say("b", "end"));
        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait."),
                Map.entry("s.b.text", "Go now!"));
        assertThat(this.differences(scene)).isEmpty();
    }

    @Test
    @DisplayName("a scene gone for good leaves no work behind, and its words stay readable outside the game")
    void purgedSceneLeavesNoWork() {
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"));
        final String other = this.scene("Cliff", say("a", "wind"));
        this.write(scene, "s.a.text", "Wait.", "s.b.text", "Go.");
        this.write(other, "s.a.text", "Hold on.");
        this.trash(scene);

        this.clock.advance(Duration.ofDays(2));
        this.olga = new HttpTestClient(this.port).login(this.account.username());
        this.trash(this.scene("Attic"));
        this.settle();

        assertThat(this.active(scene)).isEmpty();
        assertThat(this.rows(scene).values()).extracting(Row::text).containsExactly("Wait.", "Go.");
        assertThat(this.rows(scene).values()).extracting(Row::aside).containsOnly("owner-removed,owner-trashed");
        assertThat(this.active(other)).containsExactly(Map.entry("s.a.text", "Hold on."));
        assertThat(this.debts()).as("work left behind").isZero();
        this.save(other, say("a", "storm"));
        assertThat(this.differences(other)).isEmpty();
    }

    /**
     * Stores steps as something other than a person's save does.
     *
     * @param scene the scene
     * @param kind  what writes
     * @param steps the steps
     */
    private void store(@NotNull final String scene, @NotNull final ContentChangeKind kind,
                       @NotNull final ObjectNode... steps) {
        this.documents.replace(this.projectId, UUID.fromString(scene), content(steps), 1, this.version(scene), kind,
                false, null, null, this.account);
    }

    /**
     * Moves a scene to the trash.
     *
     * @param scene the scene
     * @return the deletion, to take it back
     */
    @NotNull
    private String trash(@NotNull final String scene) {
        final HttpTestClient.Answer deleted = this.olga.send("DELETE", this.project + "/documents/" + scene
                + "?version=" + this.version(scene), null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        return deleted.tree().get("deletion").stringValue();
    }

    /**
     * Exports the project, imports it as a new one and works there from now on.
     *
     * @param scene a scene of the project
     * @return the copy of the scene
     */
    @NotNull
    private String imported(@NotNull final String scene) {
        final String name = this.jdbc.queryForObject("select name from document where id = :id", Map.of("id",
                UUID.fromString(scene)), String.class);
        final byte[] archive = this.olga.download("POST", this.project + "/export", null).body();
        final HttpTestClient.Answer imported = this.olga.upload("/api/v1/projects/import?name=Copy"
                + UUID.randomUUID(), "application/zip", archive);
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        this.use(imported.location());
        return this.jdbc.queryForList("select id from document where project_id = :project and name = :name and "
                + "type_name = 'scene'", Map.of("project", this.projectId, "name", name), UUID.class).getFirst()
                .toString();
    }

    /**
     * Returns whether the project has a translation table.
     *
     * @return {@code true} if it has
     */
    private boolean hasTable() {
        return !this.jdbc.queryForList("select id from document where project_id = :project and module_id = "
                + "'core.translation'", Map.of("project", this.projectId), UUID.class).isEmpty();
    }

    /**
     * Connects an agent that acts for the owner.
     *
     * @return the agent
     */
    @NotNull
    private AgentRef agent() {
        this.jdbc.update("delete from server_setting where name = 'agents.enabled'", Map.of());
        this.jdbc.update("insert into server_setting (name, setting_value, updated_at) values ('agents.enabled', "
                + "'true', current_timestamp)", Map.of());
        final AgentConnection connection = this.connections.connect(new ConnectionRequest(this.account.id(),
                "test-client", "Claude", "claude.ai", "Claude", false, AgentMode.ACCEPT_ALL, new ConnectionGrant(
                List.of(new ProjectGrant(this.projectId.toString(), Optional.empty(), Optional.empty(),
                        Map.of(StageFixture.ID, new ModuleGrant(List.of(), List.of(Action.READ, Action.ADD,
                                Action.CHANGE, Action.DELETE), Map.of(), false)), false)))));
        return new AgentRef(connection.id(), "Claude", false, "test-client", null);
    }

    /**
     * Translates a row into German, as a translator does in the table.
     *
     * @param slot the row's slot
     * @param text the translation
     */
    private void translate(@NotNull final String slot, @NotNull final String text) {
        final JsonNode read = this.olga.send("GET", this.project + "/documents/" + this.table(), null).tree();
        final ObjectNode content = (ObjectNode) read.get("content").deepCopy();
        final List<String> locales = new ArrayList<>();
        content.get("locales").forEach(locale -> locales.add(locale.stringValue()));
        if (!locales.contains("de")) {
            content.withArray("locales").add("de");
        }
        for (final JsonNode entry : content.get("entries")) {
            if (slot.equals(entry.get("owner").get("slot").stringValue())) {
                ((ObjectNode) entry.get("texts")).putObject("de").put("text", text).put("state", "DONE");
            }
        }
        final JsonNode summary = read.get("summary");
        final HttpTestClient.Answer saved = this.olga.send("PUT", this.project + "/documents/" + this.table()
                + "/content", HttpTestClient.json(Map.of("content", content, "version",
                summary.get("version").longValue(), "dataVersion", summary.get("dataVersion").intValue())));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Reads the German translation of a row.
     *
     * @param slot the row's slot
     * @return the translation, empty if there is none
     */
    @NotNull
    private String translation(@NotNull final String slot) {
        for (final JsonNode entry : this.olga.send("GET", this.project + "/documents/" + this.table(), null).tree()
                .get("content").get("entries")) {
            if (slot.equals(entry.path("owner").path("slot").asString(""))) {
                return entry.path("texts").path("de").path("text").asString("");
            }
        }
        return "";
    }
}
