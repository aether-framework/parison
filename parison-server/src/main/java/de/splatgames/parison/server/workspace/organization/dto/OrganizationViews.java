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

package de.splatgames.parison.server.workspace.organization.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import de.splatgames.parison.server.identity.profile.dto.ProfileViews;
import de.splatgames.parison.server.workspace.organization.service.OrganizationRole;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The request and response bodies of organizations and teams.
 *
 * <p>The records are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OrganizationViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private OrganizationViews() {
    }

    /**
     * A short reference to an organization, where the API says who something belongs to.
     *
     * @param slug the short name in addresses
     * @param name the name people see
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "OrganizationReference", description = "An organization, by its short name and its name.")
    public record OrganizationReference(
            @Schema(description = "The short name in addresses; it never changes.", example = "starfall")
            @NotNull String slug,
            @Schema(description = "The name people see.", example = "Starfall Studio") @NotNull String name) {
    }

    /**
     * A short reference to a team.
     *
     * @param id   the team id
     * @param name the name people see
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TeamReference", description = "A team, by its id and its name.")
    public record TeamReference(
            @Schema(description = "The team id.") @NotNull UUID id,
            @Schema(description = "The name people see.", example = "Artists") @NotNull String name) {
    }

    /**
     * An organization as the API returns it.
     *
     * @param slug      the short name in addresses
     * @param name      the name people see
     * @param role      the role of the user asking, or {@code null} for a server administrator who does not belong to
     *                  it
     * @param members   how many people belong to it
     * @param teams     how many teams it has
     * @param projects  how many projects belong to it
     * @param createdAt when it was created
     * @param version   the version to send with a change
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Organization", description = "An organization, such as a studio, with its teams and projects.")
    public record Organization(
            @Schema(description = "The short name in addresses; it never changes.", example = "starfall")
            @NotNull String slug,
            @Schema(description = "The name people see.", example = "Starfall Studio") @NotNull String name,
            @Schema(description = "The role of the user asking; null for a server administrator who does not belong "
                    + "to the organization and manages it as if they owned it.", example = "OWNER", nullable = true)
            @Nullable OrganizationRole role,
            @Schema(description = "How many people belong to the organization.", example = "6") long members,
            @Schema(description = "How many teams the organization has.", example = "2") long teams,
            @Schema(description = "How many projects belong to the organization.", example = "3") long projects,
            @Schema(description = "When the organization was created.") @NotNull Instant createdAt,
            @Schema(description = "The version to send with a change; it rises with every change.", example = "0")
            long version) {
    }

    /**
     * The body that creates an organization.
     *
     * @param name  the name
     * @param slug  the short name, or {@code null} to derive it from the name
     * @param owner the login name of its first owner, or {@code null} for the administrator creating it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CreateOrganization", description = "Creates an organization with its first owner.")
    public record CreateOrganization(
            @Schema(description = "The name: 1 to 100 characters, no white space at either end, no control "
                    + "characters.", example = "Starfall Studio", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String name,
            @Schema(description = "The short name in addresses: 2 to 40 characters a-z, 0-9 and -, starting and "
                    + "ending with a letter or a digit. Absent or null derives it from the name; a name with too few "
                    + "Latin letters needs one.", example = "starfall", nullable = true) @Nullable String slug,
            @Schema(description = "The login name of the first owner. Absent or null makes the administrator who "
                    + "creates the organization its owner.", example = "erik", nullable = true)
            @Nullable String owner) {
    }

    /**
     * The body that renames an organization.
     *
     * @param name    the new name
     * @param version the version the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "UpdateOrganization", description = "Renames an organization, based on the version the client "
            + "read. The short name never changes.")
    public record UpdateOrganization(
            @Schema(description = "The new name: 1 to 100 characters, no white space at either end, no control "
                    + "characters.", example = "Starfall Studio", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String name,
            @Schema(description = "The version the client read; the change fails with 409 if it is outdated.",
                    example = "0", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Long version) {
    }

    /**
     * A person in an organization.
     *
     * @param username    the login name
     * @param displayName the name other users see
     * @param role        the role in the organization
     * @param teams       the organization's teams the person is in, by name
     * @param addedAt     when the person joined
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "OrganizationMember", description = "A person in an organization, with their role and teams.")
    public record OrganizationMember(
            @Schema(description = "The login name.", example = "aiko") @NotNull String username,
            @Schema(description = "The name other users see.", example = "Aiko") @NotNull String displayName,
            @Schema(description = "The role: MEMBER belongs to the organization, OWNER also manages it and owns "
                    + "its projects.", example = "MEMBER") @NotNull OrganizationRole role,
            @Schema(description = "The organization's teams the person is in, ordered by name.")
            @NotNull @Unmodifiable List<TeamReference> teams,
            @Schema(description = "When the person joined the organization.") @NotNull Instant addedAt) {
    }

    /**
     * The body that adds a person to an organization or changes their role.
     *
     * @param role the role
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SetOrganizationMember", description = "Adds a person to an organization or changes their role.")
    public record SetOrganizationMember(
            @Schema(description = "The role: MEMBER or OWNER.", example = "MEMBER",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable OrganizationRole role) {
    }

    /**
     * A person in a team.
     *
     * @param username    the login name
     * @param displayName the name other users see
     * @param provider    the key of the sign-in provider that keeps the membership in step with a group, or
     *                    {@code null} if it was added by hand
     * @param group       the provider group the membership comes from, or {@code null} if it was added by hand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TeamMember", description = "A person in a team; a membership from a sign-in provider's group "
            + "names the provider and the group.")
    public record TeamMember(
            @Schema(description = "The login name.", example = "aiko") @NotNull String username,
            @Schema(description = "The name other users see.", example = "Aiko") @NotNull String displayName,
            @Schema(description = "The key of the sign-in provider that keeps the membership in step with one of its "
                    + "groups; null if the person was added by hand, which no provider undoes.", example = "keycloak",
                    nullable = true) @Nullable String provider,
            @Schema(description = "The provider group the membership comes from; null if added by hand.",
                    example = "artists", nullable = true) @Nullable String group) {
    }

    /**
     * A team's role in a project, as the team shows it.
     *
     * @param id   the project id
     * @param name the project name
     * @param role the role the team's members have in it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TeamProject", description = "A project a team works on, with the team's role there.")
    public record TeamProject(
            @Schema(description = "The project id.") @NotNull UUID id,
            @Schema(description = "The project name.", example = "Starely") @NotNull String name,
            @Schema(description = "The role every member of the team has in the project at least.",
                    example = "EDITOR") @NotNull ProjectRole role) {
    }

    /**
     * A provider group whose members belong to a team.
     *
     * @param provider the key of the sign-in provider
     * @param group    the group as the provider names it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TeamGroup", description = "A group of a sign-in provider whose members join the team when they "
            + "sign in.")
    public record TeamGroup(
            @Schema(description = "The key of the sign-in provider: 1 to 64 characters a-z, 0-9, '.', '_' and '-'.",
                    example = "keycloak", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String provider,
            @Schema(description = "The group as the provider sends it: 1 to 256 characters, compared exactly.",
                    example = "artists", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String group) {
    }

    /**
     * A team as the API returns it.
     *
     * @param id          the team id
     * @param name        the name people see
     * @param description what the team does, or {@code null}
     * @param members     the people in the team, ordered by display name
     * @param projects    the projects the team works on that the user asking may see, ordered by name
     * @param groups      the provider groups that fill the team
     * @param version     the version to send with a change
     * @param suggestion  what the team suggests its people do, or {@code null} for nothing
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Team", description = "A team of an organization: who is in it and what it works on.")
    public record Team(
            @Schema(description = "The team id.") @NotNull UUID id,
            @Schema(description = "The name people see; unique in the organization regardless of case.",
                    example = "Artists") @NotNull String name,
            @Schema(description = "What the team does; null if nothing is said.", example = "Sprites and tiles",
                    nullable = true) @Nullable String description,
            @Schema(description = "The people in the team, ordered by display name.")
            @NotNull @Unmodifiable List<TeamMember> members,
            @Schema(description = "The projects the team works on that the user asking may see, ordered by name.")
            @NotNull @Unmodifiable List<TeamProject> projects,
            @Schema(description = "The provider groups whose members join the team when they sign in.")
            @NotNull @Unmodifiable List<TeamGroup> groups,
            @Schema(description = "The version to send with a change; it rises with every change.", example = "0")
            long version,
            @Schema(description = "What the team suggests everybody it gives access to will do, such as translating "
                    + "into German: onboarding offers it to a person who reaches a project through the team and was "
                    + "suggested nothing in person. Null for nothing.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable ProfileViews.Suggestion suggestion) {
    }

    /**
     * The body that creates a team or changes its name and description.
     *
     * @param name        the name
     * @param description what the team does, or {@code null}
     * @param version     the version the change is based on; ignored when creating
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SetTeam", description = "Creates a team, or renames it and changes its description based on the "
            + "version the client read.")
    public record SetTeam(
            @Schema(description = "The name: 1 to 100 characters, no white space at either end, no control "
                    + "characters; unique in the organization regardless of case.", example = "Artists",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String name,
            @Schema(description = "What the team does: up to 200 characters. Absent, null or empty for nothing.",
                    example = "Sprites and tiles", nullable = true) @Nullable String description,
            @Schema(description = "The version the client read; required for a change, which fails with 409 if it "
                    + "is outdated. Ignored when creating.", example = "0", nullable = true)
            @Nullable Long version) {
    }

    /**
     * The body that replaces what a team suggests its people do.
     *
     * @param activities the suggested activities, each {@code <module id>:<activity id>}, or {@code null} for none
     * @param language   the suggested language as a BCP 47 tag, or {@code null} for none
     * @param version    the version of the team the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SetTeamSuggestion", description = "Replaces what a team suggests its people do, based on the "
            + "version of the team the client read. No activities and no language remove the suggestion.")
    public record SetTeamSuggestion(
            @Schema(description = "The suggested activities, each as '<module id>:<activity id>', at most 64.",
                    example = "[\"acme.quests:write-quests\"]", nullable = true) @Nullable List<String> activities,
            @Schema(description = "The suggested language as a BCP 47 tag; null for none.", example = "de",
                    nullable = true) @Nullable String language,
            @Schema(description = "The version of the team the client read; the change fails with 409 if it is "
                    + "outdated.", example = "0", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Long version) {
    }
}
