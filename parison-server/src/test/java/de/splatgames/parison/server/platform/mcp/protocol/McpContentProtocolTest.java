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

package de.splatgames.parison.server.platform.mcp.protocol;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionChange;
import de.splatgames.parison.server.platform.mcp.content.DeskFixture;
import de.splatgames.parison.server.platform.mcp.content.document.DocumentAddress;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
 * Prompts, resources, completions and the core tools over real HTTP, for both protocol generations, signed in the way
 * a client signs in.
 *
 * <p>The agent belongs to the administrator, who owns a project with notes of {@code test.desk} and a roster of
 * {@code test.contributor}; its grant reaches both modules. The tests check the capabilities each generation
 * announces, the shapes of lists, renderings with embedded resources, reads, completions and errors with their codes,
 * the paging of the resource list with a cursor, and that the core tools are listed with truthful annotations: the
 * reading ones read-only, the writing ones only while the grant allows writing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class McpContentProtocolTest {

    /**
     * The modern revision.
     */
    @NotNull
    private static final String MODERN = "2026-07-28";

    /**
     * The legacy revision the tests agree on.
     */
    @NotNull
    private static final String LEGACY = "2025-06-18";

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
     * Writes settings.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The connections.
     */
    @Autowired
    private AgentConnections connections;

    /**
     * Finds people.
     */
    @Autowired
    private UserRepository users;

    /**
     * The agent's access token.
     */
    private String token;

    /**
     * The agent's connection.
     */
    private UUID connection;

    /**
     * The project.
     */
    private UUID project;

    /**
     * The first note.
     */
    private UUID note;

    /**
     * The roster.
     */
    private UUID roster;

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
     * Switches agents on, creates the project with its documents, connects an agent and grants it both modules.
     */
    @BeforeEach
    void connect() {
        AgentSignIn.agents(this.jdbc, true, true);
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final String path = browser.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Content " + UUID.randomUUID()))).location();
        this.project = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
        for (final String module : List.of(DeskFixture.ID, ContributorFixture.ID)) {
            assertThat(browser.send("PUT", path + "/modules/" + module, null).status()).isEqualTo(200);
        }
        this.note = create(browser, path, DeskFixture.ID, "note", "Harbor note");
        create(browser, path, DeskFixture.ID, "note", "Market note");
        this.roster = create(browser, path, ContributorFixture.ID, "roster", "Cast");
        final UserEntity admin = this.users.findByUsername("admin").orElseThrow();
        // The connection this sign-in makes is the one that was not there before; picking the newest by its creation
        // time could pick an earlier test's connection created in the same instant.
        final Set<UUID> before = this.connections.of(admin.id()).stream().map(AgentConnection::id)
                .collect(Collectors.toSet());
        this.token = new AgentSignIn(this.port).connect(browser).access();
        final List<AgentConnection> made = this.connections.of(admin.id()).stream()
                .filter(found -> !before.contains(found.id())).toList();
        assertThat(made).as("the sign-in made exactly one connection").hasSize(1);
        this.connection = made.getFirst().id();
        this.grant(List.of(Action.READ, Action.ADD, Action.CHANGE));
    }

    @Test
    @DisplayName("modern: discover announces prompts, resources and completions")
    void modernCapabilities() {
        final JsonNode capabilities = this.modern("server/discover", Map.of(), null).tree().path("result")
                .path("capabilities");

        assertThat(capabilities.has("prompts")).isTrue();
        assertThat(capabilities.has("resources")).isTrue();
        assertThat(capabilities.has("completions")).isTrue();
    }

    @Test
    @DisplayName("modern: a prompt lists with the host's project argument and renders with its resources embedded")
    void modernPrompt() {
        final JsonNode list = this.modern("prompts/list", Map.of(), null).tree().path("result");
        final JsonNode review = named(list.path("prompts"), DeskFixture.REVIEW);
        assertThat(review.path("arguments").get(0).path("name").asString()).isEqualTo("project");
        assertThat(review.path("arguments").get(0).path("required").asBoolean(true)).isFalse();
        assertThat(review.path("arguments").get(1).path("name").asString()).isEqualTo("note");

        final JsonNode rendered = this.modern("prompts/get", Map.of("name", DeskFixture.REVIEW, "arguments",
                Map.of("note", this.note.toString())), DeskFixture.REVIEW).tree().path("result");
        final JsonNode messages = rendered.path("messages");
        assertThat(messages.get(0).path("content").path("text").asString()).contains(this.note.toString());
        assertThat(messages.get(1).path("content").path("type").asString()).isEqualTo("resource");
        assertThat(messages.get(1).path("content").path("resource").path("uri").asString())
                .isEqualTo(DocumentAddress.json(this.project, this.note).uri());
        assertThat(messages.get(2).path("content").path("resource").path("text").asString()).startsWith("\n");

        final HttpTestClient.Answer hidden = this.modern("prompts/get", Map.of("name", DeskFixture.REVIEW,
                "arguments", Map.of("note", UUID.randomUUID().toString())), DeskFixture.REVIEW);
        assertThat(hidden.tree().path("error").path("code").asInt()).isEqualTo(-32602);
        assertThat(hidden.tree().path("error").path("message").asString()).startsWith("There is no resource");
    }

    @Test
    @DisplayName("modern: resources list, templates list, read and a missing resource answer with their shapes")
    void modernResources() {
        final JsonNode list = this.modern("resources/list", Map.of(), null).tree().path("result");
        final Set<String> uris = uris(list.path("resources"));
        assertThat(uris).contains(DocumentAddress.json(this.project, this.note).uri(),
                DocumentAddress.json(this.project, this.roster).inFormat("csv").uri());
        assertThat(list.path("cacheScope").asString()).isEqualTo("private");

        final JsonNode templates = this.modern("resources/templates/list", Map.of(), null).tree().path("result");
        final Set<String> addresses = new HashSet<>();
        templates.path("resourceTemplates").forEach(template -> addresses.add(template.path("uriTemplate")
                .asString()));
        assertThat(addresses).contains(DocumentAddress.JSON_TEMPLATE, DocumentAddress.FORMAT_TEMPLATE,
                DeskFixture.NOTE_TEXT);

        final String uri = DocumentAddress.json(this.project, this.note).uri();
        final JsonNode read = this.modern("resources/read", Map.of("uri", uri), uri).tree().path("result");
        assertThat(read.path("contents").get(0).path("mimeType").asString()).isEqualTo("application/json");
        assertThat(JSON.readTree(read.path("contents").get(0).path("text").asString()).has("title")).isTrue();

        final String csv = DocumentAddress.json(this.project, this.roster).inFormat("csv").uri();
        assertThat(this.modern("resources/read", Map.of("uri", csv), csv).tree().path("result").path("contents")
                .get(0).path("mimeType").asString()).isEqualTo("text/csv");

        final String missing = DocumentAddress.json(this.project, UUID.randomUUID()).uri();
        final HttpTestClient.Answer absent = this.modern("resources/read", Map.of("uri", missing), missing);
        assertThat(absent.tree().path("error").path("code").asInt()).isEqualTo(-32602);
    }

    @Test
    @DisplayName("both: a resource larger than one answer may be is refused with a sentence to narrow the request")
    void oversizedResource() {
        final String uri = DocumentAddress.json(this.project, this.note).uri();
        AgentSignIn.setting(this.jdbc, "agents.result-characters", "20");
        try {
            final JsonNode modern = this.modern("resources/read", Map.of("uri", uri), uri).tree();
            assertThat(modern.has("result")).isFalse();
            assertThat(modern.path("error").path("message").asString()).contains("too large to send")
                    .contains("narrow the request");
            assertThat(this.legacy("resources/read", Map.of("uri", uri)).tree().path("error").path("message")
                    .asString()).contains("narrow the request");
        } finally {
            this.jdbc.sql("DELETE FROM server_setting WHERE name = 'agents.result-characters'").update();
        }
        assertThat(this.modern("resources/read", Map.of("uri", uri), uri).tree().path("result").path("contents")
                .size()).isEqualTo(1);
    }

    @Test
    @DisplayName("both: reads, lists and completions count against the call limit and are in the call log")
    void contentCountsAgainstTheLimit() {
        AgentSignIn.setting(this.jdbc, "agents.calls-per-minute", "3");
        try {
            final String uri = DocumentAddress.json(this.project, this.note).uri();
            int served = 0;
            int limited = 0;
            for (int round = 0; round < 3; round++) {
                for (final HttpTestClient.Answer answer : List.of(
                        this.modern("resources/read", Map.of("uri", uri), uri),
                        this.legacy("resources/list", Map.of()),
                        this.modern("completion/complete", Map.of("ref", Map.of("type", "ref/prompt", "name",
                                DeskFixture.REVIEW), "argument", Map.of("name", "note", "value", "")), null))) {
                    if (answer.tree().has("result")) {
                        served++;
                    } else {
                        assertThat(answer.tree().path("error").path("code").asInt()).as(answer.body())
                                .isEqualTo(McpEndpoint.LIMITED);
                        limited++;
                    }
                }
            }

            assertThat(served).as("three calls a minute, whatever their method").isEqualTo(3);
            assertThat(limited).isEqualTo(6);
            final List<String> logged = this.jdbc.sql("SELECT method || ' ' || outcome FROM agent_call WHERE "
                    + "connection_id = :id").param("id", this.connection).query(String.class).list();
            assertThat(logged).contains("resources/read ok", "resources/list ok", "completion/complete ok")
                    .filteredOn(entry -> entry.endsWith(" limited")).hasSize(6);
        } finally {
            this.jdbc.sql("DELETE FROM server_setting WHERE name = 'agents.calls-per-minute'").update();
        }
    }

    @Test
    @DisplayName("modern: completions suggest a prompt's notes and a template's projects")
    void modernCompletions() {
        final JsonNode notes = this.modern("completion/complete", Map.of("ref", Map.of("type", "ref/prompt",
                "name", DeskFixture.REVIEW), "argument", Map.of("name", "note", "value", "")), null).tree()
                .path("result").path("completion").path("values");
        assertThat(texts(notes)).contains(this.note.toString());

        final JsonNode projects = this.modern("completion/complete", Map.of("ref", Map.of("type", "ref/resource",
                "uri", DocumentAddress.JSON_TEMPLATE), "argument", Map.of("name", "project", "value", "")), null)
                .tree().path("result").path("completion").path("values");
        assertThat(texts(projects)).contains(this.project.toString());
    }

    @Test
    @DisplayName("both: the resource list pages with a cursor that leads through every resource once")
    void paging() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        for (int index = 0; index < 40; index++) {
            create(browser, "/api/v1/projects/" + this.project, DeskFixture.ID, "note", "Note " + index);
        }
        final List<String> modern = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            final Map<String, Object> params = cursor == null ? Map.of() : Map.of("cursor", cursor);
            final JsonNode result = result(this.modern("resources/list", params, null));
            result.path("resources").forEach(resource -> modern.add(resource.path("uri").asString()));
            cursor = result.path("nextCursor").isString() ? result.path("nextCursor").asString() : null;
            pages++;
        } while (cursor != null && pages < 10);
        assertThat(pages).as("%s resources: %s", modern.size(), modern).isGreaterThan(1);
        assertThat(modern).doesNotHaveDuplicates().hasSize(new HashSet<>(modern).size());

        final List<String> legacy = new ArrayList<>();
        cursor = null;
        pages = 0;
        do {
            final Map<String, Object> params = cursor == null ? Map.of() : Map.of("cursor", cursor);
            final JsonNode result = result(this.legacy("resources/list", params));
            result.path("resources").forEach(resource -> legacy.add(resource.path("uri").asString()));
            cursor = result.path("nextCursor").isString() ? result.path("nextCursor").asString() : null;
            pages++;
        } while (cursor != null && pages < 10);
        assertThat(legacy).containsExactlyElementsOf(modern);

        assertThat(this.modern("resources/list", Map.of("cursor", "forged.cursor"), null).tree().path("error")
                .path("code").asInt()).isEqualTo(-32602);
    }

    @Test
    @DisplayName("legacy: initialize announces prompts, resources and completions, which answer as on the modern side")
    void legacy() {
        final JsonNode initialized = this.post(JSON.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 1, "method",
                "initialize", "params", Map.of("protocolVersion", LEGACY, "capabilities", Map.of(), "clientInfo",
                        Map.of("name", "test", "version", "1")))), this.legacyHeaders(null)).tree().path("result");
        assertThat(initialized.path("capabilities").has("prompts")).isTrue();
        assertThat(initialized.path("capabilities").has("resources")).isTrue();
        assertThat(initialized.path("capabilities").has("completions")).isTrue();

        assertThat(named(this.legacy("prompts/list", Map.of()).tree().path("result").path("prompts"),
                DeskFixture.REVIEW).path("arguments").size()).isEqualTo(2);
        final JsonNode rendered = this.legacy("prompts/get", Map.of("name", DeskFixture.REVIEW, "arguments",
                Map.of("note", this.note.toString()))).tree().path("result");
        assertThat(rendered.path("messages").get(1).path("content").path("resource").path("uri").asString())
                .isEqualTo(DocumentAddress.json(this.project, this.note).uri());

        final String uri = DocumentAddress.json(this.project, this.note).uri();
        assertThat(uris(this.legacy("resources/list", Map.of()).tree().path("result").path("resources")))
                .contains(uri);
        assertThat(this.legacy("resources/templates/list", Map.of()).tree().path("result").path("resourceTemplates")
                .size()).isGreaterThanOrEqualTo(3);
        assertThat(this.legacy("resources/read", Map.of("uri", uri)).tree().path("result").path("contents").get(0)
                .path("uri").asString()).isEqualTo(uri);
        assertThat(this.legacy("resources/read", Map.of("uri", DocumentAddress.json(this.project,
                UUID.randomUUID()).uri())).tree().path("error").path("code").asInt()).isEqualTo(-32002);
        assertThat(this.legacy("prompts/get", Map.of("name", "nothing__here")).tree().path("error").path("code")
                .asInt()).isEqualTo(-32602);

        final JsonNode values = this.legacy("completion/complete", Map.of("ref", Map.of("type", "ref/prompt",
                "name", DeskFixture.REVIEW), "argument", Map.of("name", "project", "value", "Con"))).tree()
                .path("result").path("completion").path("values");
        assertThat(values.size()).isEqualTo(1);
    }

    @Test
    @DisplayName("core tools are listed with truthful annotations, the writing ones only while writing is allowed")
    void coreTools() {
        final JsonNode tools = this.modern("tools/list", Map.of(), null).tree().path("result").path("tools");
        for (final String name : List.of("projects_read", "documents_read", "document_read", "document_parts_read",
                "document_history_read", "agent_calls_read", "suggestions_read", "problems_read", "search", "fetch",
                "document_template_read", "comments_read")) {
            final JsonNode tool = named(tools, name);
            assertThat(tool.path("annotations").path("readOnlyHint").asBoolean()).as(name).isTrue();
            assertThat(tool.path("annotations").path("openWorldHint").asBoolean(true)).as(name).isFalse();
        }
        for (final String name : List.of("document_values_change", "suggestions_withdraw", "comment_resolve",
                "comment_delete", "agent_work_undo")) {
            final JsonNode tool = named(tools, name);
            assertThat(tool.path("annotations").path("readOnlyHint").asBoolean(false)).as(name).isFalse();
            assertThat(tool.path("annotations").path("destructiveHint").asBoolean()).as(name).isTrue();
        }
        tools.forEach(tool -> assertThat(tool.path("name").asString().length()).isLessThanOrEqualTo(64));

        this.grant(List.of(Action.READ));
        final Set<String> reading = new HashSet<>();
        this.legacy("tools/list", Map.of()).tree().path("result").path("tools")
                .forEach(tool -> reading.add(tool.path("name").asString()));
        assertThat(reading).contains("document_read", "search", "fetch", "comments_read")
                .doesNotContain("document_values_change", "suggestions_withdraw", "comment_add", "comment_resolve",
                        "comment_delete", "agent_work_undo");
    }

    @Test
    @DisplayName("a token without parison:write lists no writing tool and writes nothing, whatever the grant allows")
    void readScopeNeverWrites() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final AgentSignIn.Tokens reader = new AgentSignIn(this.port).connect(browser, "parison:read");
        final UserEntity admin = this.users.findByUsername("admin").orElseThrow();
        this.connection = this.connections.of(admin.id()).stream().filter(found -> !found.isRevoked())
                .reduce((first, second) -> first.created().isAfter(second.created()) ? first : second)
                .orElseThrow().id();
        this.grant(List.of(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE));
        this.token = reader.access();

        final Set<String> listed = new HashSet<>();
        this.modern("tools/list", Map.of(), null).tree().path("result").path("tools")
                .forEach(tool -> listed.add(tool.path("name").asString()));
        assertThat(listed).contains("document_read", "search").doesNotContain("document_values_change",
                "suggestions_withdraw");

        final JsonNode called = this.modern("tools/call", Map.of("name", "document_values_change", "arguments",
                Map.of("project", this.project.toString(), "document", this.note.toString(), "changes",
                        List.of(Map.of("path", "/title", "value", "Overwritten")))), "document_values_change")
                .tree();
        assertThat(called.has("error") || called.path("result").path("isError").asBoolean())
                .as(called.toString()).isTrue();
        final String uri = DocumentAddress.json(this.project, this.note).uri();
        assertThat(this.modern("resources/read", Map.of("uri", uri), uri).tree().path("result").path("contents")
                .get(0).path("text").asString()).doesNotContain("Overwritten");
    }

    /**
     * Grants the agent both modules with some actions.
     *
     * @param actions the actions
     */
    private void grant(@NotNull final List<Action> actions) {
        final UserEntity admin = this.users.findByUsername("admin").orElseThrow();
        final Map<String, ModuleGrant> modules = new LinkedHashMap<>();
        modules.put(DeskFixture.ID, new ModuleGrant(List.of(), actions, Map.of(), false));
        modules.put(ContributorFixture.ID, new ModuleGrant(List.of(), actions, Map.of(), false));
        this.connections.change(Actor.of(admin), this.connection, new ConnectionChange(null, null, null,
                new ConnectionGrant(List.of(new ProjectGrant(this.project.toString(), Optional.empty(),
                        Optional.empty(), modules, false)))));
    }

    /**
     * Creates a document.
     *
     * @param browser the administrator's browser
     * @param path    the project's path
     * @param module  the module
     * @param type    the type
     * @param name    the name
     * @return the document's id
     */
    @NotNull
    private static UUID create(@NotNull final HttpTestClient browser,
                               @NotNull final String path,
                               @NotNull final String module,
                               @NotNull final String type,
                               @NotNull final String name) {
        final HttpTestClient.Answer created = browser.send("POST", path + "/documents", HttpTestClient.json(Map.of(
                "module", module, "type", type, "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.location().substring(created.location().lastIndexOf('/') + 1));
    }

    /**
     * Sends a modern request.
     *
     * @param method the method
     * @param params the parameters, without {@code _meta}
     * @param name   the name the routing header carries, or {@code null}
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer modern(@NotNull final String method,
                                         @NotNull final Map<String, Object> params,
                                         @Nullable final String name) {
        final Map<String, Object> all = new LinkedHashMap<>(params);
        all.put("_meta", Map.of("io.modelcontextprotocol/protocolVersion", MODERN,
                "io.modelcontextprotocol/clientCapabilities", Map.of(),
                "io.modelcontextprotocol/clientInfo", Map.of("name", "test", "version", "1")));
        final Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + this.token);
        headers.put("Accept", "application/json, text/event-stream");
        headers.put("MCP-Protocol-Version", MODERN);
        headers.put("Mcp-Method", method);
        if (name != null) {
            headers.put("Mcp-Name", name);
        }
        return this.post(JSON.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 1, "method", method, "params",
                all)), headers);
    }

    /**
     * Sends a legacy request after the handshake.
     *
     * @param method the method
     * @param params the parameters
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer legacy(@NotNull final String method, @NotNull final Map<String, Object> params) {
        return this.post(JSON.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 7, "method", method,
                "params", params)), this.legacyHeaders(LEGACY));
    }

    /**
     * Builds the headers of a legacy request.
     *
     * @param version the agreed version, or {@code null} for the handshake
     * @return the headers
     */
    @NotNull
    private Map<String, String> legacyHeaders(@Nullable final String version) {
        final Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + this.token);
        headers.put("Accept", "application/json, text/event-stream");
        if (version != null) {
            headers.put("MCP-Protocol-Version", version);
        }
        return headers;
    }

    /**
     * Posts to the endpoint.
     *
     * @param body    the body
     * @param headers the headers
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer post(@NotNull final String body, @NotNull final Map<String, String> headers) {
        return new HttpTestClient(this.port).send("POST", "/mcp", body, headers);
    }

    /**
     * Finds an entry of a list by its name.
     *
     * @param list the list
     * @param name the name
     * @return the entry
     */
    @NotNull
    private static JsonNode named(@NotNull final JsonNode list, @NotNull final String name) {
        for (final JsonNode entry : list) {
            if (name.equals(entry.path("name").asString())) {
                return entry;
            }
        }
        throw new AssertionError("No " + name + " in " + list);
    }

    /**
     * Collects the addresses of listed resources.
     *
     * @param resources the resources
     * @return their addresses
     */
    @NotNull
    private static Set<String> uris(@NotNull final JsonNode resources) {
        final Set<String> uris = new HashSet<>();
        resources.forEach(resource -> uris.add(resource.path("uri").asString()));
        return uris;
    }

    /**
     * Returns the result of an answer, and fails with the whole answer if it has none.
     *
     * @param answer the answer
     * @return its result
     */
    @NotNull
    private static JsonNode result(@NotNull final HttpTestClient.Answer answer) {
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        final JsonNode result = answer.tree().path("result");
        assertThat(result.isObject()).as(answer.body()).isTrue();
        return result;
    }

    /**
     * Collects the texts of an array.
     *
     * @param values the array
     * @return the texts
     */
    @NotNull
    private static List<String> texts(@NotNull final JsonNode values) {
        final List<String> texts = new ArrayList<>();
        values.forEach(value -> texts.add(value.asString()));
        return texts;
    }
}
