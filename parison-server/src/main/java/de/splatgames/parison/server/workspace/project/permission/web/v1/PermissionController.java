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

package de.splatgames.parison.server.workspace.project.permission.web.v1;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicy;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicyService;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.dto.PermissionViews;
import de.splatgames.parison.server.workspace.project.permission.service.RuleService;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves what people may do in a project: their effective access, the module and scope rules that narrow it, and the
 * project's agent policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Project permissions", description = "What members and teams may do per module and scope, and what "
        + "agents may do in a project.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class PermissionController {

    /**
     * Reads and changes the rules.
     */
    @NotNull
    private final RuleService rules;

    /**
     * Reads and changes the agent policy.
     */
    @NotNull
    private final AgentPolicyService policies;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param rules       reads and changes the rules
     * @param policies    reads and changes the agent policy
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public PermissionController(@NotNull final RuleService rules,
                                @NotNull final AgentPolicyService policies,
                                @NotNull final CurrentUser currentUser) {
        this.rules = Objects.requireNonNull(rules, "rules");
        this.policies = Objects.requireNonNull(policies, "policies");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns what the user asking may do in a project.
     *
     * @param projectId the project id
     * @return the effective access
     */
    @NotNull
    @Operation(summary = "Returns what the user may do in a project", description = "The role, and per module what "
            + "module and scope rules leave of it. A module that is absent is reached with the role alone; owners "
            + "and administrators are never narrowed.")
    @ApiResponse(responseCode = "200", description = "The effective access.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user cannot reach it.")
    @GetMapping("/access")
    public PermissionViews.EffectiveAccessView mine(@Parameter(description = "The project id.") @NotNull
                                                    @PathVariable("projectId") final UUID projectId) {
        return view(this.rules.summaryFor(projectId, this.currentUser.require(), null));
    }

    /**
     * Returns what a person may do in a project.
     *
     * @param projectId the project id
     * @param username  the person's username
     * @return the effective access
     */
    @NotNull
    @Operation(summary = "Returns what a person may do in a project", description = "Needs ADMIN, unless the person "
            + "is the user asking.")
    @ApiResponse(responseCode = "200", description = "The effective access.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the user cannot reach it, or the "
            + "person does not reach it.")
    @GetMapping("/access/people/{username}")
    public PermissionViews.EffectiveAccessView person(@Parameter(description = "The project id.") @NotNull
                                                      @PathVariable("projectId") final UUID projectId,
                                                      @Parameter(description = "The person's username.") @NotNull
                                                      @PathVariable("username") final String username) {
        return view(this.rules.summaryFor(projectId, this.currentUser.require(), username));
    }

    /**
     * Lists a project's module and scope rules.
     *
     * @param projectId the project id
     * @return the rules
     */
    @NotNull
    @Operation(summary = "Lists a project's module and scope rules", description = "Needs ADMIN. Rules of "
            + "memberships and team roles that no longer exist are removed first.")
    @ApiResponse(responseCode = "200", description = "The rules.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user cannot reach it.")
    @GetMapping("/rules")
    public PermissionViews.RulesView list(@Parameter(description = "The project id.") @NotNull
                                          @PathVariable("projectId") final UUID projectId) {
        final RuleService.Listing listing = this.rules.listing(projectId, this.currentUser.require());
        return new PermissionViews.RulesView(listing.modules().stream().map(named -> new PermissionViews
                        .ModuleRuleView(view(named.way()), named.rule().moduleId(), named.rule().access())).toList(),
                listing.scopes().stream().map(named -> new PermissionViews.ScopeRuleView(view(named.way()),
                        named.rule().moduleId(), named.rule().scopeId(), named.rule().values().stream().sorted()
                        .toList())).toList());
    }

    /**
     * Sets how far a member may go in a module.
     *
     * @param projectId the project id
     * @param username  the member's username
     * @param moduleId  the module id
     * @param body      the access
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Sets how far a member may go in a module", description = "Needs ADMIN; narrowing an owner "
            + "needs OWNER. Narrows only the member's own membership, never what their teams give them. CHANGE "
            + "removes the rule.")
    @ApiResponse(responseCode = "204", description = "The rule is set.")
    @ApiResponse(responseCode = "403", description = "The user's role is too low.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the user cannot reach it, or the "
            + "person is no member of it.")
    @ApiResponse(responseCode = "422", description = "The access is missing or the module id is malformed.")
    @PutMapping(path = "/rules/members/{username}/modules/{moduleId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> setMemberModule(@Parameter(description = "The project id.") @NotNull
                                                @PathVariable("projectId") final UUID projectId,
                                                @Parameter(description = "The member's username.") @NotNull
                                                @PathVariable("username") final String username,
                                                @Parameter(description = "The module id.") @NotNull
                                                @PathVariable("moduleId") final String moduleId,
                                                @NotNull @RequestBody final PermissionViews.SetModuleAccess body) {
        this.rules.setModule(this.currentUser.require(), projectId, username, null, moduleId,
                required(body.access(), "access"));
        return ResponseEntity.noContent().build();
    }

    /**
     * Sets how far a team may go in a module.
     *
     * @param projectId the project id
     * @param teamId    the team id
     * @param moduleId  the module id
     * @param body      the access
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Sets how far a team may go in a module", description = "Needs ADMIN. Narrows only what the "
            + "team's role gives, never a member's own membership. CHANGE removes the rule.")
    @ApiResponse(responseCode = "204", description = "The rule is set.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the user cannot reach it, or the "
            + "team has no role in it.")
    @ApiResponse(responseCode = "422", description = "The access is missing or the module id is malformed.")
    @PutMapping(path = "/rules/teams/{teamId}/modules/{moduleId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> setTeamModule(@Parameter(description = "The project id.") @NotNull
                                              @PathVariable("projectId") final UUID projectId,
                                              @Parameter(description = "The team id.") @NotNull
                                              @PathVariable("teamId") final UUID teamId,
                                              @Parameter(description = "The module id.") @NotNull
                                              @PathVariable("moduleId") final String moduleId,
                                              @NotNull @RequestBody final PermissionViews.SetModuleAccess body) {
        this.rules.setModule(this.currentUser.require(), projectId, null, teamId, moduleId,
                required(body.access(), "access"));
        return ResponseEntity.noContent().build();
    }

    /**
     * Sets the values of a module scope a member may change.
     *
     * @param projectId the project id
     * @param username  the member's username
     * @param moduleId  the module id
     * @param scopeId   the scope id
     * @param body      the values
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Sets the values of a scope a member may change", description = "Needs ADMIN; narrowing an "
            + "owner needs OWNER. The member then changes in the module only what touches these values, such as "
            + "the texts of one language; reading is not narrowed.")
    @ApiResponse(responseCode = "204", description = "The rule is set.")
    @ApiResponse(responseCode = "403", description = "The user's role is too low.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the user cannot reach it, or the "
            + "person is no member of it.")
    @ApiResponse(responseCode = "422", description = "The values are missing or malformed.")
    @PutMapping(path = "/rules/members/{username}/modules/{moduleId}/scopes/{scopeId}",
            consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> setMemberScope(@Parameter(description = "The project id.") @NotNull
                                               @PathVariable("projectId") final UUID projectId,
                                               @Parameter(description = "The member's username.") @NotNull
                                               @PathVariable("username") final String username,
                                               @Parameter(description = "The module id.") @NotNull
                                               @PathVariable("moduleId") final String moduleId,
                                               @Parameter(description = "The scope id.") @NotNull
                                               @PathVariable("scopeId") final String scopeId,
                                               @NotNull @RequestBody final PermissionViews.SetScopeValues body) {
        this.rules.setScopeValues(this.currentUser.require(), projectId, username, null, moduleId, scopeId,
                new LinkedHashSet<>(required(body.values(), "values")));
        return ResponseEntity.noContent().build();
    }

    /**
     * Removes a member's rule on a module scope.
     *
     * @param projectId the project id
     * @param username  the member's username
     * @param moduleId  the module id
     * @param scopeId   the scope id
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Removes a member's rule on a scope", description = "Needs ADMIN; an owner's needs OWNER.")
    @ApiResponse(responseCode = "204", description = "The rule is gone, or there was none.")
    @ApiResponse(responseCode = "403", description = "The user's role is too low.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the user cannot reach it, or the "
            + "person is no member of it.")
    @DeleteMapping("/rules/members/{username}/modules/{moduleId}/scopes/{scopeId}")
    public ResponseEntity<Void> removeMemberScope(@Parameter(description = "The project id.") @NotNull
                                                  @PathVariable("projectId") final UUID projectId,
                                                  @Parameter(description = "The member's username.") @NotNull
                                                  @PathVariable("username") final String username,
                                                  @Parameter(description = "The module id.") @NotNull
                                                  @PathVariable("moduleId") final String moduleId,
                                                  @Parameter(description = "The scope id.") @NotNull
                                                  @PathVariable("scopeId") final String scopeId) {
        this.rules.setScopeValues(this.currentUser.require(), projectId, username, null, moduleId, scopeId, null);
        return ResponseEntity.noContent().build();
    }

    /**
     * Sets the values of a module scope a team may change.
     *
     * @param projectId the project id
     * @param teamId    the team id
     * @param moduleId  the module id
     * @param scopeId   the scope id
     * @param body      the values
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Sets the values of a scope a team may change", description = "Needs ADMIN.")
    @ApiResponse(responseCode = "204", description = "The rule is set.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the user cannot reach it, or the "
            + "team has no role in it.")
    @ApiResponse(responseCode = "422", description = "The values are missing or malformed.")
    @PutMapping(path = "/rules/teams/{teamId}/modules/{moduleId}/scopes/{scopeId}",
            consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> setTeamScope(@Parameter(description = "The project id.") @NotNull
                                             @PathVariable("projectId") final UUID projectId,
                                             @Parameter(description = "The team id.") @NotNull
                                             @PathVariable("teamId") final UUID teamId,
                                             @Parameter(description = "The module id.") @NotNull
                                             @PathVariable("moduleId") final String moduleId,
                                             @Parameter(description = "The scope id.") @NotNull
                                             @PathVariable("scopeId") final String scopeId,
                                             @NotNull @RequestBody final PermissionViews.SetScopeValues body) {
        this.rules.setScopeValues(this.currentUser.require(), projectId, null, teamId, moduleId, scopeId,
                new LinkedHashSet<>(required(body.values(), "values")));
        return ResponseEntity.noContent().build();
    }

    /**
     * Removes a team's rule on a module scope.
     *
     * @param projectId the project id
     * @param teamId    the team id
     * @param moduleId  the module id
     * @param scopeId   the scope id
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Removes a team's rule on a scope", description = "Needs ADMIN.")
    @ApiResponse(responseCode = "204", description = "The rule is gone, or there was none.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the user cannot reach it, or the "
            + "team has no role in it.")
    @DeleteMapping("/rules/teams/{teamId}/modules/{moduleId}/scopes/{scopeId}")
    public ResponseEntity<Void> removeTeamScope(@Parameter(description = "The project id.") @NotNull
                                                @PathVariable("projectId") final UUID projectId,
                                                @Parameter(description = "The team id.") @NotNull
                                                @PathVariable("teamId") final UUID teamId,
                                                @Parameter(description = "The module id.") @NotNull
                                                @PathVariable("moduleId") final String moduleId,
                                                @Parameter(description = "The scope id.") @NotNull
                                                @PathVariable("scopeId") final String scopeId) {
        this.rules.setScopeValues(this.currentUser.require(), projectId, null, teamId, moduleId, scopeId, null);
        return ResponseEntity.noContent().build();
    }

    /**
     * Returns what agents may do in a project.
     *
     * @param projectId the project id
     * @return the policy
     */
    @NotNull
    @Operation(summary = "Returns what agents may do in a project", description = "Every member may read it.")
    @ApiResponse(responseCode = "200", description = "The policy.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user cannot reach it.")
    @GetMapping("/agent-policy")
    public PermissionViews.AgentPolicyView policy(@Parameter(description = "The project id.") @NotNull
                                                  @PathVariable("projectId") final UUID projectId) {
        this.rules.requireRole(projectId, this.currentUser.require(), ProjectRole.VIEWER);
        return view(this.policies.of(projectId));
    }

    /**
     * Changes what agents may do in a project.
     *
     * @param projectId the project id
     * @param body      the policy
     * @return the policy now
     */
    @NotNull
    @Operation(summary = "Changes what agents may do in a project", description = "Needs OWNER. A connection can "
            + "only be stricter than the policy. Whether agents may work in the project at all is switched "
            + "separately.")
    @ApiResponse(responseCode = "200", description = "The policy now.")
    @ApiResponse(responseCode = "403", description = "The user is no owner of the project.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user cannot reach it.")
    @ApiResponse(responseCode = "422", description = "The mode or the actions are missing.")
    @PutMapping(path = "/agent-policy", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PermissionViews.AgentPolicyView setPolicy(@Parameter(description = "The project id.") @NotNull
                                                     @PathVariable("projectId") final UUID projectId,
                                                     @NotNull @RequestBody final PermissionViews.SetAgentPolicy body) {
        final EnumSet<Action> actions = EnumSet.noneOf(Action.class);
        actions.addAll(required(body.actions(), "actions"));
        return view(this.policies.change(this.currentUser.require(), projectId,
                required(body.loosestMode(), "loosestMode"), actions, body.acceptByOther(),
                body.newWriteTools() != null ? body.newWriteTools() : this.policies.of(projectId).newWriteTools()));
    }

    /**
     * Shows a summary.
     *
     * @param summary the summary of someone who reaches the project
     * @return the view
     */
    @NotNull
    private static PermissionViews.EffectiveAccessView view(@NotNull final RuleService.Summary summary) {
        final Map<String, PermissionViews.ModuleAccessView> modules = new LinkedHashMap<>();
        summary.modules().forEach((module, access) -> modules.put(module,
                new PermissionViews.ModuleAccessView(access.access(), access.scopes())));
        return new PermissionViews.EffectiveAccessView(Objects.requireNonNull(summary.role(), "role"), modules);
    }

    /**
     * Shows a named way.
     *
     * @param way the way
     * @return the view
     */
    @NotNull
    private static PermissionViews.WayView view(@NotNull final RuleService.NamedWay way) {
        return new PermissionViews.WayView(way.source(), way.member(), way.team(), way.teamName());
    }

    /**
     * Shows a policy.
     *
     * @param policy the policy
     * @return the view
     */
    @NotNull
    private static PermissionViews.AgentPolicyView view(@NotNull final AgentPolicy policy) {
        final EnumSet<Action> actions = EnumSet.noneOf(Action.class);
        actions.addAll(policy.actions());
        return new PermissionViews.AgentPolicyView(policy.agentsAllowed(), policy.loosestMode(), List.copyOf(actions),
                policy.acceptByOther(), policy.newWriteTools());
    }

    /**
     * Checks that a body field is there.
     *
     * @param <T>   the field's type
     * @param value the value
     * @param name  the field's name
     * @return the value
     * @throws ApiException with status 422 if it is missing
     */
    @NotNull
    private static <T> T required(@Nullable final T value, @NotNull final String name) {
        if (value == null) {
            throw ApiException.invalid("The field \"" + name + "\" is required");
        }
        return value;
    }
}
