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

package de.splatgames.parison.server.workspace.people.dto;

import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.profile.dto.ProfileViews;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The request and response bodies of the people of a server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PeopleViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private PeopleViews() {
    }

    /**
     * A person with an account on the server, as an administrator sees them.
     *
     * @param username      the login name
     * @param displayName   the name other people see
     * @param email         the email address, or {@code null} if none is known
     * @param administrator whether the person administers the server
     * @param state         {@code INVITED}, {@code ACTIVE} or {@code DISABLED}
     * @param createdAt     when the account was created
     * @param lastSignInAt  when the person last signed in, or {@code null} if never
     * @param version       the version to send with a change of the account
     * @param signInMethods the ways the person can sign in now
     * @param secondFactor  whether the person has a second factor
     * @param invitation    the open invitation of an invited person, or {@code null}
     * @param projects      the projects the person is a member of, by project name
     * @param throughGroups the projects the person reaches through a team or as an owner of the project's
     *                      organization, by project name
     * @param resetLink     the newest reset link of an active person that still works, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Person", description = "A person with an account on the server, as an administrator sees them.")
    public record Person(
            @Schema(description = "The login name.", example = "aiko") @NotNull String username,
            @Schema(description = "The name other people see.", example = "Aiko") @NotNull String displayName,
            @Schema(description = "The email address; absent if none is known.", example = "aiko@example.com",
                    nullable = true) @Nullable String email,
            @Schema(description = "Whether the person administers the server.") boolean administrator,
            @Schema(description = "INVITED: has not accepted the invitation yet; ACTIVE: can sign in; DISABLED: "
                    + "switched off or removed from the server.", allowableValues = {"INVITED", "ACTIVE",
                "DISABLED"}) @NotNull String state,
            @Schema(description = "When the account was created.") @NotNull Instant createdAt,
            @Schema(description = "When the person last signed in; absent if never.", nullable = true)
            @Nullable Instant lastSignInAt,
            @Schema(description = "The version to send with a change of the account.", example = "0") long version,
            @Schema(description = "The ways the person can sign in now; empty until an invitation is accepted.")
            @NotNull List<AccountViews.SignInMethod> signInMethods,
            @Schema(description = "Whether the person has a second factor.") boolean secondFactor,
            @Schema(description = "The open invitation of an invited person; absent otherwise, and once it was "
                    + "canceled.", nullable = true) @Nullable Invitation invitation,
            @Schema(description = "The projects the person is a member of, by project name.")
            @NotNull List<Membership> projects,
            @Schema(description = "The projects the person reaches through a team or as an owner of the project's "
                    + "organization, by project name; removing the person ends these too.")
            @NotNull List<GroupAccess> throughGroups,
            @Schema(description = "The newest reset link of an active person that still works; absent when there "
                    + "is none.", nullable = true) @Nullable ResetLink resetLink) {
    }

    /**
     * A reset link of an active person that still works.
     *
     * @param createdBy who created the link, or {@code null} for the host, a deleted account, or the person asking
     *                  for it on the sign-in page
     * @param createdAt when the link was created
     * @param expiresAt when it stops working
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PersonResetLink", description = "A reset link of an active person that still works: someone "
            + "may choose a new password with it until it expires.")
    public record ResetLink(
            @Schema(description = "Who created it; absent for the host, a deleted account, or the person asking for "
                    + "it on the sign-in page.", nullable = true) @Nullable AccountViews.UserReference createdBy,
            @Schema(description = "When it was created.") @NotNull Instant createdAt,
            @Schema(description = "When it stops working.") @NotNull Instant expiresAt) {
    }

    /**
     * A project a person reaches through a team or as an owner of the project's organization.
     *
     * @param projectId   the project id
     * @param projectName the project's name
     * @param role        the role the way gives
     * @param through     {@code TEAM} or {@code ORGANIZATION}
     * @param name        the team's or the organization's name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PersonGroupAccess", description = "A project a person reaches through a team or as an owner of "
            + "the project's organization.")
    public record GroupAccess(
            @Schema(description = "The project id.") @NotNull UUID projectId,
            @Schema(description = "The project's name.", example = "Starely") @NotNull String projectName,
            @Schema(description = "The role the way gives.", allowableValues = {"VIEWER", "COMMENTER", "EDITOR",
                    "ADMIN", "OWNER"})
            @NotNull String role,
            @Schema(description = "How the person reaches the project.", allowableValues = {"TEAM", "ORGANIZATION"})
            @NotNull String through,
            @Schema(description = "The team's name for TEAM, the organization's for ORGANIZATION.",
                    example = "Translators") @NotNull String name) {
    }

    /**
     * The open invitation of an invited person.
     *
     * @param createdBy who created the link, or {@code null} for the host or a deleted account
     * @param createdAt when the link was created
     * @param expiresAt when it stops working
     * @param expired   whether it has stopped working; a new link is needed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Invitation", description = "The newest invitation link of an invited person.")
    public record Invitation(
            @Schema(description = "Who created it; absent for the host or a deleted account.", nullable = true)
            @Nullable AccountViews.UserReference createdBy,
            @Schema(description = "When it was created.") @NotNull Instant createdAt,
            @Schema(description = "When it stops working.") @NotNull Instant expiresAt,
            @Schema(description = "Whether it has stopped working, so a new link is needed.") boolean expired) {
    }

    /**
     * A project membership of a person.
     *
     * @param projectId   the project
     * @param projectName the project's name
     * @param role        the person's role in it
     * @param accessUntil the last day of access, inclusive, or {@code null} without an end
     * @param onlyOwner   whether the person is the only owner of a personal project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PersonMembership", description = "A project membership of a person.")
    public record Membership(
            @Schema(description = "The project id.") @NotNull UUID projectId,
            @Schema(description = "The project's name.", example = "Starfall") @NotNull String projectName,
            @Schema(description = "The person's role.", allowableValues = {"VIEWER", "COMMENTER", "EDITOR", "ADMIN",
                    "OWNER"})
            @NotNull String role,
            @Schema(description = "The last day of access, inclusive; the membership ends once the day is over "
                    + "(UTC). Absent without an end.", example = "2026-12-31", nullable = true)
            @Nullable LocalDate accessUntil,
            @Schema(description = "Whether the person is the only owner of a personal project; removing them hands "
                    + "the project to the administrator who does it. Always false for a project of an organization, "
                    + "which its organization's owners keep.") boolean onlyOwner) {
    }

    /**
     * Adds a person: an invited account, optionally a project membership, and an invitation link.
     *
     * @param displayName   the name other people see
     * @param username      the login name, or {@code null} to derive one from the display name
     * @param email         the email address, or {@code null} for none
     * @param administrator whether the person administers the server, or {@code null} for no
     * @param project       the project the person joins, or {@code null}
     * @param organization  the organization, and optionally the team, the person joins, or {@code null}
     * @param sendEmail     whether to email the invitation too, or {@code null} for no
     * @param language      the language of the email, a BCP 47 tag, or {@code null} for English
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AddPerson", description = "Adds a person: an invited account, optionally a project membership "
            + "and an organization or team membership, and an invitation link to pass on. Nobody chooses the person's "
            + "password but the person.")
    public record AddPerson(
            @Schema(description = "The name other people see.", example = "Aiko",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String displayName,
            @Schema(description = "The login name: 3 to 32 lower-case letters, digits, '.', '_' and '-'. Absent: "
                    + "derived from the display name.", example = "aiko", nullable = true) @Nullable String username,
            @Schema(description = "The email address; absent for none.", example = "aiko@example.com",
                    nullable = true) @Nullable String email,
            @Schema(description = "Whether the person administers the server; false if absent.", nullable = true)
            @Nullable Boolean administrator,
            @Schema(description = "The project the person joins; absent for none yet.", nullable = true)
            @Nullable Destination project,
            @Schema(description = "The organization, and optionally the team, the person joins; absent for none.",
                    nullable = true) @Nullable OrganizationDestination organization,
            @Schema(description = "Whether to email the invitation as well; false if absent.", nullable = true)
            @Nullable Boolean sendEmail,
            @Schema(description = "The language of the email: en, de or ja; absent: en.", example = "en",
                    nullable = true) @Nullable String language) {

        /**
         * Returns a description without the email address.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "AddPerson[" + this.username + "]";
        }
    }

    /**
     * Where a new person starts: a project, a role in it and an optional last day.
     *
     * @param projectId   the project
     * @param role        the role
     * @param accessUntil the last day of access, inclusive, or {@code null} without an end
     * @param suggestion  what the person is suggested to do there, or {@code null} for nothing
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PersonDestination", description = "The project a new person joins.")
    public record Destination(
            @Schema(description = "The project id.", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable UUID projectId,
            @Schema(description = "The role.", allowableValues = {"VIEWER", "COMMENTER", "EDITOR", "ADMIN", "OWNER"},
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String role,
            @Schema(description = "The last day of access, inclusive, today or later; not for an owner. Absent "
                    + "without an end.", example = "2026-12-31", nullable = true) @Nullable LocalDate accessUntil,
            @Schema(description = "What the administrator suggests the person will do in the project, such as "
                    + "translating into Japanese. Onboarding offers it to the person, who chooses; it is never a "
                    + "permission. Absent or null for nothing.", nullable = true)
            @Nullable ProfileViews.Suggestion suggestion) {

        /**
         * Creates a destination without a suggestion.
         *
         * @param projectId   the project
         * @param role        the role
         * @param accessUntil the last day of access, inclusive, or {@code null} without an end
         */
        public Destination(@Nullable final UUID projectId,
                           @Nullable final String role,
                           @Nullable final LocalDate accessUntil) {
            this(projectId, role, accessUntil, null);
        }
    }

    /**
     * The organization a new person joins: a role in it and optionally a team.
     *
     * <p>A team makes the person a member of its organization too; {@code OWNER} makes them an owner as well.
     *
     * @param slug   the organization's short name
     * @param role   the role in the organization, or {@code null} for {@code MEMBER}
     * @param teamId the team the person joins, or {@code null} for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PersonOrganization", description = "The organization a new person joins, and optionally one of "
            + "its teams. A team gives the person the team's roles on the organization's projects.")
    public record OrganizationDestination(
            @Schema(description = "The organization's short name.", example = "starfall-studio",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String slug,
            @Schema(description = "The role in the organization; MEMBER if absent.", allowableValues = {"MEMBER",
                "OWNER"}, nullable = true) @Nullable String role,
            @Schema(description = "The team the person joins; absent for none.", nullable = true)
            @Nullable UUID teamId) {
    }

    /**
     * A link created for a person, and whether it was emailed.
     *
     * @param person       the person after the change
     * @param link         the link, shown only this once
     * @param emailedTo    the address the link was emailed to, or {@code null} if it was not
     * @param emailProblem why the link was not emailed although that was asked for, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PersonLink", description = "A one-time link created for a person; shown only this once.")
    public record PersonLink(
            @Schema(description = "The person after the change.") @NotNull Person person,
            @Schema(description = "The link to pass on.") @NotNull AccountViews.Link link,
            @Schema(description = "The address the link was emailed to; absent if it was not.", nullable = true)
            @Nullable String emailedTo,
            @Schema(description = "Why the link was not emailed although that was asked for; the link works all the "
                    + "same and can be passed on by hand.", nullable = true) @Nullable String emailProblem) {

        /**
         * Returns a description without the link.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "PersonLink[" + this.person.username() + "]";
        }
    }

    /**
     * Creates a link for a person.
     *
     * @param purpose   {@code INVITE} for an invited person, {@code RESET} for an active one
     * @param sendEmail whether to email it too, or {@code null} for no
     * @param language  the language of the email, or {@code null} for English
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CreatePersonLink", description = "Creates a one-time link for a person, and emails it if asked.")
    public record CreateLink(
            @Schema(description = "INVITE for an invited person (a new invitation), RESET for an active one.",
                    allowableValues = {"INVITE", "RESET"}, requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String purpose,
            @Schema(description = "Whether to email it as well; false if absent.", nullable = true)
            @Nullable Boolean sendEmail,
            @Schema(description = "The language of the email: en, de or ja; absent: en.", example = "en",
                    nullable = true) @Nullable String language) {
    }

    /**
     * What removing a person from the server did.
     *
     * @param person        the person after the removal
     * @param projectsLeft  the names of the projects the person was removed from
     * @param handedOver    the names of the projects and organizations the person owned alone, which the
     *                      administrator now owns
     * @param endedSessions how many sessions ended
     * @param revokedTokens how many API tokens were revoked
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Removal", description = "What removing a person from the server did.")
    public record Removal(
            @Schema(description = "The person after the removal: disabled.") @NotNull Person person,
            @Schema(description = "The projects the person was removed from.") @NotNull List<String> projectsLeft,
            @Schema(description = "The personal projects and the organizations the person owned alone; the "
                    + "administrator who removed them owns them now. A project of an organization needs no hand-over: "
                    + "the organization's owners keep it.") @NotNull List<String> handedOver,
            @Schema(description = "How many sessions ended.") int endedSessions,
            @Schema(description = "How many API tokens were revoked.") int revokedTokens) {
    }

    /**
     * Sets the last day of a project membership.
     *
     * @param until the last day, inclusive, or {@code null} for no end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ChangeAccessEnd", description = "Sets the last day of a project membership.")
    public record AccessChange(
            @Schema(description = "The last day of access, inclusive, today or later; absent or null removes the "
                    + "end.", example = "2026-12-31", nullable = true) @Nullable LocalDate until) {
    }

    /**
     * The last day of a project membership.
     *
     * @param projectId   the project
     * @param username    the member's login name
     * @param accessUntil the last day, inclusive, or {@code null} without an end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "MemberAccess", description = "The last day of a project membership.")
    public record MemberAccess(
            @Schema(description = "The project id.") @NotNull UUID projectId,
            @Schema(description = "The member's login name.", example = "aiko") @NotNull String username,
            @Schema(description = "The last day of access, inclusive; absent without an end.",
                    example = "2026-12-31", nullable = true) @Nullable LocalDate accessUntil) {
    }

    /**
     * A project membership that ends soon, for the people who should know.
     *
     * @param projectId   the project
     * @param projectName the project's name
     * @param person      the member
     * @param accessUntil the last day, inclusive
     * @param self        whether the member is the person asking
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AccessEnding", description = "A project membership that ends within the next days.")
    public record AccessEnding(
            @Schema(description = "The project id.") @NotNull UUID projectId,
            @Schema(description = "The project's name.", example = "Starfall") @NotNull String projectName,
            @Schema(description = "The member.") @NotNull AccountViews.UserReference person,
            @Schema(description = "The last day of access, inclusive.", example = "2026-12-31")
            @NotNull LocalDate accessUntil,
            @Schema(description = "Whether the member is the person asking.") boolean self) {
    }
}
