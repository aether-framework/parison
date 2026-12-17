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

import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.guard.lingo.LingoModule;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.testing.AgentFixtures;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A project the person loses is unreachable for their agent on its very next call, whatever the grant says, and the
 * other granted projects stay as they were; a project the person gets back is reachable again only as far as the
 * grant reaches.
 *
 * <p>Property: over random sets of projects, random grants and random sequences of removing and adding the person,
 * after every step the agent reads a document of a project exactly when the person is a member of it and the grant
 * names it, through the effective access and through the document service alike.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LostProjectPropertyTest extends LingoServer {

    /**
     * The steps of one run.
     */
    private static final int STEPS = 12;

    /**
     * The document service.
     */
    @Autowired
    private DocumentService documents;

    /**
     * Computes effective access.
     */
    @Autowired
    private Permissions permissions;

    /**
     * Creates the test class.
     */
    LostProjectPropertyTest() {
        // JUnit instantiates it.
    }

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 5, 17, 29, 43, 71, 83);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the agent reaches exactly the granted projects its person is still a member of, at every step")
    void lostProjects(final long seed) {
        this.start();
        final ChaosRun run = new ChaosRun("lost projects", seed);
        final List<UUID> projects = new ArrayList<>(List.of(this.projectId));
        final int count = 2 + run.below(3);
        while (projects.size() < count) {
            projects.add(this.otherProject("P" + projects.size()));
        }
        final List<UUID> tables = new ArrayList<>();
        for (final UUID project : projects) {
            tables.add(this.documents.create(project, LingoModule.ID.value(), "table", "Table", this.olga()).id());
        }
        final Set<UUID> granted = new HashSet<>();
        for (final UUID project : projects) {
            if (run.chance(0.7)) {
                granted.add(project);
            }
        }
        final Actor agent = this.connect(granted);
        final Set<UUID> member = new HashSet<>(projects);
        for (int step = 0; step <= STEPS; step++) {
            for (int index = 0; index < projects.size(); index++) {
                final UUID project = projects.get(index);
                final UUID table = tables.get(index);
                final boolean expected = member.contains(project) && granted.contains(project);
                final boolean role = this.permissions.of(project, agent).role().isPresent();
                final boolean reads = this.reads(agent, project, table);
                final int at = step;
                run.require(role == expected && reads == expected, () -> "step " + at + ", project " + project
                        + ": member " + member.contains(project) + ", granted " + granted.contains(project)
                        + ", but the agent's role is " + role + " and it reads " + reads);
            }
            final UUID project = run.pick(projects);
            final String path = "/api/v1/projects/" + project + "/members/aiko" + this.run;
            if (member.remove(project)) {
                run.step("remove from " + project);
                run.require(this.owner.send("DELETE", path, null).status() / 100 == 2, () -> "removing failed");
            } else {
                run.step("add to " + project);
                member.add(project);
                run.require(this.owner.send("PUT", path, HttpTestClient.json(Map.of("role", "EDITOR"))).status()
                        / 100 == 2, () -> "adding failed");
            }
        }
    }

    /**
     * Tells whether the agent reads a document.
     *
     * @param agent    the agent
     * @param project  the project
     * @param document the document
     * @return {@code true} if the read succeeds, {@code false} if it is refused as absent
     */
    private boolean reads(@NotNull final Actor agent, @NotNull final UUID project, @NotNull final UUID document) {
        try {
            final DocumentEntity read = ActingAs.call(agent, () -> this.documents.read(project, document,
                    this.aiko()).document());
            return read.id().equals(document);
        } catch (final ApiException refused) {
            if (refused.status().value() != 404) {
                throw refused;
            }
            return false;
        }
    }

    /**
     * Creates another project of the owner with the module on and the translator as an editor.
     *
     * @param name the project's name
     * @return its id
     */
    @NotNull
    private UUID otherProject(@NotNull final String name) {
        final String path = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", name
                + " " + this.run))).location();
        this.owner.send("PUT", path + "/modules/" + LingoModule.ID.value(), null);
        this.owner.send("PUT", path + "/members/aiko" + this.run, HttpTestClient.json(Map.of("role", "EDITOR")));
        return UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
    }

    /**
     * Connects an agent of the translator to some projects.
     *
     * @param projects the projects its grant names
     * @return the agent
     */
    @NotNull
    private Actor connect(@NotNull final Set<UUID> projects) {
        final List<ProjectGrant> grants = new ArrayList<>();
        for (final UUID project : projects) {
            grants.add(new ProjectGrant(project.toString(), Optional.empty(), Optional.empty(), Map.of(
                    LingoModule.ID.value(), new ModuleGrant(List.of(), List.of(Action.READ, Action.CHANGE), Map.of(),
                            false)), false));
        }
        final AgentConnection connection = this.connections.connect(new ConnectionRequest(this.aiko().id(),
                AgentFixtures.CLIENT_ID, "Claude", "claude.ai", "Claude", false, AgentMode.ACCEPT_ALL,
                new ConnectionGrant(grants)));
        return new Actor(this.aiko(), new AgentRef(connection.id(), "Claude", false, AgentFixtures.CLIENT_ID,
                UUID.randomUUID()));
    }
}
