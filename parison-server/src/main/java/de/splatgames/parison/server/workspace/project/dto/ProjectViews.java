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

package de.splatgames.parison.server.workspace.project.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.profile.dto.ProfileViews;
import de.splatgames.parison.server.platform.modules.dto.ModuleInfo;
import de.splatgames.parison.server.workspace.organization.dto.OrganizationViews;
import de.splatgames.parison.server.workspace.project.service.AccessSource;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The request and response bodies of the project endpoints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.workspace.project.web.v1.ProjectController
 * @see de.splatgames.parison.server.workspace.project.web.v1.ProjectModuleController
 */
public final class ProjectViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private ProjectViews() {
    }

    /**
     * A project as the API returns it.
     *
     * @param id          the project id
     * @param name        the name users see
     * @param description what the project is, or {@code null} if it has no description
     * @param role        the effective role of the user asking
     * @param organization the organization the project belongs to, or {@code null} if it belongs to its owners
     * @param createdAt   when the project was created
     * @param updatedAt   when the project was last changed
     * @param updatedBy   who created the project or last changed it, or {@code null} if nobody is recorded
     * @param version     the version to send with a change
     * @param modules     the ids of the modules the project uses, in the order they were enabled
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Project", description = "A project.")
    public record Project(
            @Schema(description = "The project id.") @NotNull UUID id,
            @Schema(description = "The name users see.", example = "Starely") @NotNull String name,
            @Schema(description = "What the project is, in one line of at most 200 characters; absent if the "
                    + "project has no description.", example = "Dialogue and item data of the Glazz2D game",
                    nullable = true) @Nullable String description,
            @Schema(description = "The effective role of the user asking: the highest of their own membership, the "
                    + "roles of their teams, and OWNER for owners of the project's organization; server "
                    + "administrators act as OWNER.", example = "OWNER") @NotNull ProjectRole role,
            @Schema(description = "The organization the project belongs to; null if it belongs to the people who "
                    + "own it.", nullable = true) @Nullable OrganizationViews.OrganizationReference organization,
            @Schema(description = "When the project was created.") @NotNull Instant createdAt,
            @Schema(description = "When the project itself was last changed: created, renamed, its description "
                    + "changed, or a module enabled or disabled. Changes of documents do not count; see the document "
                    + "changes for those.")
            @NotNull Instant updatedAt,
            @Schema(description = "Who made that change; absent for projects changed before users were recorded.",
                    nullable = true) @Nullable AccountViews.UserReference updatedBy,
            @Schema(description = "The version to send with a change; it rises with every change.", example = "0")
            long version,
            @Schema(description = "The modules the project uses, in the order they were enabled.")
            @NotNull @Unmodifiable List<String> modules) {
    }

    /**
     * The body of a request that creates a project.
     *
     * @param name        the project name
     * @param description  the project description, or {@code null} for none
     * @param organization the slug of the organization it belongs to, or {@code null} for a personal project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CreateProject", description = "Creates a project.")
    public record CreateProject(
            @Schema(description = "The project name: 1 to 100 characters, no white space at either end, no control "
                    + "characters.", example = "Starely", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String name,
            @Schema(description = "What the project is: up to 200 characters, no white space at either end, no "
                    + "control characters such as line breaks. Absent, null or empty for no description.",
                    example = "Dialogue and item data of the Glazz2D game", nullable = true)
            @Nullable String description,
            @Schema(description = "The short name of the organization the project belongs to; its owners own it, "
                    + "and only they may create it there. Absent or null for a personal project, owned by its "
                    + "creator.", example = "starfall", nullable = true) @Nullable String organization) {
    }

    /**
     * The body that gives a project to an organization or back to the people who own it.
     *
     * @param organization the slug of the organization, or {@code null} for the people who own it
     * @param version      the version the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "MoveProject", description = "Gives a project to an organization, or back to the people who own "
            + "it, based on the version the client read.")
    public record MoveProject(
            @Schema(description = "The short name of the organization; null gives the project back to people and "
                    + "makes the user asking one of its owners.", example = "starfall", nullable = true)
            @Nullable String organization,
            @Schema(description = "The version the client read; the change fails with 409 if it is outdated.",
                    example = "0", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Long version) {
    }

    /**
     * The body of a request that changes the name or the description of a project.
     *
     * @param name        the new name, or {@code null} to keep it
     * @param description the new description, the empty text to remove it, or {@code null} to keep it
     * @param version     the version the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "UpdateProject", description = "Changes the name, the description or both of a project, based "
            + "on the version the client read. A field that is absent or null stays as it is; at least one of name "
            + "and description must be sent.")
    public record UpdateProject(
            @Schema(description = "The new name: 1 to 100 characters, no white space at either end, no control "
                    + "characters. Absent or null keeps the name.", example = "Starely", nullable = true)
            @Nullable String name,
            @Schema(description = "The new description: up to 200 characters, no white space at either end, no "
                    + "control characters. The empty text removes the description; absent or null keeps it.",
                    example = "Dialogue and item data of the Glazz2D game", nullable = true)
            @Nullable String description,
            @Schema(description = "The version the client read; the change fails with 409 if it is outdated.",
                    example = "0", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Long version) {
    }

    /**
     * The body of a request that renames a document.
     *
     * @param name    the new name
     * @param version the version the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Rename", description = "Renames a resource, based on the version the client read.")
    public record Rename(
            @Schema(description = "The new name: 1 to 100 characters, no white space at either end, no control "
                    + "characters.", example = "Starely", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String name,
            @Schema(description = "The version the client read; the change fails with 409 if it is outdated.",
                    example = "0", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Long version) {
    }

    /**
     * One way a person reaches a project.
     *
     * @param source       the kind of way
     * @param role         the role it gives
     * @param team         the team, for a team's role; {@code null} otherwise
     * @param organization the team's organization, or the organization whose owners own the project; {@code null}
     *                     for a direct membership
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectAccess", description = "One way a person reaches a project: their own membership, a "
            + "team's role, or owning the project's organization.")
    public record Access(
            @Schema(description = "DIRECT for the person's own membership, TEAM for a team's role, ORGANIZATION for "
                    + "an owner of the project's organization.", example = "TEAM") @NotNull AccessSource source,
            @Schema(description = "The role this way gives.", example = "EDITOR") @NotNull ProjectRole role,
            @Schema(description = "The team, for TEAM; null otherwise.", nullable = true)
            @Nullable OrganizationViews.TeamReference team,
            @Schema(description = "The team's organization for TEAM, the project's organization for ORGANIZATION; "
                    + "null for DIRECT.", nullable = true)
            @Nullable OrganizationViews.OrganizationReference organization) {
    }

    /**
     * A person who reaches a project.
     *
     * @param username    the person's login name
     * @param displayName the person's display name
     * @param role        the person's effective role
     * @param directRole  the role of the person's own membership, or {@code null} if they have none
     * @param access      every way the person reaches the project, highest role first
     * @param suggestion  what the person who added the member suggested they would do, or {@code null}
     * @param endsAt      the last day of the person's own membership, inclusive, or {@code null} without an end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectMember", description = "A person who works on a project: a member, a member of a team "
            + "with a role in it, or an owner of its organization.")
    public record Member(
            @Schema(description = "The login name.", example = "erik") @NotNull String username,
            @Schema(description = "The display name.", example = "Erik") @NotNull String displayName,
            @Schema(description = "The effective role in the project: the highest of every way in access.",
                    example = "EDITOR") @NotNull ProjectRole role,
            @Schema(description = "The role of the person's own membership, which the members endpoints change; "
                    + "null if the person reaches the project only through teams or the organization.",
                    example = "VIEWER", nullable = true) @Nullable ProjectRole directRole,
            @Schema(description = "Every way the person reaches the project, highest role first; never empty.")
            @NotNull @Unmodifiable List<Access> access,
            @Schema(description = "What the person who added the member suggested they would do; null if nothing "
                    + "was suggested. The member's own choice is theirs and is not shown here.", nullable = true)
            @Nullable ProfileViews.Suggestion suggestion,
            @Schema(description = "The last day of the person's own membership, inclusive; the membership ends once "
                    + "the day is over (UTC). Null without an end. Set it at .../members/{username}/access.",
                    example = "2026-12-31", nullable = true) @Nullable LocalDate endsAt) {
    }

    /**
     * The body that adds a member or changes a member's role.
     *
     * @param role       the role
     * @param suggestion what the member is suggested to do, or {@code null} to keep the current suggestion
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SetMember", description = "Adds a member or changes a member's role.")
    public record SetMember(
            @Schema(description = "The role: VIEWER reads, COMMENTER also comments, EDITOR also edits documents, "
                    + "ADMIN also manages the project, OWNER also manages owners and deletes it.", example = "EDITOR",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable ProjectRole role,
            @Schema(description = "Optionally, what the member is invited to do, for example to translate into "
                    + "Japanese: activities as '<module id>:<activity id>' and a language. Onboarding offers it to "
                    + "the member as a suggestion they can change, now and later. Absent or null keeps the current "
                    + "suggestion; one with no activities and no language removes it.", nullable = true)
            @Nullable ProfileViews.Suggestion suggestion) {
    }

    /**
     * The languages a project's game ships in.
     *
     * @param source    the language texts are first written in, or {@code null} if the project names none
     * @param languages every language of the project, the source first among them
     * @param version   the version to send with a change
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectLanguages", description = "The languages the project's game ships in, with the source "
            + "language its texts are first written in.")
    public record Languages(
            @Schema(description = "The source language as a BCP 47 tag; null if the project names none.",
                    example = "en", nullable = true) @Nullable String source,
            @Schema(description = "Every language of the project as BCP 47 tags, in the order people see them; the "
                    + "source language is among them.", example = "[\"en\",\"de\",\"ja\"]")
            @NotNull @Unmodifiable List<String> languages,
            @Schema(description = "The version to send with a change; 0 while the project never named languages.",
                    example = "0") long version) {
    }

    /**
     * The body that changes the languages of a project.
     *
     * @param source    the source language, or {@code null} for none
     * @param languages every language of the project
     * @param version   the version the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SetProjectLanguages", description = "Replaces the project's languages, based on the version the "
            + "client read.")
    public record SetLanguages(
            @Schema(description = "The source language as a BCP 47 tag; it must be in the list. Null for none, which "
                    + "only an empty list allows.", example = "en", nullable = true) @Nullable String source,
            @Schema(description = "Every language as BCP 47 tags of at most 35 characters, each once regardless of "
                    + "case, at most 100, in the order people see them.", example = "[\"en\",\"de\",\"ja\"]",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable List<String> languages,
            @Schema(description = "The version the client read; the change fails with 409 if it is outdated.",
                    example = "0", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Long version) {
    }

    /**
     * A document that works in languages, compared with the project's.
     *
     * @param id        the document id
     * @param module    the module id
     * @param type      the document type name
     * @param name      the document name
     * @param languages the languages the document works in, or {@code null} if they cannot be read
     * @param missing   the project's languages the document lacks
     * @param extra     the document's languages the project does not have
     * @param problem   why the document could not be read or did not take on the languages, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "LanguageDocument", description = "A document whose type works in languages, with the languages "
            + "it has and how they differ from the project's.")
    public record LanguageDocument(
            @Schema(description = "The document id.") @NotNull UUID id,
            @Schema(description = "The module id.", example = "acme.dialogue") @NotNull String module,
            @Schema(description = "The document type name.", example = "conversation") @NotNull String type,
            @Schema(description = "The document name.", example = "Harbor") @NotNull String name,
            @Schema(description = "The languages the document works in; null if they could not be read.",
                    example = "[\"en\",\"ja\"]", nullable = true) @Nullable @Unmodifiable List<String> languages,
            @Schema(description = "The project's languages the document lacks.", example = "[\"de\"]")
            @NotNull @Unmodifiable List<String> missing,
            @Schema(description = "The document's languages the project does not have.", example = "[]")
            @NotNull @Unmodifiable List<String> extra,
            @Schema(description = "Why the document could not be read, or did not take on the project's languages "
                    + "in this change; null if nothing went wrong. The document is unchanged then.",
                    nullable = true) @Nullable String problem) {
    }

    /**
     * The languages of a project and every document that works in languages.
     *
     * @param languages the project's languages
     * @param documents the documents whose types work in languages, ordered by module, type and name
     * @param changed   how many documents this change updated; 0 for a read
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "LanguageOverview", description = "The project's languages, and every document whose type "
            + "works in languages with how it differs from them.")
    public record LanguageOverview(
            @Schema(description = "The project's languages.") @NotNull Languages languages,
            @Schema(description = "The documents whose types work in languages and that lie in folders the person "
                    + "sees, ordered by module, type and name.")
            @NotNull @Unmodifiable List<LanguageDocument> documents,
            @Schema(description = "How many documents the change took the project's languages into; 0 for a read.",
                    example = "3") int changed) {
    }

    /**
     * A module a project uses.
     *
     * @param module    the module id
     * @param enabledAt when the module was enabled
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectModule", description = "A module a project uses.")
    public record ProjectModule(
            @Schema(description = "The module id.", example = "acme.quests") @NotNull String module,
            @Schema(description = "When the module was enabled.") @NotNull Instant enabledAt) {
    }

    /**
     * A module that goes on, or went on, when a person turns a module on.
     *
     * @param module   the module id
     * @param neededBy the module that needs it and brings it along, or {@code null} for the module the person turns on
     * @param reason   what {@code neededBy} uses it for, as that module declared it, or {@code null} if it declared
     *                 nothing or {@code neededBy} is {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ModuleStep", description = "A module that goes on when a person turns a module on: the module "
            + "itself, or one it needs that the project does not use yet.")
    public record ModuleStep(
            @Schema(description = "The module id.", example = "core.world") @NotNull String module,
            @Schema(description = "The module that needs this one and brings it along; left out for the module the "
                    + "person turns on.", example = "core.npc", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable String neededBy,
            @Schema(description = "What neededBy uses this module for, a phrase that completes \"<neededBy> builds "
                    + "on <module> ...\", such as \"for its calendar and clock\"; left out if that module "
                    + "declared none.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable ModuleInfo.Localized reason) {
    }

    /**
     * A document that turning a module on creates, before it is created.
     *
     * @param module the id of the module the document belongs to
     * @param type   the document type name
     * @param name   the name it gets
     * @param folder the folder it goes into, or {@code null} for the top of the project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PlannedDocument", description = "A document turning a module on creates: the one document of a "
            + "type a project holds once, which the project has neither in its tree nor in its trash.")
    public record PlannedDocument(
            @Schema(description = "The id of the module the document belongs to.", example = "core.world")
            @NotNull String module,
            @Schema(description = "The document type name.", example = "world") @NotNull String type,
            @Schema(description = "The name it gets, free in its folder.", example = "World") @NotNull String name,
            @Schema(description = "The folder it goes into; null for the top of the project.", nullable = true)
            @Nullable UUID folder) {
    }

    /**
     * What turning a module on in a project would do.
     *
     * @param module    the module the person turns on
     * @param modules   the modules that go on, each after those it needs, the module itself last
     * @param documents the documents that are created
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ModulePlan", description = "What turning a module on would do, to show before the person "
            + "agrees: every module that goes on with it and why, and every document that is created, with its "
            + "name and folder.")
    public record ModulePlan(
            @Schema(description = "The module the person turns on.", example = "core.npc") @NotNull String module,
            @Schema(description = "The modules that go on, each after those it needs, the module itself last; "
                    + "empty if the project uses it already.") @NotNull @Unmodifiable List<ModuleStep> modules,
            @Schema(description = "The documents that are created, in the order of the modules.")
            @NotNull @Unmodifiable List<PlannedDocument> documents) {
    }

    /**
     * The body of a request to turn a module on.
     *
     * @param folder the folder documents the module creates go into, or {@code null} for the top of the project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "EnableModule", description = "How to turn a module on.")
    public record EnableModule(
            @Schema(description = "The folder the documents created along go into; null or left out for the top of "
                    + "the project.", nullable = true) @Nullable UUID folder) {
    }

    /**
     * A document turning a module on created.
     *
     * @param id     the document id
     * @param module the id of the module the document belongs to
     * @param type   the document type name
     * @param name   the document name
     * @param folder the folder it lies in, or {@code null} for the top of the project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CreatedDocument", description = "A document turning a module on created.")
    public record CreatedDocument(
            @Schema(description = "The document id; open it at /projects/{projectId}/documents/{id}.")
            @NotNull UUID id,
            @Schema(description = "The id of the module the document belongs to.", example = "core.world")
            @NotNull String module,
            @Schema(description = "The document type name.", example = "world") @NotNull String type,
            @Schema(description = "The document name.", example = "World") @NotNull String name,
            @Schema(description = "The folder it lies in; null for the top of the project.", nullable = true)
            @Nullable UUID folder) {
    }

    /**
     * What turning a module on did.
     *
     * @param module    the module the person turned on
     * @param modules   the modules turned on, in order, the module itself last
     * @param documents the documents created
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ModulesEnabled", description = "What turning a module on did: the modules that went on and the "
            + "documents created, to tell the person afterwards.")
    public record ModulesEnabled(
            @Schema(description = "The module the person turned on.", example = "core.npc") @NotNull String module,
            @Schema(description = "The modules turned on, in order, the module itself last; empty if it was on "
                    + "already.") @NotNull @Unmodifiable List<ModuleStep> modules,
            @Schema(description = "The documents created, in the order of the modules.")
            @NotNull @Unmodifiable List<CreatedDocument> documents) {
    }

    /**
     * A team with a role in a project.
     *
     * @param team    the team
     * @param role    the role its members have in the project at least
     * @param members the people in the team, ordered by display name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectTeam", description = "A team with a role in the project, and who is in it.")
    public record ProjectTeam(
            @Schema(description = "The team.") @NotNull OrganizationViews.TeamReference team,
            @Schema(description = "The role every member of the team has in the project at least.",
                    example = "EDITOR") @NotNull ProjectRole role,
            @Schema(description = "The people in the team, ordered by display name.")
            @NotNull @Unmodifiable List<AccountViews.UserReference> members) {
    }

    /**
     * The teams of a project, and those that could be given a role.
     *
     * @param organization the organization the project belongs to, or {@code null} for a personal project
     * @param teams        the teams with a role, ordered by name
     * @param available    the organization's other teams, ordered by name; empty unless the user asking manages the
     *                     project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectTeams", description = "The teams with a role in the project. Only projects of an "
            + "organization can give its teams a role.")
    public record ProjectTeams(
            @Schema(description = "The organization the project belongs to; null for a personal project, which "
                    + "has no teams.", nullable = true) @Nullable OrganizationViews.OrganizationReference organization,
            @Schema(description = "The teams with a role, ordered by name.")
            @NotNull @Unmodifiable List<ProjectTeam> teams,
            @Schema(description = "The organization's teams without a role, ordered by name; empty unless the user "
                    + "asking manages the project.") @NotNull @Unmodifiable List<OrganizationViews.TeamReference>
            available) {
    }

    /**
     * The body that gives a team a role in a project.
     *
     * @param role the role
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SetProjectTeam", description = "Gives a team a role in a project or changes it.")
    public record SetTeam(
            @Schema(description = "VIEWER, COMMENTER, EDITOR or ADMIN. Teams are never owners; the organization's "
                    + "owners own its projects.", example = "EDITOR", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable ProjectRole role) {
    }
}
