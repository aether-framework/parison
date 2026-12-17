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

package de.splatgames.parison.server.identity.agent.policy;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.policy.persistence.AgentPolicyRows;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.workspace.project.permission.AccessChanged;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.service.ProjectAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.time.Clock;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads and changes the agent policies of projects.
 *
 * <p>A project's policy is what its owners set, or {@link AgentPolicy#defaults(UUID)} until they set one; its
 * {@link AgentPolicy#agentsAllowed()} is always the project's agent switch, which is changed elsewhere. Only the
 * project's owners (and server administrators) change a policy, never through an agent, and every change goes to the
 * security log. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class AgentPolicyService {

    /**
     * Stores the policies.
     */
    @NotNull
    private final AgentPolicyRows rows;

    /**
     * Tells the role of the person who changes a policy.
     */
    @NotNull
    private final ProjectAccess access;

    /**
     * Records the changes.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The clock of the changes.
     */
    @NotNull
    private final Clock clock;

    /**
     * Tells listeners that access in a project changed.
     */
    @NotNull
    private final ApplicationEventPublisher publisher;

    /**
     * Creates the service.
     *
     * @param rows   stores the policies
     * @param access tells the role of the person who changes a policy
     * @param events records the changes
     * @param clock     the clock of the changes
     * @param publisher tells listeners that access in a project changed
     * @throws NullPointerException if an argument is {@code null}
     */
    public AgentPolicyService(@NotNull final AgentPolicyRows rows,
                              @NotNull final ProjectAccess access,
                              @NotNull final SecurityEvents events,
                              @NotNull final Clock clock,
                              @NotNull final ApplicationEventPublisher publisher) {
        this.rows = Objects.requireNonNull(rows, "rows");
        this.access = Objects.requireNonNull(access, "access");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.publisher = Objects.requireNonNull(publisher, "publisher");
    }

    /**
     * Returns a project's policy.
     *
     * @param projectId the project
     * @return the policy; for a project that does not exist, one that allows agents nothing
     */
    @NotNull
    @Transactional(readOnly = true)
    public AgentPolicy of(@NotNull final UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        final boolean allowed = this.rows.agentsEnabled(projectId).orElse(false);
        return this.rows.find(projectId, allowed).orElseGet(() -> {
            final AgentPolicy defaults = AgentPolicy.defaults(projectId);
            return new AgentPolicy(projectId, allowed, defaults.loosestMode(), defaults.actions(),
                    defaults.acceptByOther(), defaults.newWriteTools());
        });
    }

    /**
     * Changes a project's policy.
     *
     * @param by            who changes it: an owner of the project, acting themselves
     * @param projectId     the project
     * @param loosestMode   the loosest mode agents may work in
     * @param actions       the actions agents may take; reading is always among them
     * @param acceptByOther whether a suggestion must be accepted by someone other than the person behind the agent
     * @param newWriteTools whether writing tools that modules add later work at once for every connection
     * @return the policy now
     * @throws ApiException         with status 404 if the person does not reach the project, 403 if they are not an
     *                              owner of it or act through an agent
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Transactional
    public AgentPolicy change(@NotNull final UserEntity by,
                              @NotNull final UUID projectId,
                              @NotNull final AgentMode loosestMode,
                              @NotNull final Set<Action> actions,
                              final boolean acceptByOther,
                              final boolean newWriteTools) {
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(loosestMode, "loosestMode");
        final ProjectRole role = this.access.roleOf(projectId, by).orElseThrow(() -> ApiException.notFound(
                "There is no project " + projectId));
        if (!role.includes(ProjectRole.OWNER)) {
            throw ApiException.forbidden("Only the project's owners decide what agents may do in it");
        }
        final EnumSet<Action> allowed = EnumSet.of(Action.READ);
        allowed.addAll(actions);
        final AgentPolicy policy = new AgentPolicy(projectId, this.rows.agentsEnabled(projectId).orElse(false),
                loosestMode, allowed, acceptByOther, newWriteTools);
        this.rows.put(policy, by.id(), this.clock.instant());
        this.events.event(SecurityEventKind.AGENT_POLICY_CHANGED).actor(by).detail("project", projectId)
                .detail("loosestMode", loosestMode.name())
                .detail("actions", allowed.stream().map(Action::name).collect(Collectors.joining(",")))
                .detail("acceptByOther", acceptByOther).detail("newWriteTools", newWriteTools).record();
        this.publisher.publishEvent(new AccessChanged(projectId));
        return policy;
    }
}
