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

package de.splatgames.parison.server.platform.mcp.core.comment;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.content.comment.service.CommentService;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.platform.mcp.content.ContentRig;
import de.splatgames.parison.server.platform.mcp.content.DeskFixture;
import de.splatgames.parison.server.platform.mcp.tool.ToolDispatcher;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.service.RuleService;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The comment tools run through the dispatcher as an agent calls them, on a running server: what an agent writes is
 * attributed to it in what the browser reads, and it resolves and deletes only what it wrote itself.
 *
 * <p>The project is {@link ContentRig}'s; the member is an editor. {@code agent} may read, add and comment;
 * {@code sibling} is a second agent of the same person with the same grant; {@code mute} may read, add and change but
 * not comment. Each refusal checks that nothing changed in what people see.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class CommentToolsTest {

    /**
     * The directory with the fixture module jars.
     */
    private static final Path MODULES = DeskFixture.modulesDirectory();

    /**
     * Writes and reads JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The port of the server.
     */
    @LocalServerPort
    private int port;

    /**
     * Finds people.
     */
    @Autowired
    private UserRepository users;

    /**
     * Sets module rules.
     */
    @Autowired
    private RuleService rules;

    /**
     * Stores agent connections.
     */
    @Autowired
    private AgentConnections connections;

    /**
     * Writes settings.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * Runs tools as the endpoint does.
     */
    @Autowired
    private ToolDispatcher dispatcher;

    /**
     * Builds projects and agents.
     */
    private ContentRig rig;

    /**
     * The project.
     */
    private ContentRig.World world;

    /**
     * The agent under test, which may comment.
     */
    private Actor agent;

    /**
     * Another agent of the same person, which may comment as well.
     */
    private Actor sibling;

    /**
     * An agent of the same person that may not comment.
     */
    private Actor mute;

    /**
     * Points the server at the directory with the module jars.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Sets up the project and connects the three agents of the member.
     */
    @BeforeEach
    void setUp() {
        this.rig = new ContentRig(this.port, this.users, this.rules, this.connections, this.jdbc);
        this.world = this.rig.world("EDITOR");
        final List<Action> commenting = List.of(Action.READ, Action.ADD, Action.COMMENT);
        this.agent = this.rig.connect(this.world, "Lektor", AgentMode.ACCEPT_ALL, this.grant(commenting));
        this.sibling = this.rig.connect(this.world, "Gärtner", AgentMode.ACCEPT_ALL, this.grant(commenting));
        this.mute = this.rig.connect(this.world, "Stumm", AgentMode.ACCEPT_ALL, this.grant(List.of(Action.READ,
                Action.ADD, Action.CHANGE)));
    }

    @Test
    @DisplayName("a thread and a reply of an agent show the agent and its person where the browser reads them")
    void attributed() {
        final String note = this.note();
        final JsonNode started = this.answer("comment_add", Map.of("project", this.project(), "document", note,
                "text", "The harbor name differs from the map."), this.agent);
        final String thread = started.path("thread").path("id").asString();
        assertThat(thread).isNotBlank();
        this.answer("comment_add", Map.of("project", this.project(), "document", note, "text",
                "Checked the map again: still differs.", "reply_to", thread), this.agent);
        this.person("POST", "/" + thread + "/replies", Map.of("body", "Thanks, I fix it."));

        final JsonNode seen = this.threads(this.world.member()).get(0);
        assertThat(seen.path("comments").size()).isEqualTo(3);
        for (final int index : List.of(0, 1)) {
            final JsonNode author = seen.path("comments").get(index).path("author");
            assertThat(author.path("username").asString()).isEqualTo(this.world.person().username());
            assertThat(author.path("agent").path("name").asString()).as("comment " + index).isEqualTo("Lektor");
            assertThat(author.path("agent").path("personName").asString())
                    .isEqualTo(this.world.person().displayName());
        }
        assertThat(seen.path("comments").get(2).path("author").has("agent"))
                .as("the person's own reply names no agent").isFalse();

        final JsonNode read = this.answer("comments_read", Map.of("project", this.project(), "document", note),
                this.agent);
        final JsonNode comments = read.path("threads").get(0).path("comments");
        assertThat(comments.get(0).path("agent").asString()).isEqualTo("Lektor");
        assertThat(comments.get(0).path("byThisAgent").asBoolean()).isTrue();
        assertThat(comments.get(2).path("byThisAgent").asBoolean()).isFalse();
        assertThat(comments.get(2).path("body").asString()).isEqualTo("Thanks, I fix it.");
        assertThat(this.answer("comments_read", Map.of("project", this.project(), "document", note), this.sibling)
                .path("threads").get(0).path("comments").get(0).path("byThisAgent").asBoolean())
                .as("another agent of the same person did not write it").isFalse();

        final JsonNode overview = this.answer("comments_read", Map.of("project", this.project()), this.agent);
        assertThat(overview.path("documents").size()).isEqualTo(1);
        assertThat(overview.path("documents").get(0).path("document").asString()).isEqualTo(note);
        assertThat(overview.path("documents").get(0).path("open").asLong()).isEqualTo(1);
    }

    @Test
    @DisplayName("an agent resolves and deletes its own comments, never those of its person, others or a sibling")
    void onlyOwn() {
        final String note = this.note();
        final String own = this.answer("comment_add", Map.of("project", this.project(), "document", note, "text",
                "Is this name final?"), this.agent).path("thread").path("id").asString();
        final String persons = this.person("POST", "", Map.of("body", "Mira's own note.")).path("id").asString();
        final String admins = this.world.admin().send("POST", this.comments(), HttpTestClient.json(Map.of("body",
                "The owner's note."))).tree().path("id").asString();

        for (final String thread : List.of(persons, admins)) {
            final ToolOutcome resolve = this.call("comment_resolve", Map.of("project", this.project(), "document",
                    note, "thread", thread), this.agent);
            assertThat(resolve.error()).as(resolve.text()).isTrue();
            assertThat(resolve.text()).contains("people resolve");
            final ToolOutcome delete = this.call("comment_delete", Map.of("project", this.project(), "document",
                    note, "comment", thread), this.agent);
            assertThat(delete.error()).as(delete.text()).isTrue();
            assertThat(delete.text()).contains("wrote itself");
        }
        final ToolOutcome foreign = this.call("comment_resolve", Map.of("project", this.project(), "document", note,
                "thread", own), this.sibling);
        assertThat(foreign.error()).isTrue();
        assertThat(this.call("comment_delete", Map.of("project", this.project(), "document", note, "comment", own),
                this.sibling).error()).isTrue();
        assertThat(this.threads(this.world.member())).as("nothing was resolved or deleted").hasSize(3);

        final JsonNode resolved = this.answer("comment_resolve", Map.of("project", this.project(), "document", note,
                "thread", own), this.agent);
        assertThat(resolved.path("thread").path("resolved").asBoolean()).isTrue();
        assertThat(this.threads(this.world.member())).hasSize(2);
        this.answer("comment_resolve", Map.of("project", this.project(), "document", note, "thread", own,
                "reopen", true), this.agent);
        assertThat(this.threads(this.world.member())).hasSize(3);

        final JsonNode deleted = this.answer("comment_delete", Map.of("project", this.project(), "document", note,
                "comment", own), this.agent);
        assertThat(deleted.path("threadGone").asBoolean()).isTrue();
        assertThat(this.threads(this.world.member())).hasSize(2);
    }

    @Test
    @DisplayName("once someone answered the agent's thread it no longer resolves it, and it never reopens what the "
            + "person resolved")
    void resolveOnlyAlone() {
        final String note = this.note();
        final String answered = this.answer("comment_add", Map.of("project", this.project(), "document", note,
                "text", "Should the harbor move?"), this.agent).path("thread").path("id").asString();
        this.person("POST", "/" + answered + "/replies", Map.of("body", "No, keep it."));
        final ToolOutcome resolve = this.call("comment_resolve", Map.of("project", this.project(), "document", note,
                "thread", answered), this.agent);
        assertThat(resolve.error()).as(resolve.text()).isTrue();
        assertThat(resolve.text()).contains("Someone else wrote");

        final String closed = this.answer("comment_add", Map.of("project", this.project(), "document", note,
                "text", "Is the bridge done?"), this.agent).path("thread").path("id").asString();
        assertThat(this.world.member().send("POST", this.comments() + "/" + closed + "/resolve", null).status())
                .isBetween(200, 204);
        final ToolOutcome reopen = this.call("comment_resolve", Map.of("project", this.project(), "document", note,
                "thread", closed, "reopen", true), this.agent);
        assertThat(reopen.error()).as(reopen.text()).isTrue();
        assertThat(reopen.text()).contains("A person resolved");

        final List<JsonNode> threads = this.threads(this.world.member());
        assertThat(threads).as("the answered thread stays open, the person's resolution stays").hasSize(1);
        assertThat(threads.getFirst().path("id").asString()).isEqualTo(answered);
    }

    @Test
    @DisplayName("a write whose answer is too large is confirmed as made, counts as an edit and happens once")
    void oversizedThread() {
        final String note = this.note();
        final String thread = this.answer("comment_add", Map.of("project", this.project(), "document", note,
                "text", "A long talk starts here."), this.agent).path("thread").path("id").asString();
        for (int reply = 0; reply < 3; reply++) {
            this.person("POST", "/" + thread + "/replies", Map.of("body", "word ".repeat(600)));
        }
        AgentSignIn.setting(this.jdbc, "agents.result-characters", "4000");
        final String written;
        try {
            final ToolOutcome reply = this.call("comment_add", Map.of("project", this.project(), "document", note,
                    "text", "One more thought.", "reply_to", thread), this.agent);
            assertThat(reply.error()).as("a done write is no failure to retry: " + reply.text()).isFalse();
            assertThat(reply.text()).contains("were made").contains("do not call it again");
            assertThat(reply.edits().stored()).as("a comment counts against the edit budget").isEqualTo(1);
            final JsonNode done = Objects.requireNonNull(reply.structured());
            assertThat(done.path("done").asBoolean()).isTrue();
            assertThat(done.path("threadId").asString()).isEqualTo(thread);
            written = done.path("comment").asString();
            assertThat(written).isNotBlank();

            final ToolOutcome deleted = this.call("comment_delete", Map.of("project", this.project(), "document",
                    note, "comment", written), this.agent);
            assertThat(deleted.error()).as(deleted.text()).isFalse();
            assertThat(deleted.edits().stored()).isEqualTo(1);
        } finally {
            this.jdbc.sql("DELETE FROM server_setting WHERE name = 'agents.result-characters'").update();
        }
        final JsonNode seen = this.threads(this.world.member()).getFirst();
        assertThat(seen.path("comments").size()).as("the first comment and the three replies; the agent's reply "
                + "was written once and then deleted").isEqualTo(4);
        final List<String> bodies = new java.util.ArrayList<>();
        seen.path("comments").forEach(comment -> bodies.add(comment.path("body").asString()));
        assertThat(bodies).doesNotContain("One more thought.");
    }

    @Test
    @DisplayName("comment tools count against the hourly change limit: a call that does not fit is refused and "
            + "writes nothing")
    void commentsCountAgainstBudget() {
        final String note = this.note();
        AgentSignIn.setting(this.jdbc, "agents.writes-per-hour", "1");
        try {
            final String thread = this.answer("comment_add", Map.of("project", this.project(), "document", note,
                    "text", "The first fits."), this.agent).path("thread").path("id").asString();
            final ToolOutcome add = this.call("comment_add", Map.of("project", this.project(), "document", note,
                    "text", "The second does not.", "reply_to", thread), this.agent);
            assertThat(add.error()).as(add.text()).isTrue();
            assertThat(add.text()).contains("Nothing was changed");
            final ToolOutcome resolve = this.call("comment_resolve", Map.of("project", this.project(), "document",
                    note, "thread", thread), this.agent);
            assertThat(resolve.error()).as(resolve.text()).isTrue();
            final ToolOutcome delete = this.call("comment_delete", Map.of("project", this.project(), "document",
                    note, "comment", thread), this.agent);
            assertThat(delete.error()).as(delete.text()).isTrue();
            final List<JsonNode> threads = this.threads(this.world.member());
            assertThat(threads).as("nothing was resolved or deleted").hasSize(1);
            assertThat(threads.getFirst().path("comments").size()).as("no reply was written").isEqualTo(1);
        } finally {
            this.jdbc.sql("DELETE FROM server_setting WHERE name = 'agents.writes-per-hour'").update();
        }
    }

    @Test
    @DisplayName("resolving a resolved thread changes nothing and counts no edit")
    void noopResolveCountsNothing() {
        final String note = this.note();
        final String thread = this.answer("comment_add", Map.of("project", this.project(), "document", note,
                "text", "Is this final?"), this.agent).path("thread").path("id").asString();
        final Map<String, Object> resolve = Map.of("project", this.project(), "document", note, "thread", thread);
        assertThat(this.call("comment_resolve", resolve, this.agent).edits().stored()).isEqualTo(1);
        final ToolOutcome again = this.call("comment_resolve", resolve, this.agent);
        assertThat(again.error()).as(again.text()).isFalse();
        assertThat(again.edits().stored()).as("the thread was resolved already").isZero();
    }

    @Test
    @DisplayName("each reply of an agent answers with the id of the comment it wrote")
    void replyIdIsTheWrittenOne() {
        final String note = this.note();
        final String thread = this.answer("comment_add", Map.of("project", this.project(), "document", note,
                "text", "Start."), this.agent).path("thread").path("id").asString();
        final List<String> ids = new java.util.ArrayList<>();
        for (final String text : List.of("One.", "Two.", "Three.")) {
            ids.add(this.answer("comment_add", Map.of("project", this.project(), "document", note, "text", text,
                    "reply_to", thread), this.agent).path("comment").asString());
        }
        assertThat(ids).doesNotHaveDuplicates();
        final JsonNode comments = this.threads(this.world.member()).getFirst().path("comments");
        for (int index = 0; index < ids.size(); index++) {
            assertThat(comments.get(index + 1).path("id").asString()).isEqualTo(ids.get(index));
        }
    }

    @Test
    @DisplayName("a document in a folder hidden from the person or of a module turned off is not listed, read or "
            + "commented")
    void hiddenDocuments() {
        final String noteB = this.world.doc("noteB").id().toString();
        final String roster = this.world.doc("rosterTop").id().toString();
        for (final String document : List.of(noteB, roster)) {
            assertThat(this.world.admin().send("POST", this.world.path() + "/documents/" + document + "/comments",
                    HttpTestClient.json(Map.of("body", "The owner asks."))).status()).isEqualTo(201);
        }
        assertThat(this.listed()).as("both are listed while the agent sees them").contains(noteB, roster);

        this.rig.hide(this.world, this.world.folderB(), this.world.versionB());
        assertThat(this.world.admin().send("DELETE", this.world.path() + "/modules/" + ContributorFixture.ID, null)
                .status()).isIn(200, 204);

        assertThat(this.listed()).doesNotContain(noteB, roster);
        for (final String document : List.of(noteB, roster)) {
            assertThat(this.call("comments_read", Map.of("project", this.project(), "document", document),
                    this.agent).error()).as("read " + document).isTrue();
            assertThat(this.call("comment_add", Map.of("project", this.project(), "document", document, "text",
                    "Seen it."), this.agent).error()).as("comment on " + document).isTrue();
        }
    }

    @Test
    @DisplayName("a comment the person rewrote is the person's: the agent no longer deletes it")
    void rewrittenIsThePersons() {
        final String note = this.note();
        final JsonNode started = this.answer("comment_add", Map.of("project", this.project(), "document", note,
                "text", "First words."), this.agent).path("thread");
        final String thread = started.path("id").asString();
        assertThat(this.world.member().send("PATCH", this.comments() + "/" + thread + "/comments/" + thread,
                HttpTestClient.json(Map.of("body", "Mira's words now."))).status()).isEqualTo(200);
        final ToolOutcome delete = this.call("comment_delete", Map.of("project", this.project(), "document", note,
                "comment", thread), this.agent);
        assertThat(delete.error()).isTrue();
        assertThat(this.threads(this.world.member()).get(0).path("comments").get(0).path("body").asString())
                .isEqualTo("Mira's words now.");
    }

    @Test
    @DisplayName("without the comment right, in another project, too long, or with a stray anchor nothing is added")
    void refusals() {
        final String note = this.note();
        final ToolOutcome mute = this.call("comment_add", Map.of("project", this.project(), "document", note, "text",
                "Hello"), this.mute);
        assertThat(mute.error()).as(mute.text()).isTrue();
        assertThat(mute.text()).contains("comment");

        final ContentRig.World elsewhere = this.rig.world("EDITOR");
        final ToolOutcome away = this.call("comment_add", Map.of("project", elsewhere.project().toString(),
                "document", elsewhere.doc("noteTop").id().toString(), "text", "Hello"), this.agent);
        assertThat(away.error()).isTrue();
        assertThat(away.text()).startsWith("There is no project");
        assertThat(this.call("comments_read", Map.of("project", elsewhere.project().toString()), this.agent).error())
                .isTrue();

        final ToolOutcome long_ = this.call("comment_add", Map.of("project", this.project(), "document", note,
                "text", "x".repeat(CommentService.MAX_BODY + 1)), this.agent);
        assertThat(long_.error()).isTrue();

        final ToolOutcome anchored = this.call("comment_add", Map.of("project", this.project(), "document", note,
                "text", "Here", "anchor", Map.of("type", "test.desk:spot", "version", 1, "data", Map.of())),
                this.agent);
        assertThat(anchored.error()).as(anchored.text()).isTrue();

        final ToolOutcome both = this.call("comment_add", Map.of("project", this.project(), "document", note,
                "text", "Here", "reply_to", "00000000-0000-0000-0000-000000000000", "anchor", Map.of("type",
                "test.desk:spot", "version", 1, "data", Map.of())), this.agent);
        assertThat(both.error()).isTrue();

        assertThat(this.threads(this.world.member())).as("no refused call added a comment").isEmpty();
    }

    /**
     * Returns a grant on the project that allows some actions on both fixture modules.
     *
     * @param actions the actions
     * @return the grant
     */
    @NotNull
    private ConnectionGrant grant(@NotNull final List<Action> actions) {
        final Map<String, ModuleGrant> modules = new LinkedHashMap<>();
        modules.put(DeskFixture.ID, new ModuleGrant(List.of(), actions, Map.of(), false));
        modules.put(ContributorFixture.ID, new ModuleGrant(List.of(), actions, Map.of(), false));
        return new ConnectionGrant(List.of(new ProjectGrant(this.world.project().toString(), Optional.empty(),
                Optional.empty(), modules, false)));
    }

    /**
     * Lists the documents the agent's overview names.
     *
     * @return their ids
     */
    @NotNull
    private List<String> listed() {
        final List<String> documents = new java.util.ArrayList<>();
        this.answer("comments_read", Map.of("project", this.project()), this.agent).path("documents")
                .forEach(entry -> documents.add(entry.path("document").asString()));
        return documents;
    }

    /**
     * Returns the id of the note the tests comment on.
     *
     * @return the id
     */
    @NotNull
    private String note() {
        return this.world.doc("noteTop").id().toString();
    }

    /**
     * Returns the project's id.
     *
     * @return the id
     */
    @NotNull
    private String project() {
        return this.world.project().toString();
    }

    /**
     * Returns the address of the note's comments.
     *
     * @return the path
     */
    @NotNull
    private String comments() {
        return this.world.path() + "/documents/" + this.note() + "/comments";
    }

    /**
     * Sends a request as the person, through the endpoints the browser uses.
     *
     * @param method the method
     * @param tail   the path after the note's comments
     * @param body   the body
     * @return the answer's JSON
     */
    @NotNull
    private JsonNode person(@NotNull final String method,
                            @NotNull final String tail,
                            @NotNull final Map<String, Object> body) {
        final HttpTestClient.Answer answer = this.world.member().send(method, this.comments() + tail,
                HttpTestClient.json(body));
        assertThat(answer.status()).as(answer.body()).isBetween(200, 201);
        return answer.tree();
    }

    /**
     * Reads the open threads of the note as the browser does.
     *
     * @param client who reads
     * @return the threads
     */
    @NotNull
    private List<JsonNode> threads(@NotNull final HttpTestClient client) {
        final HttpTestClient.Answer answer = client.send("GET", this.comments(), null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        final List<JsonNode> threads = new java.util.ArrayList<>();
        answer.tree().path("threads").forEach(threads::add);
        return threads;
    }

    /**
     * Calls a tool and returns its structured result, which must be no refusal.
     *
     * @param name      the tool
     * @param arguments the arguments
     * @param actor     the agent
     * @return the structured result
     */
    @NotNull
    private JsonNode answer(@NotNull final String name,
                            @NotNull final Map<String, Object> arguments,
                            @NotNull final Actor actor) {
        final ToolOutcome outcome = this.call(name, arguments, actor);
        assertThat(outcome.error()).as(name + ": " + outcome.text()).isFalse();
        return Objects.requireNonNull(outcome.structured());
    }

    /**
     * Calls a tool as the endpoint does.
     *
     * @param name      the tool
     * @param arguments the arguments
     * @param actor     the agent
     * @return the outcome
     */
    @NotNull
    private ToolOutcome call(@NotNull final String name,
                             @NotNull final Map<String, Object> arguments,
                             @NotNull final Actor actor) {
        return this.dispatcher.call(actor, name, JSON.valueToTree(arguments), () -> false);
    }
}
