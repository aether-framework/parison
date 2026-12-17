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

package de.splatgames.parison.server.workspace.project.permission.dto;

import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.service.AccessSource;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The bodies of the permissions API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PermissionViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private PermissionViews() {
    }

    /**
     * What a person may do in a project.
     *
     * @param role    the person's role
     * @param modules the modules a rule narrows, by module id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "EffectiveAccess", description = "What a person may do in a project: the role, and per module "
            + "what the module and scope rules on the person's ways leave of it.")
    public record EffectiveAccessView(
            @Schema(description = "The person's role in the project.", example = "EDITOR",
                    requiredMode = Schema.RequiredMode.REQUIRED) @NotNull ProjectRole role,
            @Schema(description = "The access per module id; a module that is absent is reached with the role alone.",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull @Unmodifiable Map<String, ModuleAccessView> modules) {
    }

    /**
     * What a person may do in one module.
     *
     * @param access how far the person may work with the module's documents
     * @param scopes the values the person may change, by narrowed scope id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ModuleAccessView", description = "What a person may do in one module.")
    public record ModuleAccessView(
            @Schema(description = "NONE (the module's documents are not there), READ or CHANGE.", example = "CHANGE",
                    requiredMode = Schema.RequiredMode.REQUIRED) @NotNull ModuleAccess access,
            @Schema(description = "The values the person may change, by scope id, for each scope a rule narrows on "
                    + "every way that changes the module; a scope that is absent is not narrowed. Scopes narrow only "
                    + "changes, never reads.", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull @Unmodifiable Map<String, List<String>> scopes) {
    }

    /**
     * The way a rule narrows.
     *
     * @param source   DIRECT for a membership, TEAM for a team's role
     * @param member   the member's username, for a membership
     * @param team     the team's id, for a team
     * @param teamName the team's name, for a team
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "RuleWay", description = "The membership or team role a rule narrows.")
    public record WayView(
            @Schema(description = "DIRECT for a membership, TEAM for a team's role.", example = "DIRECT",
                    requiredMode = Schema.RequiredMode.REQUIRED) @NotNull AccessSource source,
            @Schema(description = "The member's username; absent for a team.", nullable = true, example = "aiko")
            @Nullable String member,
            @Schema(description = "The team's id; absent for a membership.", nullable = true) @Nullable UUID team,
            @Schema(description = "The team's name; absent for a membership.", nullable = true,
                    example = "Localization") @Nullable String teamName) {
    }

    /**
     * A module rule.
     *
     * @param way    the way it narrows
     * @param module the module
     * @param access the most the way allows in the module
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ModuleRule", description = "Narrows what a membership or a team role allows in one module.")
    public record ModuleRuleView(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotNull WayView way,
            @Schema(description = "The module id.", example = "core.translation",
                    requiredMode = Schema.RequiredMode.REQUIRED) @NotNull String module,
            @Schema(description = "NONE or READ; CHANGE is never stored, the role alone decides then.",
                    example = "READ", requiredMode = Schema.RequiredMode.REQUIRED) @NotNull ModuleAccess access) {
    }

    /**
     * A scope rule.
     *
     * @param way    the way it narrows
     * @param module the module
     * @param scope  the module's scope
     * @param values the values the way may change
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ScopeRule", description = "Narrows the changes a membership or a team role allows in one module "
            + "to some values of one of the module's scopes.")
    public record ScopeRuleView(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotNull WayView way,
            @Schema(description = "The module id.", example = "core.translation",
                    requiredMode = Schema.RequiredMode.REQUIRED) @NotNull String module,
            @Schema(description = "The scope id, as the module declares it.", example = "language",
                    requiredMode = Schema.RequiredMode.REQUIRED) @NotNull String scope,
            @Schema(description = "The values the way may change, sorted; empty allows no change in the module.",
                    example = "[\"ja\"]", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull @Unmodifiable List<String> values) {
    }

    /**
     * A project's rules.
     *
     * @param modules the module rules
     * @param scopes  the scope rules
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectRules", description = "The module and scope rules of a project.")
    public record RulesView(
            @Schema(description = "The module rules.", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull @Unmodifiable List<ModuleRuleView> modules,
            @Schema(description = "The scope rules.", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull @Unmodifiable List<ScopeRuleView> scopes) {
    }

    /**
     * The body that sets a module rule.
     *
     * @param access the most the way allows in the module
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SetModuleAccess", description = "Sets how far a membership or team role may go in a module.")
    public record SetModuleAccess(
            @Schema(description = "NONE hides the module, READ makes it read only, CHANGE removes the rule so the "
                    + "role decides alone.", example = "READ", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable ModuleAccess access) {
    }

    /**
     * The body that sets a scope rule.
     *
     * @param values the values the way may change
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SetScopeValues", description = "Sets the values of a module scope a membership or team role may "
            + "change.")
    public record SetScopeValues(
            @Schema(description = "The values, at most 500, each 1 to 200 characters; empty allows no change in the "
                    + "module.", example = "[\"ja\"]", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable List<String> values) {
    }

    /**
     * What agents may do in a project.
     *
     * @param agentsAllowed whether agents may work in the project at all
     * @param loosestMode   the loosest mode an agent works in here
     * @param actions       the actions agents may take here
     * @param acceptByOther whether a suggestion must be accepted by someone other than the agent's person
     * @param newWriteTools whether writing tools that modules add later work at once for every agent here
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AgentPolicy", description = "What agents may do in a project; a connection can only be stricter.")
    public record AgentPolicyView(
            @Schema(description = "Whether agents may work in the project at all, the project's switch.",
                    requiredMode = Schema.RequiredMode.REQUIRED) boolean agentsAllowed,
            @Schema(description = "ACCEPT_ALL, SUGGEST_PER_AREA, SUGGEST_DELICATE or SUGGEST_FIRST; a connection in a "
                    + "looser mode also suggests what this mode suggests.", example = "SUGGEST_DELICATE",
                    requiredMode = Schema.RequiredMode.REQUIRED) @NotNull AgentMode loosestMode,
            @Schema(description = "The actions agents may take: READ, ADD, CHANGE, DELETE, COMMENT.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @NotNull @Unmodifiable List<Action> actions,
            @Schema(description = "Whether a suggestion must be accepted by someone other than the person behind the "
                    + "agent.", requiredMode = Schema.RequiredMode.REQUIRED) boolean acceptByOther,
            @Schema(description = "Whether writing tools that modules add later work at once for every agent here; "
                    + "otherwise such a tool waits until an agent's person allows it. Reading tools always work.",
                    requiredMode = Schema.RequiredMode.REQUIRED) boolean newWriteTools) {
    }

    /**
     * The body that changes a project's agent policy.
     *
     * @param loosestMode   the loosest mode an agent works in here
     * @param actions       the actions agents may take; reading is always kept
     * @param acceptByOther whether a suggestion must be accepted by someone other than the agent's person
     * @param newWriteTools whether writing tools that modules add later work at once for every agent here; {@code null}
     *                      keeps it as it is
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SetAgentPolicy", description = "Changes what agents may do in a project.")
    public record SetAgentPolicy(
            @Schema(description = "The loosest mode.", example = "SUGGEST_FIRST",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable AgentMode loosestMode,
            @Schema(description = "The actions agents may take; READ is always kept.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable List<Action> actions,
            @Schema(description = "Whether someone other than the agent's person must accept its suggestions.")
            boolean acceptByOther,
            @Schema(description = "Whether writing tools that modules add later work at once for every agent here; "
                    + "absent keeps it as it is.", nullable = true)
            @Nullable Boolean newWriteTools) {
    }
}
