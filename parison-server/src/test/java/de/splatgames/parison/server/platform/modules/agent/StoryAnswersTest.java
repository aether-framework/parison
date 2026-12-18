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

package de.splatgames.parison.server.platform.modules.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.problem.service.ProblemChecks;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.platform.mcp.tool.ToolDispatcher;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A document of a story hidden from a member reads like one that does not exist: the member's problems list, the
 * story's service and every answer of the story's tools are the same, byte for byte, before and after the owner
 * deletes it.
 *
 * <p>The answers are compared whole, so a field added later is compared without a change here.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:storyanswers;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class StoryAnswersTest {

    /**
     * The Story module.
     */
    @NotNull
    private static final String STORY = "core.story";

    /**
     * The flag the gate sets and the village needs.
     */
    @NotNull
    private static final String KEY = "019b0000-0000-7000-8000-000000000001";

    /**
     * The flag the village sets and the gate needs.
     */
    @NotNull
    private static final String BIRD = "019b0000-0000-7000-8000-000000000002";

    /**
     * The most characters of one answer where no administrator set another limit.
     */
    private static final int ANSWER = 100_000;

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
     * Computes what somebody may do.
     */
    @Autowired
    private Permissions permissions;

    /**
     * Opens calls as the server does for module code.
     */
    @Autowired
    private ModuleCalls calls;

    /**
     * Knows the loaded modules.
     */
    @Autowired
    private ModuleRegistry registry;

    /**
     * Stores agent connections.
     */
    @Autowired
    private AgentConnections connections;

    /**
     * Runs tools as the endpoint does.
     */
    @Autowired
    private ToolDispatcher dispatcher;

    /**
     * Runs the checks, for waiting until they settled.
     */
    @Autowired
    private ProblemChecks checks;

    /**
     * Writes settings.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The owner of the project.
     */
    private HttpTestClient owner;

    /**
     * A member who does not see the folder.
     */
    private HttpTestClient member;

    /**
     * The member's account.
     */
    private UserEntity memberAccount;

    /**
     * The path of the project.
     */
    private String project;

    /**
     * The project's id.
     */
    private UUID projectId;

    /**
     * The folder only the owner sees.
     */
    private String folder;

    /**
     * The documents' ids by the name this test gives them.
     */
    @NotNull
    private final Map<String, String> ids = new LinkedHashMap<>();

    /**
     * Creates the test class.
     */
    StoryAnswersTest() {
        // JUnit instantiates it.
    }

    /**
     * Returns the document to hide and hints that only appear, for the member, because it is hidden.
     *
     * @return the names and codes
     */
    @NotNull
    static Stream<Arguments> hidden() {
        return Stream.of(arguments("story", List.of("point-loose")),
                arguments("gate", List.of("flag-not-set", "flag-not-needed", "thread-one-point",
                        "person-in-no-point")),
                arguments("miraArc", List.of("person-without-arc", "slot-gone", "thread-gone")),
                arguments("mira", List.of("person-gone", "arc-person-gone")),
                arguments("world", List.of("flag-gone")),
                arguments("removed", List.of()));
    }

    /**
     * Creates the project, its member and its folder.
     */
    @BeforeEach
    void createProject() {
        AgentSignIn.agents(this.jdbc, true, false);
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = admin.createUser(this.port, "ovid" + run);
        this.member = admin.createUser(this.port, "mona" + run);
        this.memberAccount = this.users.findByUsername("mona" + run).orElseThrow();
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Tale")))
                .location();
        this.projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc", STORY)) {
            assertThat(this.owner.send("PUT", this.project + "/modules/" + module, null).status()).as(module)
                    .isLessThan(300);
        }
        assertThat(this.owner.send("PUT", this.project + "/members/mona" + run,
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        final JsonNode created = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", "Secret"))).tree();
        this.folder = created.get("id").stringValue();
        assertThat(this.owner.send("PUT", this.project + "/folders/" + this.folder + "/access",
                HttpTestClient.json(Map.of("view", Map.of("restricted", true, "teams", List.of(), "people",
                        List.of()), "version", created.path("version").asLong(0)))).status()).isEqualTo(200);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("hidden")
    @DisplayName("a hidden document gives a member and their agent the same answers as a missing one")
    void hiddenReadsAsMissing(@NotNull final String subject, @NotNull final List<String> hints) {
        this.createStory(subject);
        final Actor agent = this.connect(this.memberAccount);

        final Map<String, String> hidden = this.answers(agent);

        assertThat(hints).allSatisfy(code -> assertThat(hidden.get("story")).contains("\"" + code + "\""));
        assertThat(hidden.get("point idea")).as("the member sees the rest").contains(this.ids.get("idea"));
        this.delete(subject);
        final Map<String, String> missing = this.answers(agent);
        assertThat(missing).allSatisfy((question, answer) -> assertThat(hidden.get(question)).as(question)
                .isEqualTo(answer));
        assertThat(missing).hasSameSizeAs(hidden);
    }

    @ParameterizedTest
    @ValueSource(ints = {300, 2_000})
    @DisplayName("the story and its points are answered within the limit of one answer")
    void answersWithinLimits(final int moments) {
        this.createLongStory(moments);
        final Actor agent = this.connect(this.memberAccount);

        final JsonNode story = this.within(agent, "story__story_read", Map.of());
        assertThat(story.at("/counts/points").intValue()).isEqualTo(moments);
        assertThat(story.at("/points").size() + story.at("/more/points").intValue()).isEqualTo(moments);

        final Set<String> points = new LinkedHashSet<>();
        int more = moments;
        while (more > 0) {
            final JsonNode page = this.within(agent, "story__story_read", Map.of("only", "POINTS", "skip",
                    points.size()));
            page.get("points").forEach(point -> assertThat(points.add(point.stringValue())).isTrue());
            more = page.at("/more/points").intValue();
        }
        assertThat(points).hasSize(moments);

        final List<String> ids = List.copyOf(points).subList(moments - 50, moments);
        final JsonNode read = this.within(agent, "story__points_read", Map.of("ids", ids));
        assertThat(read.get("left")).isEmpty();
        assertThat(read.get("points")).extracting(point -> point.get("id").stringValue())
                .containsExactlyElementsOf(ids);
    }

    /**
     * Calls a tool and checks that its answer is well within what one answer may hold.
     *
     * @param agent the agent
     * @param tool  the tool's published name
     * @param input the input without the project
     * @return the answer's structure
     */
    @NotNull
    private JsonNode within(@NotNull final Actor agent, @NotNull final String tool,
                            @NotNull final Map<String, Object> input) {
        final ToolOutcome outcome = this.call(agent, tool, input);
        assertThat(outcome.error()).as(outcome.text()).isFalse();
        final JsonNode structured = Objects.requireNonNull(outcome.structured());
        assertThat(outcome.text()).hasSizeLessThan(ANSWER);
        assertThat(structured.toString()).hasSizeLessThan(ANSWER);
        return structured;
    }

    /**
     * Creates a story of many points as the owner: eight threads, twelve parts, forty people with arcs and sixty
     * flags.
     *
     * @param moments how many points, the one they are copied from included
     */
    private void createLongStory(final int moments) {
        this.create("", "core.world", "world", "world");
        this.create("", "core.npc", "character", "person");
        this.create("", STORY, "story", "story");
        this.create("", STORY, "point", "moment");
        this.create("", STORY, "arc", "arc");
        final List<String> flags = IntStream.range(0, 60).mapToObj(flag -> KEY.substring(0, 32)
                + (1_000 + flag)).toList();
        this.change("world", JSON.writeValueAsString(Map.of("flags", flags.stream().map(flag -> Map.of("id", flag,
                "key", "flag_" + flags.indexOf(flag), "description", "", "start", false)).toList())));
        this.change("story", JSON.writeValueAsString(Map.of("logline", "A trader finds a map.", "threads",
                IntStream.range(0, 8).mapToObj(thread -> Map.of("id", "t" + thread, "name", "Thread " + thread,
                        "color", "", "question", "Who is it?")).toList(),
                "slots", IntStream.range(0, 12).mapToObj(slot -> Map.of("id", "s" + slot, "shapeSlot",
                        "acme-" + slot, "answer", "They leave.", "state", "open")).toList())));
        final List<String> people = IntStream.range(0, 40).mapToObj(person -> this.copy("person", "Person " + person,
                null)).toList();
        people.forEach(person -> this.copy("arc", "Arc of " + person, JSON.writeValueAsString(Map.of("character",
                Map.of("character", Map.of("document", person)), "role", "lead", "want", "A home. ".repeat(10), "lack",
                "", "flaw", "", "matters", "", "voice", "", "change", ""))));
        IntStream.range(1, moments).forEach(moment -> this.copy("moment", "Moment " + moment,
                JSON.writeValueAsString(Map.of("title", "Moment " + moment, "summary",
                        "They meet at the old mill and talk. ".repeat(6), "slotId", "s" + moment % 12, "state",
                        "drafted", "rank", "a" + (100_000 + moment) + "5", "threads",
                        List.of(Map.of("id", "t" + moment % 8)),
                        "people", List.of(personIn("c1", people.get(moment % 40)),
                        personIn("c2", people.get(moment / 40 % 40))),
                        "flags", List.of(flag("f1", flags.get(moment % 60), "needs"), flag("f2",
                                flags.get((moment + 7) % 60), "sets"))))));
    }

    /**
     * Writes somebody who is in a point.
     *
     * @param id     the id of the entry
     * @param person the character's document
     * @return the entry
     */
    @NotNull
    private static Map<String, Object> personIn(@NotNull final String id, @NotNull final String person) {
        return Map.of("id", id, "character", Map.of("character", Map.of("document", person)));
    }

    /**
     * Copies a document in the database, which is much faster than creating each over the interface.
     *
     * @param model   the name of the document to copy
     * @param name    the name of the copy
     * @param content the content as JSON, with {@code ${name}} where an id belongs; {@code null} for the model's own
     * @return the id of the copy
     */
    @NotNull
    private String copy(@NotNull final String model, @NotNull final String name, @Nullable final String content) {
        final UUID id = UUID.randomUUID();
        this.jdbc.sql("""
                INSERT INTO document (id, project_id, module_id, type_name, name, name_key, folder_id, data_version,
                    content, created_at, updated_at, version, head_revision)
                SELECT :id, project_id, module_id, type_name, :name, :name, folder_id, data_version,
                    COALESCE(CAST(:content AS TEXT), content), created_at, updated_at, 0, 0
                FROM document WHERE id = :model""").param("id", id).param("name", name)
                .param("content", content == null ? null : this.filled(content))
                .param("model", UUID.fromString(this.ids.get(model))).update();
        return id.toString();
    }

    /**
     * Fills the ids of documents into JSON.
     *
     * @param content the JSON with {@code ${name}} where the id of a document belongs
     * @return the JSON
     */
    @NotNull
    private String filled(@NotNull final String content) {
        String filled = content;
        for (final Map.Entry<String, String> id : this.ids.entrySet()) {
            filled = filled.replace("${" + id.getKey() + "}", id.getValue());
        }
        return filled;
    }

    /**
     * Collects everything the story tells the member.
     *
     * @param agent the member's agent
     * @return the answers by what was asked
     */
    @NotNull
    private Map<String, String> answers(@NotNull final Actor agent) {
        final Map<String, String> answers = new LinkedHashMap<>();
        answers.put("problems", this.problems());
        answers.put("service", this.reading(Actor.of(this.memberAccount)));
        answers.put("agent's service", this.reading(agent));
        answers.put("story", this.told(this.call(agent, "story__story_read", Map.of())));
        answers.put("story in German", this.told(this.call(agent, "story__story_read", Map.of("language", "de"))));
        for (final String only : List.of("PARTS", "THREADS", "PEOPLE", "FLAGS", "POINTS", "HINTS")) {
            answers.put("only " + only, this.told(this.call(agent, "story__story_read", Map.of("only", only))));
        }
        List.of(Map.entry("thread", "rival"), Map.entry("thread", "lost"), Map.entry("part", "s1"),
                Map.entry("part", "gone"), Map.entry("flag", "has_key"), Map.entry("flag", "saw_bird"))
                .forEach(filter -> answers.put(filter.toString(), this.told(this.call(agent, "story__story_read",
                        Map.of(filter.getKey(), filter.getValue())))));
        this.ids.forEach((name, id) -> {
            answers.put("person " + name, this.told(this.call(agent, "story__story_read", Map.of("person", id))));
            answers.put("point " + name, this.told(this.call(agent, "story__points_read",
                    Map.of("ids", List.of(id)))));
        });
        return answers;
    }

    /**
     * Reads the member's problems list once the checks settled.
     *
     * @return the list as sent
     */
    @NotNull
    private String problems() {
        for (int attempt = 0; attempt < 10; attempt++) {
            try {
                assertThat(this.checks.awaitIdle(Patience.of(Duration.ofSeconds(20))))
                        .as("the checks settle in time").isTrue();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for the checks", interrupted);
            }
            final HttpTestClient.Answer answer = this.member.send("GET", this.project + "/problems", null);
            assertThat(answer.status()).as(answer.body()).isEqualTo(200);
            if (!answer.tree().get("checking").booleanValue()) {
                final ObjectNode list = (ObjectNode) answer.tree();
                // When the server looked is no answer of the story.
                list.get("problems").forEach(problem -> ((ObjectNode) problem).remove("computedAt"));
                return list.toString();
            }
        }
        throw new AssertionError("The problems never settled");
    }

    /**
     * Returns everything a tool answered.
     *
     * @param outcome the outcome
     * @return its text and its structure
     */
    @NotNull
    private String told(@NotNull final ToolOutcome outcome) {
        return outcome.error() + "\n" + outcome.text() + "\n" + outcome.structured();
    }

    /**
     * Creates the story with one document in the hidden folder.
     *
     * @param hidden the document to hide
     */
    private void createStory(@NotNull final String hidden) {
        this.create(hidden, "core.world", "world", "world");
        for (final String character : List.of("mira", "oskar", "tessa")) {
            this.create(hidden, "core.npc", "character", character);
        }
        // A moment written before the project has a story keeps a slot and a thread the story never gets: the
        // point's guard judges new threads against a story only once there is one.
        this.create(hidden, STORY, "point", "removed");
        this.change("removed", """
                {"slotId": "gone", "threads": [{"id": "lost"}], "rank": "3"}""");
        this.create(hidden, STORY, "story", "story");
        for (final String point : List.of("village", "gate", "idea")) {
            this.create(hidden, STORY, "point", point);
        }
        this.create(hidden, STORY, "arc", "miraArc");
        this.create(hidden, STORY, "arc", "tessaArc");
        this.change("world", "{\"flags\": [{\"id\": \"" + KEY + "\", \"key\": \"has_key\", \"description\": \"\","
                + " \"start\": false}, {\"id\": \"" + BIRD + "\", \"key\": \"saw_bird\", \"description\": \"\", "
                + "\"start\": false}]}");
        this.change("story", """
                {"logline": "A trader finds a map.",
                 "threads": [{"id": "main", "name": "Main", "color": "", "question": ""},
                             {"id": "rival", "name": "The rival", "color": "", "question": ""}],
                 "slots": [{"id": "s1", "shapeSlot": "acme-own", "answer": "", "state": "open"}]}""");
        this.change("village", point("s1", List.of("main", "rival"), List.of("mira", "oskar"), KEY, BIRD));
        this.change("gate", point("s1", List.of("main", "rival"), List.of("mira", "tessa"), BIRD, KEY));
        this.change("miraArc", "{\"character\": {\"character\": {\"document\": \"${mira}\"}}}");
        this.change("tessaArc", "{\"character\": {\"character\": {\"document\": \"${tessa}\"}}}");
    }

    /**
     * Writes the content of a point.
     *
     * @param slot    the slot
     * @param threads the threads
     * @param people  the names of the characters
     * @param needs   the flag it needs
     * @param sets    the flag it sets
     * @return the JSON, with the documents' names where their ids belong
     */
    @NotNull
    private static String point(@NotNull final String slot, @NotNull final List<String> threads,
                                @NotNull final List<String> people, @NotNull final String needs,
                                @NotNull final String sets) {
        return JSON.writeValueAsString(Map.of("slotId", slot,
                "threads", threads.stream().map(thread -> Map.of("id", thread)).toList(),
                "people", people.stream().map(person -> Map.of("id", "c-" + person, "character",
                        Map.of("character", Map.of("document", "${" + person + "}")))).toList(),
                "flags", List.of(flag("f1", needs, "needs"), flag("f2", sets, "sets"))));
    }

    /**
     * Writes the use of a flag.
     *
     * @param id      the id of the entry
     * @param flag    the flag
     * @param meaning whether the point needs or sets it
     * @return the entry
     */
    @NotNull
    private static Map<String, Object> flag(@NotNull final String id, @NotNull final String flag,
                                            @NotNull final String meaning) {
        return Map.of("id", id, "flag", Map.of("world", Map.of("document", "${world}"), "flag", flag), "meaning",
                meaning);
    }

    /**
     * Reads the story through its service as another module of the project does.
     *
     * @param actor the person or agent
     * @return everything the reading holds, as text
     */
    @NotNull
    private String reading(@NotNull final Actor actor) {
        final ServiceRef<?> ref = Objects.requireNonNull(this.registry.find(ModuleId.of(STORY)).orElseThrow()
                .definition()).services().stream().<ServiceRef<?>>map(ServiceDefinition::ref).findFirst()
                .orElseThrow();
        try (ModuleCall call = this.calls.open(this.permissions.of(this.projectId, actor), actor, this.projectId,
                ModuleId.of(STORY))) {
            final Object service = call.services().find(ref).orElseThrow();
            return ref.type().getMethod("reading").invoke(service).toString();
        } catch (final ReflectiveOperationException failure) {
            throw new LinkageError("The service is called another way", failure);
        }
    }

    /**
     * Connects an agent that may read every module of the story.
     *
     * @param person the person it belongs to
     * @return the agent
     */
    @NotNull
    private Actor connect(@NotNull final UserEntity person) {
        final Map<String, ModuleGrant> granted = new LinkedHashMap<>();
        for (final String module : List.of(STORY, "core.npc", "core.world", "core.translation")) {
            granted.put(module, new ModuleGrant(List.of(), List.of(Action.READ), Map.of(), false));
        }
        final UUID connection = this.connections.connect(new ConnectionRequest(person.id(), "test-client", "Claude",
                "claude.ai", "Reader", false, AgentMode.ACCEPT_ALL, new ConnectionGrant(List.of(new ProjectGrant(
                        this.projectId.toString(), Optional.empty(), Optional.empty(), granted, false))))).id();
        return new Actor(person, new AgentRef(connection, "Reader", false, "test-client", null));
    }

    /**
     * Calls a tool as the endpoint does.
     *
     * @param agent the agent
     * @param tool  the tool's published name
     * @param input the input without the project
     * @return the outcome
     */
    @NotNull
    private ToolOutcome call(@NotNull final Actor agent, @NotNull final String tool,
                             @NotNull final Map<String, Object> input) {
        final Map<String, Object> arguments = new LinkedHashMap<>(input);
        arguments.put("project", this.projectId.toString());
        return this.dispatcher.call(agent, tool, JSON.valueToTree(arguments), () -> false);
    }

    /**
     * Creates a document as the owner.
     *
     * @param hidden the name of the document that goes into the hidden folder
     * @param module the module
     * @param type   the type
     * @param name   the name
     */
    private void create(@NotNull final String hidden, @NotNull final String module, @NotNull final String type,
                        @NotNull final String name) {
        final Map<String, Object> body = new LinkedHashMap<>(Map.of("module", module, "type", type, "name", name));
        if (name.equals(hidden)) {
            body.put("folder", this.folder);
        }
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.ids.put(name, created.tree().get("summary").get("id").stringValue());
    }

    /**
     * Replaces fields of a document.
     *
     * @param name    the document
     * @param changed the fields as JSON, with {@code ${name}} where the id of another document belongs
     */
    private void change(@NotNull final String name, @NotNull final String changed) {
        final String path = this.project + "/documents/" + this.ids.get(name);
        final JsonNode document = this.owner.send("GET", path, null).tree();
        final ObjectNode content = (ObjectNode) document.get("content").deepCopy();
        JSON.readTree(this.filled(changed)).properties()
                .forEach(field -> content.set(field.getKey(), field.getValue()));
        final HttpTestClient.Answer saved = this.owner.send("PUT", path + "/content", HttpTestClient.json(Map.of(
                "dataVersion", document.get("summary").get("dataVersion").intValue(), "content", content, "version",
                document.get("summary").get("version").longValue())));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Deletes a document as the owner.
     *
     * @param name the document
     */
    private void delete(@NotNull final String name) {
        final String path = this.project + "/documents/" + this.ids.get(name);
        final long version = this.owner.send("GET", path, null).tree().get("summary").get("version").longValue();
        assertThat(this.owner.send("DELETE", path + "?version=" + version, null).status()).isBetween(200, 299);
    }
}
