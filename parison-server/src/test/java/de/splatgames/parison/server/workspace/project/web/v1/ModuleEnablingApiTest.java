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

package de.splatgames.parison.server.workspace.project.web.v1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Tests turning a module on through the real HTTP path, as the modules page does it: first the plan, shown to the
 * person, then the change. The invariant is that the plan announces exactly what the change then does: the same
 * modules in the same order with the same reasons, and the same documents with the same names and folders, and that
 * asking for the plan changes nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:moduleenabling;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class ModuleEnablingApiTest {

    /**
     * The port the server listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The document service, called directly where no endpoint reaches a person narrowed by a module rule.
     */
    @Autowired
    private DocumentService documents;

    /**
     * The accounts, to act as a member in the service.
     */
    @Autowired
    private UserRepository users;

    /**
     * The project's owner, signed in, who is no administrator.
     */
    private HttpTestClient owner;

    /**
     * The project's path, {@code /api/v1/projects/<id>}.
     */
    private String project;

    /**
     * Creates an empty project owned by a new person.
     */
    @BeforeEach
    void createProject() {
        final String name = "erik" + UUID.randomUUID().toString().substring(0, 6);
        this.owner = new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port, name);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Starely Karte"))).location();
    }

    /**
     * The author's case: a project that uses maps and holds maps of its own turns Characters on later. The plan
     * names World and Translation as coming along, with what Characters uses them for, and the World and the Cast
     * as created at the top; the change does exactly that, and the documents it reports open.
     */
    @Test
    @DisplayName("an existing project with maps turns Characters on later, and the plan is what happens")
    void existingProjectEnablesCharactersLater() {
        this.enableOld("core.map");
        this.create("core.map", "map", "Harbor");
        this.create("core.map", "map", "Forest");
        final List<String> before = this.documentIds();

        final JsonNode plan = this.plan("core.npc", null);

        assertThat(this.steps(plan)).containsExactly("core.world<core.npc", "core.translation<core.npc",
                "core.npc");
        assertThat(plan.get("modules").get(0).get("reason").get("text").stringValue())
                .isEqualTo("for its calendar and clock, which schedules run on");
        assertThat(plan.get("modules").get(0).get("reason").get("translations").get("de").stringValue())
                .isNotBlank();
        assertThat(plan.get("modules").get(2).has("neededBy")).isFalse();
        assertThat(plan.get("modules").get(2).has("reason")).isFalse();
        assertThat(this.documents(plan)).containsExactly("core.world/world/World@-", "core.npc/cast/Cast@-");
        assertThat(this.documentIds()).as("asking for the plan creates nothing").isEqualTo(before);
        assertThat(this.modules()).as("asking for the plan turns nothing on").containsExactly("core.map");

        final JsonNode done = this.enable("core.npc", null);

        assertThat(done.get("modules")).isEqualTo(plan.get("modules"));
        assertThat(this.documents(done)).isEqualTo(this.documents(plan));
        assertThat(this.modules()).containsExactly("core.map", "core.world", "core.translation", "core.npc");
        for (final JsonNode created : done.get("documents")) {
            final HttpTestClient.Answer read = this.owner.send("GET", this.project + "/documents/"
                    + created.get("id").stringValue(), null);
            assertThat(read.status()).as(read.body()).isEqualTo(200);
            assertThat(read.tree().get("summary").get("name").stringValue())
                    .isEqualTo(created.get("name").stringValue());
        }
        final List<String> after = this.documentIds();
        assertThat(after).hasSize(before.size() + 2);
        assertThat(this.listedOnes()).as("no second World or Cast appears on the next list")
                .containsExactlyInAnyOrder("core.world/world/World@-", "core.npc/cast/Cast@-");
    }

    /**
     * In a project with nothing on, Characters brings Map along too, through World, with World's reason.
     */
    @Test
    @DisplayName("in an empty project the plan follows the chain to Map, which World needs")
    void followsTheChain() {
        final JsonNode plan = this.plan("core.npc", null);

        assertThat(this.steps(plan)).containsExactly("core.map<core.world", "core.world<core.npc",
                "core.translation<core.npc", "core.npc");
        assertThat(plan.get("modules").get(0).get("reason").get("text").stringValue())
                .isEqualTo("for doors and stairs that lead from one map to another");

        final JsonNode done = this.enable("core.npc", null);

        assertThat(done.get("modules")).isEqualTo(plan.get("modules"));
        assertThat(this.documents(done)).isEqualTo(this.documents(plan));
        assertThat(this.modules()).containsExactly("core.map", "core.world", "core.translation", "core.npc");
    }

    /**
     * The person picks a folder, and both the plan and the change put the documents there.
     */
    @Test
    @DisplayName("documents go into the folder the person picks, in the plan and in the change")
    void pickedFolder() {
        final HttpTestClient.Answer folder = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", "Setup")));
        assertThat(folder.status()).as(folder.body()).isEqualTo(201);
        final String folderId = folder.tree().get("id").stringValue();

        final JsonNode plan = this.plan("core.world", folderId);
        assertThat(this.documents(plan)).containsExactly("core.world/world/World@" + folderId);

        final JsonNode done = this.enable("core.world", folderId);
        assertThat(this.documents(done)).isEqualTo(this.documents(plan));
        assertThat(this.listedOnes()).containsExactly("core.world/world/World@" + folderId);
    }

    /**
     * A name already taken in the target folder gets a number, the same one in the plan and in the change.
     */
    @Test
    @DisplayName("a taken name gets the same number in the plan and in the change")
    void takenName() {
        this.enableOld("core.map");
        this.create("core.map", "map", "World");

        final JsonNode plan = this.plan("core.world", null);
        assertThat(this.documents(plan)).containsExactly("core.world/world/World (2)@-");

        final JsonNode done = this.enable("core.world", null);
        assertThat(this.documents(done)).isEqualTo(this.documents(plan));
    }

    /**
     * A module the project uses already gets an empty plan, and turning it on again changes nothing.
     */
    @Test
    @DisplayName("a module already on gets an empty plan and a second enable changes nothing")
    void alreadyOn() {
        this.enable("core.npc", null);
        final List<String> before = this.documentIds();

        final JsonNode plan = this.plan("core.npc", null);
        assertThat(plan.get("modules")).isEmpty();
        assertThat(plan.get("documents")).isEmpty();

        final JsonNode done = this.enable("core.npc", null);
        assertThat(done.get("modules")).isEmpty();
        assertThat(done.get("documents")).isEmpty();
        assertThat(this.documentIds()).isEqualTo(before);
    }

    /**
     * A project that still has its World, in the trash, gets no second one: the plan does not announce it and the
     * change does not create it.
     */
    @Test
    @DisplayName("a World in the trash is neither announced nor created again")
    void trashedOneStaysTheOne() {
        this.enable("core.world", null);
        final JsonNode world = this.listed().get(0);
        final HttpTestClient.Answer trashed = this.owner.send("DELETE", this.project + "/documents/"
                + world.get("id").stringValue() + "?version=" + world.get("version").longValue(), null);
        assertThat(trashed.status()).as(trashed.body()).isLessThan(300);
        assertThat(this.owner.send("DELETE", this.project + "/modules/core.world", null).status()).isLessThan(300);

        final JsonNode plan = this.plan("core.world", null);
        assertThat(this.steps(plan)).containsExactly("core.world");
        assertThat(plan.get("documents")).isEmpty();
        assertThat(this.enable("core.world", null).get("documents")).isEmpty();
    }

    /**
     * Only an administrator of the project turns modules on; an editor may not even see the plan, and an unknown
     * module is refused as such.
     */
    @Test
    @DisplayName("an editor gets 403 for plan and change, an unknown module 422, and nothing changes")
    void refusals() {
        final String name = "lena" + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient lena = new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port, name);
        final HttpTestClient.Answer added = this.owner.send("PUT", this.project + "/members/" + name,
                HttpTestClient.json(Map.of("role", "EDITOR")));
        assertThat(added.status()).as(added.body()).isLessThan(300);

        assertThat(lena.send("GET", this.project + "/modules/core.npc/plan", null).status()).isEqualTo(403);
        assertThat(lena.send("POST", this.project + "/modules/core.npc/enable", "{}").status()).isEqualTo(403);
        assertThat(this.owner.send("GET", this.project + "/modules/acme.nothing/plan", null).status())
                .isEqualTo(422);
        assertThat(this.owner.send("POST", this.project + "/modules/acme.nothing/enable", "{}").status())
                .isEqualTo(422);
        assertThat(this.owner.send("GET", this.project + "/modules/core.npc/plan?folder=" + UUID.randomUUID(),
                null).status()).isEqualTo(404);
        assertThat(this.modules()).isEmpty();
        assertThat(this.documentIds()).isEmpty();
    }

    /**
     * Administrators are not narrowed by module rules, but the service that names and creates the documents held once
     * judges each one by the acting person's access: for an editor who may only read Characters it refuses the Cast,
     * plan and creation alike, before anything is created, and still plans World, which the rule leaves alone.
     */
    @Test
    @DisplayName("the documents a turn-on creates are judged by the person's module rule, plan and creation alike")
    void moduleRuleRefuses() {
        final String name = "mara" + UUID.randomUUID().toString().substring(0, 6);
        new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port, name);
        final HttpTestClient.Answer added = this.owner.send("PUT", this.project + "/members/" + name,
                HttpTestClient.json(Map.of("role", "EDITOR")));
        assertThat(added.status()).as(added.body()).isLessThan(300);
        final HttpTestClient.Answer ruled = this.owner.send("PUT", this.project + "/rules/members/" + name
                + "/modules/core.npc", HttpTestClient.json(Map.of("access", "READ")));
        assertThat(ruled.status()).as(ruled.body()).isEqualTo(204);
        final UserEntity mara = this.users.findByUsername(name).orElseThrow();
        final UUID projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));

        assertThatThrownBy(() -> this.documents.plannedOnes(projectId, List.of("core.npc"), null, mara))
                .isInstanceOfSatisfying(ApiException.class,
                        refused -> assertThat(refused.status()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> this.documents.createOnesOf(projectId, List.of("core.world", "core.npc"), null,
                mara)).isInstanceOfSatisfying(ApiException.class,
                        refused -> assertThat(refused.status()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThat(this.documentIds()).as("not even the World before the Cast").isEmpty();
        assertThat(this.documents.plannedOnes(projectId, List.of("core.world"), null, mara))
                .extracting(DocumentService.PlannedOne::name).containsExactly("World");
    }

    /**
     * Turns a module on the old way, one module without anything along.
     *
     * @param module the module id
     */
    private void enableOld(@NotNull final String module) {
        final HttpTestClient.Answer enabled = this.owner.send("PUT", this.project + "/modules/" + module, null);
        assertThat(enabled.status()).as(module + ": " + enabled.body()).isLessThan(300);
    }

    /**
     * Asks for the plan of a module.
     *
     * @param module the module id
     * @param folder the folder id, or {@code null} for the top
     * @return the plan
     */
    @NotNull
    private JsonNode plan(@NotNull final String module, @Nullable final String folder) {
        final HttpTestClient.Answer plan = this.owner.send("GET", this.project + "/modules/" + module + "/plan"
                + (folder == null ? "" : "?folder=" + folder), null);
        assertThat(plan.status()).as(plan.body()).isEqualTo(200);
        assertThat(plan.tree().get("module").stringValue()).isEqualTo(module);
        return plan.tree();
    }

    /**
     * Turns a module on with what comes along.
     *
     * @param module the module id
     * @param folder the folder id, or {@code null} for the top
     * @return what happened
     */
    @NotNull
    private JsonNode enable(@NotNull final String module, @Nullable final String folder) {
        final HttpTestClient.Answer done = this.owner.send("POST", this.project + "/modules/" + module + "/enable",
                folder == null ? "{}" : HttpTestClient.json(Map.of("folder", folder)));
        assertThat(done.status()).as(done.body()).isEqualTo(200);
        assertThat(done.tree().get("module").stringValue()).isEqualTo(module);
        return done.tree();
    }

    /**
     * Creates a document at the top of the project.
     *
     * @param module the module id
     * @param type   the type name
     * @param name   the name
     */
    private void create(@NotNull final String module, @NotNull final String type, @NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", module, "type", type, "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
    }

    /**
     * Describes the steps of a plan or result as {@code module<neededBy}.
     *
     * @param answer the plan or result
     * @return the steps
     */
    @NotNull
    private List<String> steps(@NotNull final JsonNode answer) {
        final List<String> steps = new ArrayList<>();
        for (final JsonNode step : answer.get("modules")) {
            steps.add(step.get("module").stringValue()
                    + (step.has("neededBy") ? "<" + step.get("neededBy").stringValue() : ""));
        }
        return steps;
    }

    /**
     * Describes the documents of a plan or result as {@code module/type/name@folder}, {@code -} for the top.
     *
     * @param answer the plan or result
     * @return the documents
     */
    @NotNull
    private List<String> documents(@NotNull final JsonNode answer) {
        final List<String> documents = new ArrayList<>();
        for (final JsonNode document : answer.get("documents")) {
            documents.add(describe(document));
        }
        return documents;
    }

    /**
     * Describes the documents of the project held once, as listed.
     *
     * @return the documents of type world and cast
     */
    @NotNull
    private List<String> listedOnes() {
        final List<String> ones = new ArrayList<>();
        for (final JsonNode document : this.listed()) {
            if (List.of("core.world/world", "core.npc/cast").contains(document.get("module").stringValue() + "/"
                    + document.get("type").stringValue())) {
                ones.add(describe(document));
            }
        }
        return ones;
    }

    /**
     * Describes a document as {@code module/type/name@folder}.
     *
     * @param document the document
     * @return the description
     */
    @NotNull
    private static String describe(@NotNull final JsonNode document) {
        final JsonNode folder = document.get("folder");
        return document.get("module").stringValue() + "/" + document.get("type").stringValue() + "/"
                + document.get("name").stringValue() + "@"
                + (folder == null || folder.isNull() ? "-" : folder.stringValue());
    }

    /**
     * Lists the project's documents.
     *
     * @return the list
     */
    @NotNull
    private JsonNode listed() {
        final HttpTestClient.Answer listed = this.owner.send("GET", this.project + "/documents", null);
        assertThat(listed.status()).as(listed.body()).isEqualTo(200);
        return listed.tree();
    }

    /**
     * Returns the ids of the project's documents, in list order.
     *
     * @return the ids
     */
    @NotNull
    private List<String> documentIds() {
        final List<String> ids = new ArrayList<>();
        for (final JsonNode document : this.listed()) {
            ids.add(document.get("id").stringValue());
        }
        return ids;
    }

    /**
     * Returns the modules the project uses, in order.
     *
     * @return the module ids
     */
    @NotNull
    private List<String> modules() {
        final List<String> modules = new ArrayList<>();
        for (final JsonNode module : this.owner.send("GET", this.project, null).tree().get("modules")) {
            modules.add(module.stringValue());
        }
        return modules;
    }
}
