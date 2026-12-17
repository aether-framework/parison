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

package de.splatgames.parison.server.workspace.project.permission.model;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.content.folder.service.FolderLensFixtures;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicy;
import de.splatgames.parison.server.testing.AgentFixtures;
import de.splatgames.parison.server.workspace.project.permission.AccessWay;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleRule;
import de.splatgames.parison.server.workspace.project.permission.ScopeRule;
import de.splatgames.parison.server.workspace.project.permission.ScopeTouch;
import de.splatgames.parison.server.workspace.project.service.AccessSource;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks the permission model against a reference model over random roles, ways, module and scope rules, folder
 * rules, grants and project policies, and checks that access only ever narrows.
 *
 * <p>The reference model below is written from the rules as the permission package states them, per way and per
 * capability, independently of the model's code. Each seed runs a few hundred random projects, each asked every
 * action on a pool of documents and a pool of scope touches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PermissionModelPropertyTest {

    /**
     * How many random projects one seed checks.
     */
    private static final int CASES = 300;

    /**
     * The modules of the generated projects.
     */
    private static final List<String> MODULES = List.of("translation", "map", "glazz2d");

    /**
     * The document types of the generated documents.
     */
    private static final List<String> TYPES = List.of("table", "sheet");

    /**
     * The scopes and their values.
     */
    private static final Map<String, List<String>> SCOPES = Map.of("language", List.of("ja", "de", "en"),
            "region", List.of("north", "south"));

    /**
     * The time stamped on generated folders.
     */
    private static final java.time.Instant NOW = AgentFixtures.NOW;

    /**
     * Returns the seeds of the property runs.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(3, 11, 23, 37, 41, 53, 67, 79, 83, 97, 101);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the model agrees with the reference model for people and agents")
    void agreesWithReference(final long seed) {
        final Random random = new Random(seed);
        for (int index = 0; index < CASES; index++) {
            final World world = World.random(random);
            final EffectiveAccess access = AccessModel.compute(world.facts);
            for (final Query query : world.queries) {
                assertThat(access.may(query.action, query.place))
                        .as("seed %d case %d: may %s %s in %s", seed, index, query.action, query.place, world)
                        .isEqualTo(Reference.may(world.facts, query.action, query.place));
                assertThat(access.mayTouch(query.place, query.touch))
                        .as("seed %d case %d: touch %s at %s in %s", seed, index, query.touch, query.place, world)
                        .isEqualTo(Reference.mayTouch(world.facts, query.place, query.touch));
            }
            for (final String module : MODULES) {
                assertThat(access.module(module)).as("seed %d case %d: module %s in %s", seed, index, module, world)
                        .isEqualTo(Reference.module(world.facts, module));
            }
            assertThat(access.role()).as("seed %d case %d: role in %s", seed, index, world)
                    .isEqualTo(Reference.role(world.facts));
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("an agent is never wider than its person, in answers and in its folder lens")
    void agentNeverWiderThanPerson(final long seed) {
        final Random random = new Random(seed);
        for (int index = 0; index < CASES; index++) {
            final World world = World.random(random);
            if (world.facts.agent() == null) {
                continue;
            }
            final EffectiveAccess agent = AccessModel.compute(world.facts);
            final EffectiveAccess person = AccessModel.compute(world.withoutAgent());
            assertNarrower(agent, person, world, "seed " + seed + " case " + index + ": agent vs person");
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("adding a rule never widens and removing one never narrows")
    void addingRulesOnlyNarrows(final long seed) {
        final Random random = new Random(seed);
        for (int index = 0; index < CASES; index++) {
            final World world = World.random(random);
            final Optional<AccessFacts> more = world.withOneMoreRule(random);
            if (more.isEmpty()) {
                continue;
            }
            assertNarrower(AccessModel.compute(more.get()), AccessModel.compute(world.facts), world,
                    "seed " + seed + " case " + index + ": with one more rule");
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a project without rules answers a person exactly by role and folder rules")
    void withoutRulesRoleDecides(final long seed) {
        final Random random = new Random(seed);
        for (int index = 0; index < CASES; index++) {
            final World world = World.random(random);
            final AccessFacts plain = world.withoutRules();
            final EffectiveAccess access = AccessModel.compute(plain);
            final Optional<ProjectRole> role = Reference.role(plain);
            for (final Query query : world.queries) {
                final boolean here = query.place.projectId().equals(world.projectId);
                final boolean expected = role.isPresent() && here && switch (query.action) {
                    case READ -> plain.lens().sees(query.place.folderId());
                    case COMMENT -> role.get().includes(ProjectRole.COMMENTER)
                            && plain.lens().sees(query.place.folderId());
                    case ADD, CHANGE, DELETE -> role.get().includes(ProjectRole.EDITOR)
                            && plain.enabledModules().contains(query.place.moduleId())
                            && plain.lens().changes(query.place.folderId());
                };
                assertThat(access.may(query.action, query.place))
                        .as("seed %d case %d: %s %s without rules in %s", seed, index, query.action, query.place,
                                world)
                        .isEqualTo(expected);
                assertThat(access.mayTouch(query.place, query.touch))
                        .as("seed %d case %d: touch without rules", seed, index)
                        .isEqualTo(role.isPresent() && here && role.get().includes(ProjectRole.EDITOR)
                                && query.touch.moduleId().equals(query.place.moduleId()));
            }
            if (role.isPresent()) {
                assertThat(access.folders()).as("a person's lens is their own").isSameAs(plain.lens());
            }
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("owners, administrators and server administrators are exempt from module and scope rules")
    void exemptIgnoreRules(final long seed) {
        final Random random = new Random(seed);
        for (int index = 0; index < CASES; index++) {
            final World world = World.random(random);
            final Optional<ProjectRole> role = Reference.role(world.withoutAgent());
            if (role.isEmpty() || !role.get().includes(ProjectRole.ADMIN)) {
                continue;
            }
            final EffectiveAccess ruled = AccessModel.compute(world.withoutAgent());
            final EffectiveAccess plain = AccessModel.compute(new World(world, world.withoutRules()).withoutAgent());
            for (final Query query : world.queries) {
                assertThat(ruled.may(query.action, query.place)).isEqualTo(plain.may(query.action, query.place));
                assertThat(ruled.mayTouch(query.place, query.touch)).as("seed %d case %d", seed, index)
                        .isEqualTo(query.place.projectId().equals(world.projectId)
                                && query.touch.moduleId().equals(query.place.moduleId()));
            }
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("an agent that may not act reaches nothing, and the mode only ever adds suggestions")
    void barredAgentsAndModes(final long seed) {
        final Random random = new Random(seed);
        for (int index = 0; index < CASES; index++) {
            final World world = World.random(random);
            final AgentFacts agent = world.facts.agent();
            if (agent == null) {
                continue;
            }
            final EffectiveAccess access = AccessModel.compute(world.facts);
            final boolean barred = !agent.usable() || agent.grant() == null || !agent.policy().agentsAllowed();
            for (final Query query : world.queries) {
                if (barred) {
                    assertThat(access.may(query.action, query.place)).isFalse();
                    assertThat(access.mayTouch(query.place, query.touch)).isFalse();
                }
                final boolean write = AccessModel.WRITES.contains(query.action);
                final boolean suggests = access.mustSuggest(query.action, query.place);
                if (!write) {
                    assertThat(suggests).isFalse();
                    continue;
                }
                if (agent.mode() == AgentMode.SUGGEST_FIRST || agent.policy().loosestMode()
                        == AgentMode.SUGGEST_FIRST) {
                    assertThat(suggests).as("suggest first suggests everything").isTrue();
                }
                if (query.action == Action.DELETE && (agent.mode() != AgentMode.ACCEPT_ALL
                        || agent.policy().loosestMode() != AgentMode.ACCEPT_ALL)) {
                    assertThat(suggests).as("deleting is a suggestion outside accept all").isTrue();
                }
                if (agent.mode() == AgentMode.ACCEPT_ALL && agent.policy().loosestMode() == AgentMode.ACCEPT_ALL) {
                    assertThat(suggests).as("accept all under an open policy stores").isFalse();
                }
                final AgentFacts looser = new AgentFacts(agent.agent(), agent.usable(), agent.mode(), agent.grant(),
                        agent.along(),
                        new AgentPolicy(agent.policy().projectId(), agent.policy().agentsAllowed(),
                                AgentMode.ACCEPT_ALL, agent.policy().actions(), agent.policy().acceptByOther()));
                final boolean underOpenPolicy = AccessModel.compute(world.withAgent(looser))
                        .mustSuggest(query.action, query.place);
                if (underOpenPolicy) {
                    assertThat(suggests).as("a policy only makes a connection stricter").isTrue();
                }
            }
        }
    }

    /**
     * Checks that one access allows nothing another does not.
     *
     * @param narrow the access that must be narrower or equal
     * @param wide   the access it is compared with
     * @param world  the generated project, for the messages
     * @param what   what is compared, for the messages
     */
    private static void assertNarrower(@NotNull final EffectiveAccess narrow,
                                       @NotNull final EffectiveAccess wide,
                                       @NotNull final World world,
                                       @NotNull final String what) {
        for (final Query query : world.queries) {
            if (narrow.may(query.action, query.place)) {
                assertThat(wide.may(query.action, query.place)).as("%s: %s %s in %s", what, query.action,
                        query.place, world).isTrue();
            }
            if (narrow.mayTouch(query.place, query.touch)) {
                assertThat(wide.mayTouch(query.place, query.touch)).as("%s: touch %s at %s in %s", what,
                        query.touch, query.place, world).isTrue();
            }
        }
        for (final String module : MODULES) {
            assertThat(narrow.module(module)).as("%s: module %s in %s", what, module, world)
                    .isLessThanOrEqualTo(wide.module(module));
        }
        narrow.role().ifPresent(role -> assertThat(wide.role()).as("%s: role in %s", what, world)
                .hasValueSatisfying(wider -> assertThat(role).isLessThanOrEqualTo(wider)));
        final FolderLens narrowLens = narrow.folders();
        final FolderLens wideLens = wide.folders();
        final Set<UUID> places = new HashSet<>(world.folders.keySet());
        places.add(null);
        for (final UUID folder : places) {
            if (narrowLens.sees(folder)) {
                assertThat(wideLens.sees(folder)).as("%s: sees %s in %s", what, folder, world).isTrue();
            }
            if (narrowLens.changes(folder)) {
                assertThat(wideLens.changes(folder)).as("%s: changes %s in %s", what, folder, world).isTrue();
            }
        }
    }

    /**
     * One question asked of an access.
     *
     * @param action the action
     * @param place  the document
     * @param touch  scope values a change there touches
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Query(@NotNull Action action, @NotNull DocumentPlace place, @NotNull ScopeTouch touch) {
    }

    /**
     * A generated project with one actor and the questions asked about it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class World {

        /**
         * The project.
         */
        @NotNull
        private final UUID projectId;

        /**
         * The project's folders.
         */
        @NotNull
        private final Map<UUID, FolderEntity> folders;

        /**
         * The facts.
         */
        @NotNull
        private final AccessFacts facts;

        /**
         * The questions.
         */
        @NotNull
        private final List<Query> queries;

        /**
         * Creates a world.
         *
         * @param projectId the project
         * @param folders   the folders
         * @param facts     the facts
         * @param queries   the questions
         */
        private World(@NotNull final UUID projectId,
                      @NotNull final Map<UUID, FolderEntity> folders,
                      @NotNull final AccessFacts facts,
                      @NotNull final List<Query> queries) {
            this.projectId = projectId;
            this.folders = folders;
            this.facts = facts;
            this.queries = queries;
        }

        /**
         * Creates a world like another with other facts.
         *
         * @param other the world
         * @param facts the facts
         */
        private World(@NotNull final World other, @NotNull final AccessFacts facts) {
            this(other.projectId, other.folders, facts, other.queries);
        }

        /**
         * Generates a world.
         *
         * @param random the source of choices
         * @return the world
         */
        @NotNull
        static World random(@NotNull final Random random) {
            final UUID projectId = new UUID(random.nextLong(), random.nextLong());
            final Map<UUID, FolderEntity> folders = new LinkedHashMap<>();
            final List<UUID> order = new ArrayList<>();
            final int folderCount = random.nextInt(6);
            for (int index = 0; index < folderCount; index++) {
                final UUID id = new UUID(random.nextLong(), random.nextLong());
                final UUID parent = order.isEmpty() || random.nextInt(3) == 0 ? null
                        : order.get(random.nextInt(order.size()));
                folders.put(id, new FolderEntity(id, projectId, parent, "folder " + index, NOW, projectId));
                order.add(id);
            }
            final boolean administrator = random.nextInt(12) == 0;
            final List<PersonWay> ways = new ArrayList<>();
            if (random.nextInt(4) != 0) {
                ways.add(new PersonWay(AccessSource.DIRECT, new UUID(random.nextLong(), random.nextLong()),
                        pick(random, ProjectRole.values())));
            }
            final int teams = random.nextInt(3);
            for (int index = 0; index < teams; index++) {
                ways.add(new PersonWay(AccessSource.TEAM, new UUID(random.nextLong(), random.nextLong()),
                        pick(random, ProjectRole.values())));
            }
            if (random.nextInt(12) == 0) {
                ways.add(new PersonWay(AccessSource.ORGANIZATION, new UUID(random.nextLong(), random.nextLong()),
                        ProjectRole.OWNER));
            }
            ProjectRole role = administrator ? ProjectRole.OWNER : null;
            for (final PersonWay way : ways) {
                role = role == null || way.role().compareTo(role) > 0 ? way.role() : role;
            }
            final Set<UUID> visible = new HashSet<>();
            final Set<UUID> changeable = new HashSet<>();
            for (final UUID id : order) {
                final UUID parent = folders.get(id).parentId();
                final boolean parentSees = parent == null || visible.contains(parent);
                final boolean parentChanges = parent == null || changeable.contains(parent);
                final boolean exempt = role != null && role.includes(ProjectRole.ADMIN);
                if (exempt || (parentSees && random.nextInt(4) != 0)) {
                    visible.add(id);
                    if (exempt || (parentChanges && random.nextInt(3) != 0)) {
                        changeable.add(id);
                    }
                }
            }
            final FolderLens lens = FolderLensFixtures.of(projectId, role == null ? ProjectRole.VIEWER : role,
                    folders, visible, changeable);
            final List<ModuleRule> moduleRules = new ArrayList<>();
            final List<ScopeRule> scopeRules = new ArrayList<>();
            for (final PersonWay way : ways) {
                final AccessWay named = way.way();
                if (named == null) {
                    continue;
                }
                for (final String module : MODULES) {
                    if (random.nextInt(3) == 0) {
                        moduleRules.add(new ModuleRule(UUID.randomUUID(), projectId, named, module,
                                pick(random, ModuleAccess.values())));
                    }
                    for (final Map.Entry<String, List<String>> scope : SCOPES.entrySet()) {
                        if (random.nextInt(4) == 0) {
                            scopeRules.add(new ScopeRule(UUID.randomUUID(), projectId, named, module, scope.getKey(),
                                    subset(random, scope.getValue(), 7)));
                        }
                    }
                }
            }
            final Set<String> enabled = new HashSet<>();
            for (final String module : MODULES) {
                if (random.nextInt(6) != 0) {
                    enabled.add(module);
                }
            }
            final List<UUID> documents = new ArrayList<>();
            final List<Query> queries = new ArrayList<>();
            for (int index = 0; index < 6; index++) {
                final UUID document = new UUID(random.nextLong(), random.nextLong());
                documents.add(document);
                final UUID folder = order.isEmpty() || random.nextInt(3) == 0 ? null
                        : order.get(random.nextInt(order.size()));
                final String module = pick(random, MODULES);
                final DocumentPlace place = new DocumentPlace(random.nextInt(20) == 0
                        ? UUID.randomUUID() : projectId, document, module, pick(random, TYPES), folder);
                for (final Action action : Action.values()) {
                    queries.add(new Query(action, place, touch(random, random.nextInt(15) == 0
                            ? pick(random, MODULES) : module)));
                }
            }
            final AgentFacts agent = random.nextBoolean() ? null
                    : agentFacts(random, projectId, order, documents);
            return new World(projectId, folders, new AccessFacts(projectId, administrator, ways, moduleRules,
                    scopeRules, enabled, lens, agent), queries);
        }

        /**
         * Generates an agent.
         *
         * @param random    the source of choices
         * @param projectId the project
         * @param folders   the project's folders
         * @param documents the documents the questions name
         * @return the agent's facts
         */
        @NotNull
        private static AgentFacts agentFacts(@NotNull final Random random,
                                             @NotNull final UUID projectId,
                                             @NotNull final List<UUID> folders,
                                             @NotNull final List<UUID> documents) {
            final AgentRef agent = AgentFixtures.agent("Agent " + random.nextInt(4));
            final Set<Action> policyActions = EnumSet.noneOf(Action.class);
            for (final Action action : Action.values()) {
                if (random.nextInt(5) != 0) {
                    policyActions.add(action);
                }
            }
            final AgentPolicy policy = new AgentPolicy(projectId, random.nextInt(10) != 0,
                    pick(random, AgentMode.values()), policyActions, random.nextBoolean());
            ProjectGrant grant = null;
            if (random.nextInt(7) != 0) {
                final Map<String, ModuleGrant> modules = new HashMap<>();
                for (final String module : MODULES) {
                    if (random.nextInt(4) == 0) {
                        continue;
                    }
                    final List<Action> actions = new ArrayList<>();
                    for (final Action action : Action.values()) {
                        if (random.nextInt(action == Action.READ ? 8 : 2) != 0) {
                            actions.add(action);
                        }
                    }
                    final Map<String, List<String>> scopes = new HashMap<>();
                    for (final Map.Entry<String, List<String>> scope : SCOPES.entrySet()) {
                        if (random.nextInt(3) == 0) {
                            scopes.put(scope.getKey(), List.copyOf(subset(random, scope.getValue(), 6)));
                        }
                    }
                    modules.put(module, new ModuleGrant(random.nextInt(3) == 0 ? List.of(pick(random, TYPES))
                            : List.of(), actions, scopes, random.nextBoolean()));
                }
                final Optional<List<String>> grantedFolders = folders.isEmpty() || random.nextInt(3) != 0
                        ? Optional.empty() : Optional.of(ids(subset(random, folders, 2)));
                final Optional<List<String>> grantedDocuments = random.nextInt(4) != 0 ? Optional.empty()
                        : Optional.of(ids(subset(random, documents, 2)));
                grant = new ProjectGrant(projectId.toString(), grantedFolders, grantedDocuments, modules,
                        random.nextBoolean());
            }
            return new AgentFacts(agent, random.nextInt(10) != 0, pick(random, AgentMode.values()), grant, Set.of(),
                    policy);
        }

        /**
         * Generates a scope touch.
         *
         * @param random the source of choices
         * @param module the module
         * @return the touch
         */
        @NotNull
        private static ScopeTouch touch(@NotNull final Random random, @NotNull final String module) {
            final Map<String, Set<String>> values = new HashMap<>();
            final Set<String> whole = new HashSet<>();
            for (final Map.Entry<String, List<String>> scope : SCOPES.entrySet()) {
                if (random.nextInt(6) == 0) {
                    whole.add(scope.getKey());
                } else if (random.nextBoolean()) {
                    values.put(scope.getKey(), subset(random, scope.getValue(), 5));
                }
            }
            return new ScopeTouch(module, values, whole);
        }

        /**
         * Returns the facts with the person acting themselves.
         *
         * @return the facts
         */
        @NotNull
        AccessFacts withoutAgent() {
            return this.withAgent(null);
        }

        /**
         * Returns the facts with another agent.
         *
         * @param agent the agent, or {@code null}
         * @return the facts
         */
        @NotNull
        AccessFacts withAgent(@Nullable final AgentFacts agent) {
            return new AccessFacts(this.facts.projectId(), this.facts.administrator(), this.facts.ways(),
                    this.facts.moduleRules(), this.facts.scopeRules(), this.facts.enabledModules(), this.facts.lens(),
                    agent);
        }

        /**
         * Returns the facts of the person without any rule.
         *
         * @return the facts
         */
        @NotNull
        AccessFacts withoutRules() {
            return new AccessFacts(this.facts.projectId(), this.facts.administrator(), this.facts.ways(), List.of(),
                    List.of(), this.facts.enabledModules(), this.facts.lens(), null);
        }

        /**
         * Returns the facts with one more rule on a way and module, or scope, that has none yet.
         *
         * @param random the source of choices
         * @return the facts, or empty if the person has no way a rule could name
         */
        @NotNull
        Optional<AccessFacts> withOneMoreRule(@NotNull final Random random) {
            final List<AccessWay> named = this.facts.ways().stream().map(PersonWay::way)
                    .filter(java.util.Objects::nonNull).toList();
            if (named.isEmpty()) {
                return Optional.empty();
            }
            final AccessWay way = pick(random, named);
            final String module = pick(random, MODULES);
            final List<ModuleRule> moduleRules = new ArrayList<>(this.facts.moduleRules());
            final List<ScopeRule> scopeRules = new ArrayList<>(this.facts.scopeRules());
            if (random.nextBoolean()) {
                if (moduleRules.stream().anyMatch(rule -> rule.way().equals(way) && rule.moduleId().equals(module))) {
                    return Optional.empty();
                }
                moduleRules.add(new ModuleRule(UUID.randomUUID(), this.projectId, way, module,
                        pick(random, ModuleAccess.values())));
            } else {
                final String scope = pick(random, List.copyOf(SCOPES.keySet()));
                if (scopeRules.stream().anyMatch(rule -> rule.way().equals(way) && rule.moduleId().equals(module)
                        && rule.scopeId().equals(scope))) {
                    return Optional.empty();
                }
                scopeRules.add(new ScopeRule(UUID.randomUUID(), this.projectId, way, module, scope,
                        subset(random, SCOPES.get(scope), 5)));
            }
            return Optional.of(new AccessFacts(this.projectId, this.facts.administrator(), this.facts.ways(),
                    moduleRules, scopeRules, this.facts.enabledModules(), this.facts.lens(), this.facts.agent()));
        }

        /**
         * Describes the world for failure messages.
         *
         * @return the folders and the facts
         */
        @Override
        @NotNull
        public String toString() {
            return "{folders=" + this.folders.values().stream().map(folder -> folder.id() + "<" + folder.parentId())
                    .toList() + ", facts=" + this.facts + "}";
        }

        /**
         * Picks one of some values.
         *
         * @param <T>    the value type
         * @param random the source of choices
         * @param values the values
         * @return one of them
         */
        @NotNull
        static <T> T pick(@NotNull final Random random, @NotNull final T[] values) {
            return values[random.nextInt(values.length)];
        }

        /**
         * Picks one of some values.
         *
         * @param <T>    the value type
         * @param random the source of choices
         * @param values the values
         * @return one of them
         */
        @NotNull
        static <T> T pick(@NotNull final Random random, @NotNull final List<T> values) {
            return values.get(random.nextInt(values.size()));
        }

        /**
         * Picks a subset, empty now and then.
         *
         * @param <T>        the value type
         * @param random     the source of choices
         * @param values     the values
         * @param emptyOneIn how rarely the subset is forced empty
         * @return the subset
         */
        @NotNull
        static <T> Set<T> subset(@NotNull final Random random, @NotNull final List<T> values, final int emptyOneIn) {
            final Set<T> chosen = new LinkedHashSet<>();
            if (random.nextInt(emptyOneIn) == 0) {
                return chosen;
            }
            for (final T value : values) {
                if (random.nextBoolean()) {
                    chosen.add(value);
                }
            }
            return chosen;
        }

        /**
         * Writes ids as a grant holds them.
         *
         * @param ids the ids
         * @return the texts
         */
        @NotNull
        static List<String> ids(@NotNull final Set<UUID> ids) {
            return ids.stream().map(UUID::toString).toList();
        }
    }

    /**
     * The reference model: the rules of the permission package, per way and per capability.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Reference {

        /**
         * Prevents instantiation.
         */
        private Reference() {
        }

        /**
         * Returns the person's role.
         *
         * @param facts the facts
         * @return the highest role, or empty
         */
        @NotNull
        static Optional<ProjectRole> personRole(@NotNull final AccessFacts facts) {
            final List<ProjectRole> roles = new ArrayList<>();
            if (facts.administrator()) {
                roles.add(ProjectRole.OWNER);
            }
            facts.ways().forEach(way -> roles.add(way.role()));
            return roles.stream().max(Enum::compareTo);
        }

        /**
         * Tells whether the agent acts at all.
         *
         * @param facts the facts
         * @return {@code true} for a person, or an agent that may act in the project
         */
        static boolean agentActs(@NotNull final AccessFacts facts) {
            final AgentFacts agent = facts.agent();
            return agent == null || (agent.usable() && agent.grant() != null && agent.policy().agentsAllowed());
        }

        /**
         * Returns the actor's role.
         *
         * @param facts the facts
         * @return the role
         */
        @NotNull
        static Optional<ProjectRole> role(@NotNull final AccessFacts facts) {
            final Optional<ProjectRole> person = personRole(facts);
            final AgentFacts agent = facts.agent();
            if (agent == null || person.isEmpty()) {
                return person;
            }
            if (!agentActs(facts)) {
                return Optional.empty();
            }
            ProjectRole cap = ProjectRole.VIEWER;
            for (final ModuleGrant module : agent.grant().modules().values()) {
                final Set<Action> actions = actions(module, agent.policy());
                if (actions.contains(Action.READ) && (actions.contains(Action.ADD) || actions.contains(Action.CHANGE)
                        || actions.contains(Action.DELETE))) {
                    cap = ProjectRole.EDITOR;
                } else if (actions.contains(Action.READ) && actions.contains(Action.COMMENT)
                        && cap == ProjectRole.VIEWER) {
                    cap = ProjectRole.COMMENTER;
                }
            }
            return Optional.of(person.get().compareTo(cap) < 0 ? person.get() : cap);
        }

        /**
         * Returns the agent's actions in a module.
         *
         * @param module the module grant, or {@code null}
         * @param policy the policy
         * @return the actions the grant lists and the policy allows
         */
        @NotNull
        static Set<Action> actions(@Nullable final ModuleGrant module, @NotNull final AgentPolicy policy) {
            final Set<Action> actions = EnumSet.noneOf(Action.class);
            if (module != null) {
                for (final Action action : module.actions()) {
                    if (policy.actions().contains(action)) {
                        actions.add(action);
                    }
                }
            }
            return actions;
        }

        /**
         * Returns the capabilities one way gives in a module.
         *
         * @param facts  the facts
         * @param way    the way
         * @param module the module
         * @return a subset of READ, COMMENT and CHANGE
         */
        @NotNull
        static Set<Action> capabilities(@NotNull final AccessFacts facts,
                                        @NotNull final PersonWay way,
                                        @NotNull final String module) {
            final Set<Action> capabilities = EnumSet.noneOf(Action.class);
            boolean reads = true;
            boolean changes = way.role().includes(ProjectRole.EDITOR);
            final AccessWay named = way.way();
            if (named != null) {
                for (final ModuleRule rule : facts.moduleRules()) {
                    if (rule.way().equals(named) && rule.moduleId().equals(module)) {
                        reads &= rule.access() != ModuleAccess.NONE;
                        changes &= rule.access() == ModuleAccess.CHANGE;
                    }
                }
                for (final ScopeRule rule : facts.scopeRules()) {
                    if (rule.way().equals(named) && rule.moduleId().equals(module) && rule.values().isEmpty()) {
                        changes = false;
                    }
                }
            }
            if (reads) {
                capabilities.add(Action.READ);
                if (way.role().includes(ProjectRole.COMMENTER)) {
                    capabilities.add(Action.COMMENT);
                }
                if (changes) {
                    capabilities.add(Action.CHANGE);
                }
            }
            return capabilities;
        }

        /**
         * Tells whether the person has a capability in a module.
         *
         * @param facts      the facts
         * @param module     the module
         * @param capability READ, COMMENT or CHANGE
         * @return {@code true} if exempt or a way gives it
         */
        static boolean personCan(@NotNull final AccessFacts facts,
                                 @NotNull final String module,
                                 @NotNull final Action capability) {
            final Optional<ProjectRole> role = personRole(facts);
            if (role.isEmpty()) {
                return false;
            }
            if (role.get().includes(ProjectRole.ADMIN)) {
                return true;
            }
            return facts.ways().stream().anyMatch(way -> capabilities(facts, way, module).contains(capability));
        }

        /**
         * Returns the module access.
         *
         * @param facts  the facts
         * @param module the module
         * @return the access
         */
        @NotNull
        static ModuleAccess module(@NotNull final AccessFacts facts, @NotNull final String module) {
            final boolean enabled = facts.enabledModules().contains(module);
            boolean reads = personCan(facts, module, Action.READ);
            boolean changes = personCan(facts, module, Action.CHANGE) && enabled;
            final AgentFacts agent = facts.agent();
            if (agent != null) {
                final Set<Action> actions = agentActs(facts)
                        ? actions(agent.grant().modules().get(module), agent.policy()) : Set.of();
                reads &= actions.contains(Action.READ);
                changes &= actions.contains(Action.READ) && (actions.contains(Action.ADD)
                        || actions.contains(Action.CHANGE) || actions.contains(Action.DELETE));
            }
            return changes ? ModuleAccess.CHANGE : reads ? ModuleAccess.READ : ModuleAccess.NONE;
        }

        /**
         * Answers whether an action is allowed.
         *
         * @param facts  the facts
         * @param action the action
         * @param place  the document
         * @return the answer
         */
        static boolean may(@NotNull final AccessFacts facts,
                           @NotNull final Action action,
                           @NotNull final DocumentPlace place) {
            if (personRole(facts).isEmpty() || !place.projectId().equals(facts.projectId())) {
                return false;
            }
            final boolean person = switch (action) {
                case READ -> personCan(facts, place.moduleId(), Action.READ) && facts.lens().sees(place.folderId());
                case COMMENT -> personCan(facts, place.moduleId(), Action.COMMENT)
                        && facts.lens().sees(place.folderId());
                case ADD, CHANGE, DELETE -> personCan(facts, place.moduleId(), Action.CHANGE)
                        && facts.enabledModules().contains(place.moduleId()) && facts.lens().changes(place.folderId());
            };
            final AgentFacts agent = facts.agent();
            if (!person || agent == null) {
                return person;
            }
            if (!agentActs(facts)) {
                return false;
            }
            final ProjectGrant grant = agent.grant();
            final ModuleGrant module = grant.modules().get(place.moduleId());
            final Set<Action> actions = actions(module, agent.policy());
            if (module == null || !actions.contains(Action.READ) || !actions.contains(action)
                    || !(module.types().isEmpty() || module.types().contains(place.typeName()))) {
                return false;
            }
            final boolean noLists = grant.folders().isEmpty() && grant.documents().isEmpty();
            final boolean listed = grant.documents().map(ids -> ids.contains(place.documentId().toString()))
                    .orElse(false);
            boolean inFolder = false;
            if (grant.folders().isPresent()) {
                UUID current = place.folderId();
                final Set<UUID> walked = new HashSet<>();
                while (current != null && walked.add(current)) {
                    if (grant.folders().get().contains(current.toString())) {
                        inFolder = true;
                    }
                    final FolderEntity folder = facts.lens().folder(current);
                    current = folder == null ? null : folder.parentId();
                }
            }
            return noLists || listed || inFolder;
        }

        /**
         * Answers whether a change touching some scope values is allowed.
         *
         * @param facts the facts
         * @param place the document
         * @param touch the touched values
         * @return the answer
         */
        static boolean mayTouch(@NotNull final AccessFacts facts,
                                @NotNull final DocumentPlace place,
                                @NotNull final ScopeTouch touch) {
            final Optional<ProjectRole> role = personRole(facts);
            if (role.isEmpty() || !place.projectId().equals(facts.projectId())
                    || !touch.moduleId().equals(place.moduleId())) {
                return false;
            }
            boolean person = role.get().includes(ProjectRole.ADMIN);
            for (final PersonWay way : facts.ways()) {
                if (!capabilities(facts, way, place.moduleId()).contains(Action.CHANGE)) {
                    continue;
                }
                boolean all = true;
                for (final ScopeRule rule : facts.scopeRules()) {
                    if (rule.way().equals(way.way()) && rule.moduleId().equals(place.moduleId())) {
                        all &= rule.values().containsAll(touch.values().getOrDefault(rule.scopeId(), Set.of()))
                                && !touch.whole().contains(rule.scopeId());
                    }
                }
                person |= all;
            }
            final AgentFacts agent = facts.agent();
            if (!person || agent == null) {
                return person;
            }
            if (!agentActs(facts)) {
                return false;
            }
            final ModuleGrant module = agent.grant().modules().get(place.moduleId());
            final Set<Action> actions = actions(module, agent.policy());
            if (module == null || !actions.contains(Action.READ) || !(actions.contains(Action.ADD)
                    || actions.contains(Action.CHANGE) || actions.contains(Action.DELETE))) {
                return false;
            }
            for (final Map.Entry<String, List<String>> scope : module.scopes().entrySet()) {
                if (!scope.getValue().containsAll(touch.values().getOrDefault(scope.getKey(), Set.of()))
                        || touch.whole().contains(scope.getKey())) {
                    return false;
                }
            }
            return true;
        }
    }
}
