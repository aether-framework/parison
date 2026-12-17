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

package de.splatgames.parison.server.content.history.revert;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.suggestion.service.AcceptOutcome;
import de.splatgames.parison.server.content.suggestion.service.AcceptResult;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.mcp.tool.edit.EditApplication;
import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.LongStream;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that an action which deletes an archetype together with every character built on it succeeds in whichever
 * order it deletes them, and that one which leaves a character behind is refused: undoing an agent's work, several
 * deletions in one call of an agent, and accepting all suggestions of a call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:deletedtogether;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@Import(RevertAgents.Beans.class)
final class DeletedTogetherTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Undoes an agent's work.
     */
    @Autowired
    private AgentRevert reverts;

    /**
     * Creates and changes documents.
     */
    @Autowired
    private DocumentService documents;

    /**
     * Tells which documents are live.
     */
    @Autowired
    private DocumentRepository rows;

    /**
     * Applies an agent's calls.
     */
    @Autowired
    private ToolEditRouter router;

    /**
     * Accepts suggestions.
     */
    @Autowired
    private Suggestions suggestions;

    /**
     * Tells what the agent may do.
     */
    @Autowired
    private Permissions permissions;

    /**
     * Finds the people.
     */
    @Autowired
    private UserRepository users;

    /**
     * Switches agents on.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The agents' connections.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * The browser of the person behind the agent, who owns the project.
     */
    private HttpTestClient owner;

    /**
     * The person behind the agent.
     */
    private UserEntity olga;

    /**
     * The project.
     */
    private UUID project;

    /**
     * The agent.
     */
    private AgentRef agent;

    /**
     * Creates a project with the Characters module and an agent that may do everything in it.
     */
    @BeforeEach
    void createProject() {
        final String name = "olga" + UUID.randomUUID().toString().substring(0, 6);
        this.owner = new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port,
                name);
        final String path = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Cast")))
                .location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc")) {
            assertThat(this.owner.send("PUT", path + "/modules/" + module, null).status()).isLessThan(300);
        }
        assertThat(this.owner.send("PUT", path + "/agent-policy", HttpTestClient.json(Map.of("loosestMode",
                "ACCEPT_ALL", "actions", List.of("READ", "COMMENT", "ADD", "CHANGE", "DELETE"),
                "acceptByOther", false))).status()).isEqualTo(200);
        this.project = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
        this.olga = this.users.findByUsername(name).orElseThrow();
        RevertAgents.switchAgents(this.jdbc, true);
        this.agent = RevertAgents.connect(this.connections, this.olga, this.project.toString(), "core.npc",
                "Claude " + name);
    }

    /**
     * Switches agents off again.
     */
    @AfterEach
    void switchAgentsOff() {
        RevertAgents.switchAgents(this.jdbc, false);
    }

    @ParameterizedTest(name = "the archetype created first: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("the undo of an agent's work takes an archetype and all its characters away at once")
    void undoOfAnAgent(final boolean archetypeFirst) {
        final Actor bot = new Actor(this.olga, this.agent.withCall(UUID.randomUUID()));
        final List<UUID> made = this.chain(bot, archetypeFirst);

        final RevertScope scope = new RevertScope(this.agent.connectionId(), RevertWindow.ALL, null);
        final RevertPreview preview = this.reverts.preview(Actor.of(this.olga), scope);
        final RevertResult result = this.reverts.run(Actor.of(this.olga), scope, preview.token());

        assertThat(result.ran()).isTrue();
        assertThat(made).noneMatch(this.rows::existsById);
    }

    @Test
    @DisplayName("the undo of an agent's work leaves an archetype a person's character is built on")
    void undoLeavesWhatIsUsed() {
        final Actor bot = new Actor(this.olga, this.agent.withCall(UUID.randomUUID()));
        final List<UUID> made = this.chain(bot, true);
        final UUID tom = this.create(Actor.of(this.olga), "character", "Tom");
        this.inherit(Actor.of(this.olga), tom, made.getFirst());

        final RevertScope scope = new RevertScope(this.agent.connectionId(), RevertWindow.ALL, null);
        assertThat(this.reverts.run(Actor.of(this.olga), scope, this.reverts.preview(Actor.of(this.olga), scope)
                .token()).ran()).isTrue();

        assertThat(this.rows.existsById(made.getFirst())).isTrue();
        assertThat(this.rows.existsById(tom)).isTrue();
    }

    @ParameterizedTest(name = "the archetype first: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("one call of an agent deletes an archetype and all its characters in either order")
    void oneCall(final boolean archetypeFirst) {
        final List<UUID> all = this.chain(Actor.of(this.olga), true);
        final List<UUID> order = ordered(all, archetypeFirst);

        assertThat(this.call(ordered(all.subList(0, 2), archetypeFirst), false).complete())
                .as("one character stays").isFalse();
        assertThat(all).allMatch(this.rows::existsById);
        final EditApplication applied = this.call(order, false);

        assertThat(applied.complete()).as(applied.sentence()).isTrue();
        assertThat(all).noneMatch(this.rows::existsById);
    }

    @ParameterizedTest(name = "the archetype first: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("accepting all suggestions of a call deletes an archetype and all its characters in either order")
    void suggestions(final boolean archetypeFirst) {
        final List<UUID> all = this.chain(Actor.of(this.olga), true);
        final UUID callId = UUID.randomUUID();
        final EditApplication proposed = this.call(callId, ordered(all, archetypeFirst), true);
        assertThat(proposed.edits().suggested()).as(proposed.sentence()).isEqualTo(3);

        final List<AcceptResult> results = this.suggestions.acceptAll(Actor.of(this.olga), callId);

        assertThat(results).extracting(AcceptResult::outcome).containsOnly(AcceptOutcome.ACCEPTED).hasSize(3);
        assertThat(all).noneMatch(this.rows::existsById);
    }

    @Test
    @DisplayName("accepting the deletion of an archetype one of whose characters stays is refused, with nothing lost")
    void suggestionRefused() {
        final List<UUID> all = this.chain(Actor.of(this.olga), true);
        final UUID callId = UUID.randomUUID();
        this.call(callId, all.subList(0, 2), true);

        final List<AcceptResult> results = this.suggestions.acceptAll(Actor.of(this.olga), callId);

        assertThat(results).extracting(AcceptResult::outcome).containsExactlyInAnyOrder(AcceptOutcome.REFUSED,
                AcceptOutcome.ACCEPTED);
        assertThat(results.stream().filter(result -> result.outcome() == AcceptOutcome.REFUSED).toList())
                .singleElement().extracting(AcceptResult::message, InstanceOfAssertFactories.STRING)
                .contains("Elder", "Aiko").doesNotContain("Mira");
        assertThat(this.rows.existsById(all.getFirst())).isTrue();
        assertThat(this.rows.existsById(all.getLast())).isTrue();
    }

    @Test
    @DisplayName("whoever accepts for somebody else's agent reads why, without names only the agent's person sees")
    void suggestionRefusedForAnother() {
        final String name = "tomas" + UUID.randomUUID().toString().substring(0, 6);
        new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port, name);
        final String path = "/api/v1/projects/" + this.project;
        assertThat(this.owner.send("PUT", path + "/members/" + name, HttpTestClient.json(Map.of("role", "EDITOR")))
                .status()).isEqualTo(200);
        final List<UUID> all = this.chain(Actor.of(this.olga), true);
        final UUID secret = UUID.fromString(this.owner.send("POST", path + "/folders", HttpTestClient.json(
                Map.of("name", "Secret"))).tree().get("id").stringValue());
        this.documents.change(this.project, all.getLast(), null, true, secret, this.version(all.getLast()),
                this.olga);
        final String access = path + "/folders/" + secret + "/access";
        final HttpTestClient.Answer limited = this.owner.send("PUT", access, HttpTestClient.json(Map.of("view",
                Map.of("restricted", true, "people", List.of()), "version",
                this.owner.send("GET", access, null).tree().get("folder").get("version").longValue())));
        assertThat(limited.status()).as(limited.body()).isLessThan(300);
        final UUID callId = UUID.randomUUID();
        this.call(callId, all.subList(0, 1), true);

        final List<AcceptResult> results = this.suggestions.acceptAll(Actor.of(this.users.findByUsername(name)
                .orElseThrow()), callId);

        assertThat(results).singleElement().extracting(AcceptResult::message, InstanceOfAssertFactories.STRING)
                .contains("Elder", "Mira").doesNotContain("Aiko");
        assertThat(all).allMatch(this.rows::existsById);
    }

    @ParameterizedTest(name = "a third that stays: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("accepting all suggestions of a call deletes two characters that reuse each other's plans")
    void suggestionsCrosswise(final boolean third) {
        final Actor person = Actor.of(this.olga);
        final UUID mira = this.create(person, "character", "Mira");
        final UUID tom = this.create(person, "character", "Tom");
        final UUID aiko = this.create(person, "character", "Aiko");
        final String plan = StableIds.next();
        for (final UUID id : List.of(mira, tom, aiko)) {
            this.store(person, "character", id, content -> plans(content, plan, null));
        }
        this.store(person, "character", mira, content -> plans(content, plan, tom));
        this.store(person, "character", tom, content -> plans(content, plan, mira));
        if (third) {
            this.store(person, "character", aiko, content -> plans(content, plan, tom));
        }
        final UUID callId = UUID.randomUUID();
        this.call(callId, List.of(mira, tom), true);

        final List<AcceptResult> results = this.suggestions.acceptAll(person, callId);

        assertThat(results).extracting(AcceptResult::outcome).hasSize(2).containsOnly(third ? AcceptOutcome.REFUSED
                : AcceptOutcome.ACCEPTED);
        assertThat(List.of(mira, tom)).allMatch(id -> this.rows.existsById(id) == third);
        if (third) {
            this.store(person, "character", aiko, content -> plans(content, plan, null));
            assertThat(this.suggestions.acceptAll(person, callId)).as("a second attempt")
                    .extracting(AcceptResult::outcome).hasSize(2).containsOnly(AcceptOutcome.ACCEPTED);
            assertThat(List.of(mira, tom)).noneMatch(this.rows::existsById);
        }
    }

    @ParameterizedTest(name = "the archetype created first: {0}, deleted first: {1}")
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    @DisplayName("the undo brings back a character and the archetype it was built on, both deleted by the agent")
    void undoBringsBothBack(final boolean createdFirst, final boolean deletedFirst) {
        final List<UUID> all = this.chain(Actor.of(this.olga), createdFirst);
        final UUID mira = all.get(1);
        final JsonNode before = this.content(mira);
        final Actor bot = new Actor(this.olga, this.agent.withCall(UUID.randomUUID()));
        this.store(bot, "character", mira, content -> content.remove("inherits"));
        this.store(bot, "character", all.getLast(), content -> content.remove("inherits"));
        assertThat(this.call(ordered(all.subList(0, 2), deletedFirst), false).complete()).isTrue();

        final RevertResult result = this.undo();

        assertThat(result.documents()).allMatch(document -> document.refused() == null);
        assertThat(all).allMatch(this.rows::existsById);
        assertThat(this.content(mira)).isEqualTo(before);
        assertThat(this.content(all.getLast()).path("inherits")).isEqualTo(before.path("inherits"));
    }

    @ParameterizedTest(name = "the archetype deleted first: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("the undo takes back a value of a character that comes back still built on its archetype")
    void undoBringsValuesBack(final boolean deletedFirst) {
        final List<UUID> all = this.chain(Actor.of(this.olga), true);
        final UUID mira = all.get(1);
        final JsonNode before = this.content(mira);
        final Actor bot = new Actor(this.olga, this.agent.withCall(UUID.randomUUID()));
        this.store(bot, "character", mira, content -> content.putObject("fields").put("voice", "high"));
        assertThat(this.call(ordered(all, deletedFirst), false).complete()).isTrue();

        final RevertResult result = this.undo();

        assertThat(result.documents()).allMatch(document -> document.refused() == null);
        assertThat(this.content(mira)).isEqualTo(before);
        assertThat(all).allMatch(this.rows::existsById);
    }

    @Test
    @DisplayName("the undo takes a character off the archetype the agent built it on")
    void undoOfBuilding() {
        final Actor person = Actor.of(this.olga);
        final UUID elder = this.create(person, "archetype", "Elder");
        final UUID mira = this.create(person, "character", "Mira");
        this.store(person, "character", mira, content -> content.putObject("fields").put("voice", "low"));
        final JsonNode before = this.content(mira);
        this.inherit(new Actor(this.olga, this.agent.withCall(UUID.randomUUID())), mira, elder);

        final RevertResult result = this.undo();

        assertThat(result.documents()).allMatch(document -> document.refused() == null);
        assertThat(this.content(mira)).isEqualTo(before);
    }

    @Test
    @DisplayName("the undo takes back the agent's other values when the archetype it would go back to was deleted")
    void undoWithoutTheArchetype() {
        final Actor person = Actor.of(this.olga);
        final List<UUID> all = this.chain(person, true);
        final UUID mira = all.get(1);
        this.store(person, "character", mira, content -> content.putObject("fields").put("voice", "low"));
        final Actor bot = new Actor(this.olga, this.agent.withCall(UUID.randomUUID()));
        this.store(bot, "character", mira, content -> {
            content.remove("inherits");
            content.putObject("fields").put("voice", "high");
        });
        this.store(person, "character", all.getLast(), content -> content.remove("inherits"));
        ActingAs.call(person, () -> {
            this.documents.delete(this.project, all.getFirst(), this.version(all.getFirst()), this.olga);
            return true;
        });

        final RevertResult result = this.undo();

        assertThat(result.documents()).singleElement().satisfies(document -> {
            assertThat(document.refused()).isNull();
            assertThat(document.undone()).isEqualTo(1);
            assertThat(document.left()).singleElement().satisfies(left -> {
                assertThat(left.path().toString()).isEqualTo("/inherits/archetype/document");
                assertThat(left.reason()).isEqualTo(LeftAlone.Reason.DOCUMENT_DELETED);
                assertThat(left.by().displayName()).isEqualTo(this.olga.displayName());
            });
        });
        assertThat(this.content(mira).path("fields").path("voice").stringValue()).isEqualTo("low");
        assertThat(this.content(mira).has("inherits")).as("no reference to nothing").isFalse();
    }

    @Test
    @DisplayName("the undo never joins a plan to a character it is not from when that character was deleted")
    void undoOfReuseWithoutTheCharacter() {
        final Actor person = Actor.of(this.olga);
        final UUID mira = this.create(person, "character", "Mira");
        final UUID tom = this.create(person, "character", "Tom");
        final UUID aiko = this.create(person, "character", "Aiko");
        final String first = StableIds.next();
        final String second = StableIds.next();
        this.store(person, "character", tom, content -> plans(content, first, null));
        this.store(person, "character", aiko, content -> plans(content, second, null));
        this.store(person, "character", mira, content -> plans(content, first, tom));
        final JsonNode before = this.content(mira);
        this.store(new Actor(this.olga, this.agent.withCall(UUID.randomUUID())), "character", mira, content -> {
            final ObjectNode reuse = reuse(content);
            reuse.putObject("character").put("document", aiko.toString());
            reuse.put("plan", second);
        });
        final JsonNode built = this.content(mira);
        final UUID deletion = this.deleteByHand(tom, List.of());

        final RevertResult result = this.undo();

        assertThat(result.documents()).allMatch(document -> document.refused() == null);
        assertThat(this.content(mira)).isEqualTo(built);

        assertThat(this.owner.send("POST", "/api/v1/projects/" + this.project + "/entries/deletions/" + deletion
                + "/undo", null).status()).isEqualTo(200);
        assertThat(this.content(mira)).as("bringing the character back changes nothing else").isEqualTo(built);
        assertThat(this.undo().documents()).allMatch(document -> document.refused() == null);
        assertThat(this.content(mira)).as("now the undo goes through").isEqualTo(before);
    }

    @ParameterizedTest(name = "the character deleted: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("the undo takes back another plan of the same character, and leaves what a deletion made of it")
    void undoOfAnotherPlan(final boolean deleted) {
        final Actor person = Actor.of(this.olga);
        final UUID mira = this.create(person, "character", "Mira");
        final UUID tom = this.create(person, "character", "Tom");
        final String first = StableIds.next();
        final String second = StableIds.next();
        this.store(person, "character", tom, content -> {
            plans(content, first, null);
            final ArrayNode plans = (ArrayNode) content.path("values").path("schedule").path("planSets").get(0)
                    .path("plans");
            plans.addObject().setAll(((ObjectNode) plans.get(0).deepCopy()).put("id", second).put("name", "Other"));
        });
        this.store(person, "character", mira, content -> plans(content, first, tom));
        final JsonNode before = this.content(mira);
        this.store(new Actor(this.olga, this.agent.withCall(UUID.randomUUID())), "character", mira,
                content -> reuse(content).put("plan", second));
        if (deleted) {
            this.deleteByHand(tom, List.of(mira));
        }
        final JsonNode after = this.content(mira);

        final RevertResult result = this.undo();

        assertThat(result.documents()).allMatch(document -> document.refused() == null);
        assertThat(this.content(mira)).isEqualTo(deleted ? after : before);
    }

    @ParameterizedTest(name = "a person changed: {0}, the first character deleted and brought back: {1}")
    @CsvSource({"NOTHING,false", "NOTHING,true", "PLAN,false", "PLAN,true", "CHARACTER,false", "CHARACTER,true",
            "CHARACTER_BACK,false", "CHARACTER_BETWEEN,false"})
    @DisplayName("the undo never mixes a plan a person chose with what the agent changed")
    void undoOfReuseAPersonChose(@NotNull final String changed, final boolean restored) {
        final Actor person = Actor.of(this.olga);
        final UUID mira = this.create(person, "character", "Mira");
        final UUID tom = this.create(person, "character", "Tom");
        final UUID aiko = this.create(person, "character", "Aiko");
        final UUID ben = this.create(person, "character", "Ben");
        final String first = StableIds.next();
        final String second = StableIds.next();
        this.store(person, "character", tom, content -> plans(content, first, null));
        this.store(person, "character", aiko, content -> plans(content, second, null));
        this.store(person, "character", ben, content -> plans(content, second, null));
        this.store(person, "character", mira, content -> plans(content, first, tom));
        final JsonNode before = this.content(mira);
        final Actor bot = new Actor(this.olga, this.agent.withCall(UUID.randomUUID()));
        this.store(bot, "character", mira, content -> {
            final ObjectNode reuse = reuse(content);
            reuse.putObject("character").put("document", aiko.toString());
            reuse.put("plan", second);
        });
        switch (changed) {
            case "PLAN" -> this.store(person, "character", mira, content -> reuse(content).put("plan",
                    StableIds.next()));
            case "CHARACTER", "CHARACTER_BETWEEN" -> this.store(person, "character", mira, content ->
                    reuse(content).putObject("character").put("document", ben.toString()));
            case "CHARACTER_BACK" -> this.store(person, "character", mira, content ->
                    reuse(content).putObject("character").put("document", tom.toString()));
            default -> assertThat(changed).isEqualTo("NOTHING");
        }
        if (changed.equals("CHARACTER_BETWEEN")) {
            this.store(bot, "character", mira, content -> reuse(content).put("plan", StableIds.next()));
        }
        if (restored) {
            final UUID deletion = this.deleteByHand(tom, List.of());
            assertThat(this.owner.send("POST", "/api/v1/projects/" + this.project + "/entries/deletions/" + deletion
                    + "/undo", null).status()).isEqualTo(200);
        }
        final JsonNode chosen = this.content(mira);

        final RevertResult result = this.undo();

        assertThat(result.documents()).allMatch(document -> document.refused() == null);
        assertThat(this.content(mira)).isEqualTo(changed.equals("NOTHING") ? before : chosen);
    }

    @Test
    @DisplayName("the undo leaves a plan of a character the person chose although the agent changed the plan alone")
    void undoOfAPlanAloneOfAnotherCharacter() {
        final Actor person = Actor.of(this.olga);
        final UUID mira = this.create(person, "character", "Mira");
        final UUID tom = this.create(person, "character", "Tom");
        final UUID ben = this.create(person, "character", "Ben");
        final String first = StableIds.next();
        this.store(person, "character", tom, content -> plans(content, first, null));
        this.store(person, "character", ben, content -> plans(content, first, null));
        this.store(person, "character", mira, content -> plans(content, first, tom));
        this.store(new Actor(this.olga, this.agent.withCall(UUID.randomUUID())), "character", mira, content -> {
            reuse(content).put("plan", StableIds.next());
            content.putObject("fields").put("voice", "high");
        });
        this.store(person, "character", mira, content ->
                reuse(content).putObject("character").put("document", ben.toString()));
        final JsonNode chosen = this.content(mira);

        this.undo();

        assertThat(reuse((ObjectNode) this.content(mira))).isEqualTo(reuse((ObjectNode) chosen));
        assertThat(this.content(mira).path("fields").has("voice")).as("the rest goes back").isFalse();
    }

    @Test
    @DisplayName("a field that merely refers to the reused character keeps nothing beside it back")
    void undoBesideAFieldThatRefersToTheCharacter() {
        final Actor person = Actor.of(this.olga);
        final UUID mira = this.create(person, "character", "Mira");
        final UUID tom = this.create(person, "character", "Tom");
        final String plan = StableIds.next();
        this.store(person, "character", tom, content -> plans(content, plan, null));
        this.store(person, "character", mira, content -> {
            plans(content, plan, tom);
            final ObjectNode fields = content.putObject("fields");
            fields.put("voice", "low").put("age", "30").put("hair", "red");
            fields.putObject("mentor").put("document", tom.toString());
        });
        this.store(new Actor(this.olga, this.agent.withCall(UUID.randomUUID())), "character", mira, content ->
                content.withObjectProperty("fields").put("voice", "high").put("age", "40").put("hair", "blue"));
        this.store(person, "character", mira, content -> content.withObjectProperty("fields").put("voice", "mine"));

        final RevertResult result = this.undo();

        assertThat(result.documents()).singleElement().satisfies(document -> {
            assertThat(document.refused()).isNull();
            assertThat(document.undone()).isEqualTo(2);
            assertThat(document.left()).singleElement().satisfies(left ->
                    assertThat(left.path().toString()).isEqualTo("/fields/voice"));
        });
        final JsonNode fields = this.content(mira).path("fields");
        assertThat(fields.path("voice").stringValue()).isEqualTo("mine");
        assertThat(fields.path("age").stringValue()).isEqualTo("30");
        assertThat(fields.path("hair").stringValue()).isEqualTo("red");
    }

    @ParameterizedTest(name = "the agent changed the character first: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("the undo of a plan the agent changed again goes back to what the person chose, or leaves it whole")
    void undoOfAPlanChangedAgain(final boolean characterToo) {
        final Actor person = Actor.of(this.olga);
        final UUID mira = this.create(person, "character", "Mira");
        final UUID tom = this.create(person, "character", "Tom");
        final UUID other = this.create(person, "character", "Other");
        final String first = StableIds.next();
        this.store(person, "character", tom, content -> plans(content, first, null));
        this.store(person, "character", other, content -> plans(content, first, null));
        this.store(person, "character", mira, content -> plans(content, first, tom));
        final Actor bot = new Actor(this.olga, this.agent.withCall(UUID.randomUUID()));
        this.store(bot, "character", mira, content -> {
            final ObjectNode reuse = reuse(content);
            reuse.put("plan", StableIds.next());
            if (characterToo) {
                reuse.putObject("character").put("document", other.toString());
            }
        });
        this.store(person, "character", mira, content -> {
            final ObjectNode reuse = reuse(content);
            reuse.put("plan", characterToo ? StableIds.next() : first);
            reuse.putObject("character").put("document", other.toString());
        });
        final JsonNode chosen = this.content(mira);
        this.store(bot, "character", mira, content -> reuse(content).put("plan", StableIds.next()));
        final JsonNode built = this.content(mira);

        final RevertResult result = this.undo();

        assertThat(this.content(mira)).isEqualTo(characterToo ? built : chosen);
        assertThat(result.documents()).singleElement().satisfies(document -> {
            assertThat(document.refused()).isNull();
            assertThat(document.left()).hasSize(characterToo ? 2 : 0);
        });
    }

    @ParameterizedTest(name = "the person chose the character after the agent's last change: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("the undo of the plan alone goes back to the character and plan a person chose together before it")
    void undoOfAPlanChangedAfterAChoice(final boolean later) {
        final Actor person = Actor.of(this.olga);
        final UUID mira = this.create(person, "character", "Mira");
        final UUID tom = this.create(person, "character", "Tom");
        final UUID aiko = this.create(person, "character", "Aiko");
        final UUID ben = this.create(person, "character", "Ben");
        final String first = StableIds.next();
        for (final UUID one : List.of(tom, aiko, ben)) {
            this.store(person, "character", one, content -> plans(content, first, null));
        }
        this.store(person, "character", mira, content -> plans(content, first, tom));
        final Actor bot = new Actor(this.olga, this.agent.withCall(UUID.randomUUID()));
        this.store(bot, "character", mira, content -> {
            final ObjectNode reuse = reuse(content);
            reuse.putObject("character").put("document", aiko.toString());
            reuse.put("plan", StableIds.next());
        });
        this.store(person, "character", mira, content -> {
            final ObjectNode reuse = reuse(content);
            reuse.put("plan", StableIds.next());
            if (!later) {
                reuse.putObject("character").put("document", ben.toString());
            }
        });
        final JsonNode chosen = this.content(mira);
        this.store(bot, "character", mira, content -> reuse(content).put("plan", StableIds.next()));
        if (later) {
            this.store(person, "character", mira, content ->
                    reuse(content).putObject("character").put("document", ben.toString()));
        }
        final JsonNode built = this.content(mira);

        final RevertResult result = this.undo();

        assertThat(result.documents()).allMatch(document -> document.refused() == null);
        assertThat(this.content(mira)).isEqualTo(later ? built : chosen);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"MERGED,false", "BACK_BY_THE_AGENT,false", "BACK_BY_THE_PERSON,false", "BACK_TO_WHERE_IT_STOOD,true",
            "CHOSEN_BEFORE_THE_MERGED,true"})
    @DisplayName("the undo leaves only a character and a plan that stood there together, however their writes merged")
    void undoLeavesWhatStoodTogether(@NotNull final String changed, final boolean goesBack) {
        final Actor person = Actor.of(this.olga);
        final Actor bot = new Actor(this.olga, this.agent.withCall(UUID.randomUUID()));
        final UUID tom = this.create(person, "character", "Tom");
        final UUID ben = this.create(person, "character", "Ben");
        final String first = StableIds.next();
        final UUID mira = this.create(person, "character", "Mira");
        this.store(person, "character", mira, content -> plans(content, first, tom));
        this.pass();
        JsonNode chosen = this.content(mira);
        switch (changed) {
            case "MERGED" -> {
                this.reuse(bot, mira, null, StableIds.next());
                this.reuse(person, mira, ben, null);
                this.reuse(bot, mira, null, StableIds.next());
            }
            case "BACK_BY_THE_AGENT" -> {
                this.reuse(bot, mira, ben, null);
                this.reuse(person, mira, null, StableIds.next());
                this.reuse(new Actor(this.olga, this.agent.withCall(UUID.randomUUID())), mira, tom, StableIds.next());
            }
            case "BACK_BY_THE_PERSON" -> {
                this.reuse(person, mira, ben, StableIds.next());
                this.reuse(bot, mira, null, StableIds.next());
                this.reuse(person, mira, tom, null);
            }
            case "BACK_TO_WHERE_IT_STOOD" -> {
                this.reuse(person, mira, ben, null);
                this.reuse(bot, mira, null, StableIds.next());
                this.reuse(person, mira, tom, null);
            }
            default -> {
                assertThat(changed).isEqualTo("CHOSEN_BEFORE_THE_MERGED");
                this.reuse(person, mira, ben, null);
                chosen = this.content(mira);
                this.reuse(bot, mira, null, StableIds.next());
                this.reuse(bot, mira, null, StableIds.next());
            }
        }
        final JsonNode built = this.content(mira);

        final RevertResult result = this.undo();

        assertThat(this.content(mira)).isEqualTo(goesBack ? chosen : built);
        assertThat(result.documents()).singleElement().satisfies(document -> {
            assertThat(document.refused()).isNull();
            assertThat(document.left()).extracting(left -> left.path().segments().getLast().name())
                    .isEqualTo(goesBack ? List.of() : List.of("plan"));
            assertThat(document.left()).allMatch(left -> left.by().agent() == null);
        });
    }

    /**
     * Returns the seeds: 1 and 2 in the gate, all eight in the long run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13, 21, 34);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("no undo leaves a character and a plan nobody chose together, and what stays is listed")
    void undoOfAnySequence(final long seed) {
        final ChaosRun run = new ChaosRun("character and plan changed in turn, then undone", seed);
        final Actor person = Actor.of(this.olga);
        final List<UUID> characters = List.of(this.create(person, "character", "Tom"),
                this.create(person, "character", "Aiko"), this.create(person, "character", "Ben"));
        final List<String> plans = List.of(StableIds.next(), StableIds.next(), StableIds.next());
        for (int sequence = 0; sequence < 40; sequence++) {
            final UUID mira = this.create(person, "character", "Mira " + sequence);
            this.store(person, "character", mira, content -> plans(content, plans.getFirst(),
                    characters.getFirst()));
            final ReuseModel model = new ReuseModel(characters.getFirst().toString(), plans.getFirst());
            Actor bot = new Actor(this.olga, this.agent.withCall(UUID.randomUUID()));
            run.step("sequence " + sequence);
            // What happened to the characters before tells nothing about this one.
            this.jdbc.update("delete from content_change");
            this.jdbc.update("delete from document_change");
            if (run.chance(0.7)) {
                this.pass();
                model.pass();
            }
            for (int step = 3 + run.below(6); step > 0; step--) {
                if (run.chance(0.1)) {
                    run.step("an hour passes");
                    this.pass();
                    model.pass();
                }
                if (run.chance(0.1)) {
                    this.undo(run, mira, model, run.chance(0.7));
                    continue;
                }
                final boolean agents = run.chance(0.55);
                if (run.chance(0.4)) {
                    bot = new Actor(this.olga, this.agent.withCall(UUID.randomUUID()));
                }
                final int which = run.below(5);
                final UUID character = which < 3 ? run.pick(characters) : null;
                final String plan = which > 1 ? run.pick(plans) : null;
                run.step((agents ? "the agent's call " + bot.agent().callId() : "the person") + " sets " + character
                        + ", " + plan);
                this.reuse(agents ? bot : person, mira, character, plan);
                model.write(agents, character == null ? null : character.toString(), plan);
            }
            final boolean all = run.chance(0.7);
            this.undo(run, mira, model, all);
            final List<String> once = this.reused(mira);
            this.undo(run, mira, model, all);
            run.require(this.reused(mira).equals(once), () -> "a second undo changed " + once);
        }
    }

    /**
     * Undoes the agent's last run or all its work in one character, and checks what is stored and listed.
     *
     * @param run   the run
     * @param mira  the character
     * @param model what was written in it
     * @param all   whether to undo everything, not only the last run
     */
    private void undo(@NotNull final ChaosRun run,
                      @NotNull final UUID mira,
                      @NotNull final ReuseModel model,
                      final boolean all) {
        run.step("undo of " + (all ? "everything" : "the last run"));
        final RevertScope scope = new RevertScope(this.agent.connectionId(), all ? RevertWindow.ALL
                : RevertWindow.LAST_RUN, mira);
        final RevertResult result = this.reverts.run(Actor.of(this.olga), scope,
                this.reverts.preview(Actor.of(this.olga), scope).token());
        run.require(result.ran(), () -> "the undo did not run");
        final List<String> listed = new ArrayList<>();
        result.documents().forEach(document -> {
            run.require(document.refused() == null, () -> "refused: " + document.refused());
            document.left().forEach(left -> listed.add(left.path().toString()));
        });
        final List<String> stored = this.reused(mira);
        final String wrong = model.undone(all, stored, listed.stream().anyMatch(path -> path.endsWith(
                "/reuse/character/document")), listed.stream().anyMatch(path -> path.endsWith("/reuse/plan")));
        run.require(wrong == null, () -> wrong + ": stored " + stored + ", listed " + listed);
    }

    /**
     * Lets an hour pass: everything stored in the content history and the activity so far lies an hour further back.
     */
    private void pass() {
        this.jdbc.update("update document_change set changed_at = changed_at - interval '1' hour");
        this.jdbc.query("select id, changed_at from content_change", result -> {
            final UUID id = result.getObject("id", UUID.class);
            this.jdbc.update("update content_change set id = ?, changed_at = ? where id = ?", new UUID(
                    id.getMostSignificantBits() - (Duration.ofHours(1).toMillis() << 16),
                    id.getLeastSignificantBits()), result.getObject("changed_at", OffsetDateTime.class).minusHours(1),
                    id);
        });
    }

    /**
     * Reads which character and plan a character reuses.
     *
     * @param mira the character
     * @return the other character and the plan
     */
    @NotNull
    private List<String> reused(@NotNull final UUID mira) {
        final ObjectNode reuse = reuse((ObjectNode) this.content(mira));
        return List.of(reuse.path("character").path("document").stringValue(), reuse.path("plan").stringValue());
    }

    /**
     * Changes which character and plan a character reuses.
     *
     * @param actor     who does it
     * @param mira      the character
     * @param character the other character, or {@code null} to keep it
     * @param plan      the plan, or {@code null} to keep it
     */
    private void reuse(@NotNull final Actor actor,
                       @NotNull final UUID mira,
                       @Nullable final UUID character,
                       @Nullable final String plan) {
        this.store(actor, "character", mira, content -> {
            if (character != null) {
                reuse(content).putObject("character").put("document", character.toString());
            }
            if (plan != null) {
                reuse(content).put("plan", plan);
            }
        });
    }

    /**
     * Deletes a character as the person in the explorer.
     *
     * @param id        the character
     * @param confirmed the documents built on it that the person decided to let go on without it
     * @return the deletion, to undo it
     */
    @NotNull
    private UUID deleteByHand(@NotNull final UUID id, @NotNull final List<UUID> confirmed) {
        final HttpTestClient.Answer answer = this.owner.send("POST", "/api/v1/projects/" + this.project
                + "/entries/deletions", HttpTestClient.json(Map.of("entries", List.of(Map.of("entry", "document", "id",
                id, "version", this.version(id))), "confirmedUsers", confirmed)));
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return UUID.fromString(answer.tree().get("deletion").stringValue());
    }

    /**
     * Finds what the second plan of a character reuses.
     *
     * @param content the character's content, from {@link #plans}
     * @return the reused plan
     */
    @NotNull
    private static ObjectNode reuse(@NotNull final ObjectNode content) {
        return (ObjectNode) content.path("values").path("schedule").path("planSets").get(0).path("plans").get(1)
                .path("body").path("reuse");
    }

    /**
     * Undoes everything the agent did.
     *
     * @return what the undo did
     */
    @NotNull
    private RevertResult undo() {
        final RevertScope scope = new RevertScope(this.agent.connectionId(), RevertWindow.ALL, null);
        final RevertResult result = this.reverts.run(Actor.of(this.olga), scope,
                this.reverts.preview(Actor.of(this.olga), scope).token());
        assertThat(result.ran()).isTrue();
        return result;
    }

    /**
     * Reads a document's content.
     *
     * @param id the document
     * @return the content
     */
    @NotNull
    private JsonNode content(@NotNull final UUID id) {
        return this.documents.read(this.project, id, this.olga).content();
    }

    /**
     * Gives a character a plan of its own, and one that reuses the plan of another character.
     *
     * @param content the character's content, changed in place
     * @param plan    the id of the own plan of every character
     * @param other   the other character, or {@code null} for the own plan alone
     */
    private static void plans(@NotNull final ObjectNode content, @NotNull final String plan,
                              @Nullable final UUID other) {
        final ObjectNode set = content.withObjectProperty("values").putObject("schedule").putArray("planSets")
                .addObject();
        set.put("id", plan).put("name", "Always").put("onNoPlan", "STAY_HOME");
        set.putObject("when").putArray("all");
        final ArrayNode plans = set.putArray("plans");
        final ObjectNode own = plans.addObject();
        own.put("id", plan).put("name", "Own");
        own.putObject("when").putArray("all");
        own.putObject("body").putArray("stops");
        if (other != null) {
            final ObjectNode reusing = plans.addObject();
            reusing.put("id", StableIds.next()).put("name", "Like the other");
            reusing.putObject("when").putArray("all");
            final ObjectNode reuse = reusing.putObject("body").putObject("reuse");
            reuse.putObject("character").put("document", other.toString());
            reuse.put("plan", plan);
        }
    }

    /**
     * Creates an archetype and two characters built on it.
     *
     * @param actor          who creates them
     * @param archetypeFirst whether the archetype is created before the characters
     * @return the archetype and the characters
     */
    @NotNull
    private List<UUID> chain(@NotNull final Actor actor, final boolean archetypeFirst) {
        UUID elder = archetypeFirst ? this.create(actor, "archetype", "Elder") : null;
        final UUID mira = this.create(actor, "character", "Mira");
        final UUID aiko = this.create(actor, "character", "Aiko");
        if (elder == null) {
            elder = this.create(actor, "archetype", "Elder");
        }
        // An edit names a version from 1 on, which a document has once somebody saved it.
        this.store(actor, "archetype", elder, content -> content.putObject("fields").put("voice", "deep"));
        this.inherit(actor, mira, elder);
        this.inherit(actor, aiko, elder);
        return List.of(elder, mira, aiko);
    }

    /**
     * Orders documents.
     *
     * @param all   the documents
     * @param first whether the first stays first
     * @return the documents, reversed unless {@code first}
     */
    @NotNull
    private static List<UUID> ordered(@NotNull final List<UUID> all, final boolean first) {
        final List<UUID> order = new ArrayList<>(all);
        if (!first) {
            Collections.reverse(order);
        }
        return order;
    }

    /**
     * Deletes documents in one call of the agent.
     *
     * @param ids     the documents, in the call's order
     * @param suggest whether the call only suggests it
     * @return what became of the call
     */
    @NotNull
    private EditApplication call(@NotNull final List<UUID> ids, final boolean suggest) {
        return this.call(UUID.randomUUID(), ids, suggest);
    }

    /**
     * Deletes documents in one call of the agent.
     *
     * @param callId  the call
     * @param ids     the documents, in the call's order
     * @param suggest whether the call only suggests it
     * @return what became of the call
     */
    @NotNull
    private EditApplication call(@NotNull final UUID callId, @NotNull final List<UUID> ids, final boolean suggest) {
        final Actor bot = new Actor(this.olga, this.agent.withCall(callId));
        final List<Edit> edits = new ArrayList<>();
        for (final UUID id : ids) {
            edits.add(new Edit.DocumentEdit(Edit.DocumentAction.DELETE, DocumentRef.of(id.toString()),
                    this.version(id), null, null, null, null));
        }
        return ActingAs.call(bot, () -> this.router.apply(bot, this.project, this.permissions.of(this.project, bot),
                "core.npc", edits, suggest, () -> false));
    }

    /**
     * Creates a document.
     *
     * @param actor who creates it
     * @param type  the type
     * @param name  the name
     * @return the id
     */
    @NotNull
    private UUID create(@NotNull final Actor actor, @NotNull final String type, @NotNull final String name) {
        return ActingAs.call(actor, () -> this.documents.create(this.project, "core.npc", type, name, null,
                actor.person())).id();
    }

    /**
     * Builds a character on an archetype.
     *
     * @param actor     who does it
     * @param character the character
     * @param archetype the archetype
     */
    private void inherit(@NotNull final Actor actor, @NotNull final UUID character, @NotNull final UUID archetype) {
        this.store(actor, "character", character, content -> content.putObject("inherits").putObject("archetype")
                .put("document", archetype.toString()));
    }

    /**
     * Saves a document with a change.
     *
     * @param actor  who saves it
     * @param type   its type
     * @param id     the document
     * @param change changes the content
     */
    private void store(@NotNull final Actor actor,
                       @NotNull final String type,
                       @NotNull final UUID id,
                       @NotNull final Consumer<ObjectNode> change) {
        ActingAs.call(actor, () -> {
            final ObjectNode content = (ObjectNode) this.documents.read(this.project, id, actor.person()).content()
                    .deepCopy();
            change.accept(content);
            return this.documents.replace(this.project, id, content, this.documents.definition("core.npc", type)
                    .currentVersion().getVersion(), this.version(id), actor.person());
        });
    }

    /**
     * Reads a document's version.
     *
     * @param id the document
     * @return the version
     */
    private long version(@NotNull final UUID id) {
        return this.rows.findById(id).orElseThrow().version();
    }
}
