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

package de.splatgames.parison.server.identity.securitylog.service;

/**
 * What a security log entry records.
 *
 * <p>The names are stored and sent by the API; they never change, and a constant is never removed, so old entries
 * stay readable. New kinds are added at the end of their group. Each constant says who the entry's actor and subject
 * are and which details it carries; details are short texts and never a secret.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SecurityEvents
 */
public enum SecurityEventKind {

    /**
     * The first administrator was created. Actor and subject: the new administrator.
     */
    SETUP_COMPLETED,

    /**
     * Somebody signed in. Actor and subject: the account. Details: {@code method} ({@code password}, and later
     * {@code passkey} or {@code provider}).
     */
    SIGN_IN_SUCCEEDED,

    /**
     * A sign-in was refused because a credential was wrong or the account cannot sign in. Subject: the account if
     * the given username names one, otherwise none (the typed text is not kept, since people type passwords into the
     * username field). Details: {@code method}.
     */
    SIGN_IN_FAILED,

    /**
     * A sign-in was refused without being checked, because too many failed recently. Subject: the account if the
     * username names one. Details: {@code method}, {@code retryAfterSeconds}.
     */
    SIGN_IN_THROTTLED,

    /**
     * Somebody signed out. Actor and subject: the account.
     */
    SIGNED_OUT,

    /**
     * Somebody changed their own password. Actor and subject: the account. Details: {@code endedSessions},
     * {@code revokedTokens}.
     */
    PASSWORD_CHANGED,

    /**
     * A password was chosen through a one-time link: an invitation completed, a reset or a recovery. Actor and
     * subject: the account. Details: {@code purpose}, {@code endedSessions}, {@code revokedTokens}.
     */
    PASSWORD_SET_BY_LINK,

    /**
     * An administrator created an account. Actor: the administrator. Subject: the new account. Details:
     * {@code state}, {@code administrator}.
     */
    ACCOUNT_CREATED,

    /**
     * An administrator changed an account's display name. Actor: the administrator. Subject: the account.
     */
    ACCOUNT_RENAMED,

    /**
     * An account was disabled. Actor: the administrator. Subject: the account. Details: {@code endedSessions}.
     */
    ACCOUNT_DISABLED,

    /**
     * A disabled account was enabled. Actor: the administrator. Subject: the account. Details: {@code state}, the
     * state it returned to.
     */
    ACCOUNT_ENABLED,

    /**
     * Server administration was granted. Actor: the administrator, or none on the host. Subject: the account.
     */
    ADMINISTRATOR_GRANTED,

    /**
     * Server administration was revoked. Actor: the administrator. Subject: the account.
     */
    ADMINISTRATOR_REVOKED,

    /**
     * A change was refused because it would have left the server without an active administrator. Actor: who tried.
     * Subject: the last administrator. Details: {@code change} ({@code disable}, {@code revoke} or {@code delete}).
     */
    LAST_ADMINISTRATOR_PROTECTED,

    /**
     * Every session of an account was ended by somebody else. Actor: the administrator, or none on the host.
     * Subject: the account. Details: {@code endedSessions}.
     */
    SESSIONS_ENDED,

    /**
     * A one-time link was created. Actor: its creator, or none on the host. Subject: the account it leads into.
     * Details: {@code purpose}, {@code expiresAt}.
     */
    LINK_CREATED,

    /**
     * A one-time link was canceled before it was used, by hand or by a newer link of the same purpose. Actor: who
     * canceled it, or none. Subject: its account. Details: {@code purpose}, {@code reason}.
     */
    LINK_CANCELED,

    /**
     * A one-time link was used. Actor and subject: its account. Details: {@code purpose}.
     */
    LINK_REDEEMED,

    /**
     * A one-time link that exists was refused: expired, used, canceled, or its account disabled. Subject: its
     * account. Details: {@code purpose}, {@code reason}.
     */
    LINK_REFUSED,

    /**
     * Somebody created a personal API token. Actor and subject: the account. Details: {@code token}, its name.
     */
    TOKEN_CREATED,

    /**
     * A personal API token was revoked. Actor: who revoked it. Subject: its account. Details: {@code token}, its name,
     * or {@code count} when several went at once.
     */
    TOKEN_REVOKED,

    /**
     * Somebody's role in a project was set: added as a member or changed. Actor: who set it. Subject: the member.
     * Details: {@code project}, {@code role}, and {@code previousRole} for a change.
     */
    PROJECT_ROLE_CHANGED,

    /**
     * Somebody left or was removed from a project. Actor: who removed them. Subject: the former member. Details:
     * {@code project}, {@code role}.
     */
    PROJECT_MEMBER_REMOVED,

    /**
     * A server setting was changed. Actor: the administrator, or none on the host. Details: {@code setting} and,
     * for a setting that is no secret, {@code value}.
     */
    SETTINGS_CHANGED,

    /**
     * A recovery command ran on the host, outside the interface. Subject: the account it concerned, if any. Details:
     * {@code command}.
     */
    HOST_RECOVERY,

    /**
     * Somebody added a second factor (an authenticator app or a passkey). Actor and subject: the account. Details:
     * {@code factor}.
     */
    SECOND_FACTOR_ADDED,

    /**
     * A second factor was removed. Actor: who removed it. Subject: its account. Details: {@code factor}.
     */
    SECOND_FACTOR_REMOVED,

    /**
     * A provider identity was connected to an account. Actor and subject: the account. Details: {@code provider}.
     */
    IDENTITY_LINKED,

    /**
     * A provider identity was disconnected from an account. Actor: who disconnected it. Subject: the account.
     * Details: {@code provider}.
     */
    IDENTITY_UNLINKED,

    /**
     * A sign-in provider was added, changed or removed. Actor: the administrator. Details: {@code provider},
     * {@code change}.
     */
    PROVIDER_CHANGED,

    /**
     * Somebody's membership or role in an organization or team changed. Actor: who changed it. Subject: the member.
     * Details: {@code organization}, {@code team}, {@code role}, {@code change}.
     */
    ORGANIZATION_MEMBERSHIP_CHANGED,

    /**
     * Somebody was removed from the server in one step: the account disabled, its administration revoked, its
     * sessions ended, its tokens revoked and its project memberships removed. Actor: the administrator. Subject: the
     * account. Details: {@code projects}, {@code handedOver} (projects the actor now owns because the account owned
     * them alone), {@code endedSessions}, {@code revokedTokens}.
     */
    ACCOUNT_REMOVED,

    /**
     * An account was deleted; its name on past changes reads "a former member" from then on. Actor: the
     * administrator. Subject: the deleted account. Details: {@code state} (the state it had), {@code handedOver}.
     */
    ACCOUNT_DELETED,

    /**
     * The email address of an account was set, changed or removed. Actor: who changed it. Subject: the account.
     * Details: {@code change} ({@code set} or {@code removed}); the address itself is not logged.
     */
    EMAIL_CHANGED,

    /**
     * An email with a one-time link was handed to the email server. Actor: who asked for it, or none. Subject: the
     * account it leads into. Details: {@code purpose}.
     */
    LINK_EMAILED,

    /**
     * Somebody asked for a reset link on the sign-in page, and one was emailed. Subject: the account. Details:
     * {@code address}, the network address it was asked from.
     */
    PASSWORD_RESET_REQUESTED,

    /**
     * Somebody ended sessions of their own account: one other session, or all others. Actor and subject: the
     * account. Details: {@code endedSessions}.
     */
    OWN_SESSIONS_ENDED,

    /**
     * The last day of a project membership was set, changed or removed. Actor: who changed it. Subject: the member.
     * Details: {@code project}, {@code accessUntil} ({@code none} for no end).
     */
    PROJECT_ACCESS_END_CHANGED,

    /**
     * A project membership ended because its last day was over. Subject: the former member. Details:
     * {@code project}, {@code role}, {@code accessUntil}.
     */
    PROJECT_ACCESS_ENDED,

    /**
     * An organization or one of its teams was created, renamed or deleted, or a provider group was mapped to a team or
     * unmapped. Actor: who changed it. Details: {@code organization}, {@code team} for a team, {@code change}
     * ({@code created}, {@code renamed}, {@code deleted}, {@code groupMapped}, {@code groupUnmapped}), and
     * {@code provider} and {@code group} for a mapping.
     */
    ORGANIZATION_CHANGED,

    /**
     * A team's role in a project was set or removed. Actor: who changed it. Details: {@code project}, {@code team},
     * {@code role} (absent when removed) and {@code previousRole} for a change or a removal.
     */
    TEAM_PROJECT_ROLE_CHANGED,

    /**
     * A project was given to an organization or back to the people who own it. Actor: who moved it. Details:
     * {@code project}, {@code organization} (absent for the people who own it) and {@code previousOrganization}.
     */
    PROJECT_MOVED,

    /**
     * The password of a sign-in was right and the second step was asked: a code, a passkey or a recovery code, or
     * setting up a second factor the server requires. The sign-in counts as succeeded only once that step is done,
     * so this entry without a following {@code SIGN_IN_SUCCEEDED} is a hint that someone else knows the password.
     * Subject: the account. Details: {@code step} ({@code SECOND_FACTOR} or {@code SET_UP_SECOND_FACTOR}).
     */
    SIGN_IN_SECOND_STEP,

    /**
     * Who sees or changes a folder of a project changed: its access was set, or a folder with access rules was
     * deleted or brought back. Actor: who changed it. Details: {@code project}, {@code folder} (its place, folder
     * names joined by {@code /}), {@code change} ({@code set}, {@code deleted}, {@code restored}), and for
     * {@code set} {@code view} and {@code edit} ({@code open} or {@code restricted}), with {@code viewTeams},
     * {@code viewPeople}, {@code editTeams} and {@code editPeople} naming who is admitted.
     */
    FOLDER_ACCESS_CHANGED,

    /**
     * A project lifted the depth and length limits on exported paths, or made them apply again. Actor: who changed
     * it. Details: {@code project}, {@code lifted} ({@code true} or {@code false}).
     */
    PATH_LIMITS_CHANGED,

    /**
     * A person connected an agent. Actor: the person. Details: {@code connection}, {@code client} (the client id),
     * {@code clientName} (as the client claimed it), {@code redirectHost}, {@code name}, {@code mode}.
     */
    AGENT_CONNECTED,

    /**
     * A person changed one of their agents: its name, appearance, mode or grant. Actor: the person. Details:
     * {@code connection} and what changed.
     */
    AGENT_CHANGED,

    /**
     * An agent connection was revoked or expired. Actor: who revoked it, absent for an expiry. Details:
     * {@code connection}, {@code reason} ({@code revoked} or {@code expired}), {@code undone} and
     * {@code rejectedSuggestions} when those follow-ups were asked for.
     */
    AGENT_REVOKED,

    /**
     * A connection key was issued. Actor: the connection's person. Details: {@code connection}, {@code key},
     * {@code expires}; never the secret.
     */
    AGENT_KEY_ISSUED,

    /**
     * A connection key was revoked. Actor: who revoked it. Details: {@code connection}, {@code key}.
     */
    AGENT_KEY_REVOKED,

    /**
     * Agents, or connection keys, were switched on or off: for the installation by an administrator, or for a project
     * by its owner. Actor: who switched them. Details: {@code what} ({@code agents} or {@code keys}), {@code on}
     * ({@code true} or {@code false}), and {@code project} for a project.
     */
    AGENTS_SWITCHED,

    /**
     * The agents' endpoint refused a credential: unknown, expired, revoked, for another server, or of a connection that
     * cannot act. Recorded at most once per address in a window. No actor. Details: {@code reason},
     * {@code suppressed} (refusals from the address since the last entry that were not recorded); never the
     * credential.
     */
    AGENT_TOKEN_REFUSED,

    /**
     * A client's registration as an agent client was refused: by a rule or for too many registrations from one
     * address. Recorded at most once per address and reason in a window. No actor. Details: {@code reason},
     * {@code error}, {@code suppressed}.
     */
    AGENT_REGISTRATION_REFUSED,

    /**
     * An agent's whole sign-in was ended because a refresh token it had already replaced came back, which means it
     * was copied. Subject: the person. Details: {@code client}, {@code connection}.
     */
    AGENT_SIGN_IN_ENDED,

    /**
     * How far a member or a team may go in a module of a project changed: a module rule or a scope rule was set or
     * removed. Actor: who changed it. Details: {@code project}, {@code way} ({@code DIRECT} or {@code TEAM}),
     * {@code member} (the member's username) or {@code team}, {@code module}, and either {@code access}
     * ({@code NONE}, {@code READ} or {@code CHANGE}) or {@code scope} with {@code values} (joined by commas, absent
     * when the rule was removed).
     */
    PROJECT_PERMISSIONS_CHANGED,

    /**
     * A project's owners changed what agents may do in it. Actor: who changed it. Details: {@code project},
     * {@code loosestMode}, {@code actions} (joined by commas), {@code acceptByOther} and {@code newWriteTools}.
     */
    AGENT_POLICY_CHANGED,

    /**
     * An administrator created, changed or deleted one of the operator's legal documents (saving a draft's texts is
     * not recorded). Actor: the administrator. Details: {@code document} (the slug), {@code change} ({@code CREATED},
     * {@code CHANGED}, {@code DELETED} or {@code DRAFT_DELETED}), {@code needsAgreement}, and for a deleted draft its
     * {@code label}.
     */
    LEGAL_DOCUMENT_CHANGED,

    /**
     * An administrator published a version of a legal document or made one current. Actor: the administrator.
     * Details: {@code document}, {@code label}, {@code reagree} (whether everyone must agree again) and
     * {@code current} (whether it became the current version).
     */
    LEGAL_PUBLISHED,

    /**
     * Somebody agreed to a version of a legal document. Actor and subject: the person. Details: {@code document},
     * {@code label} and {@code language}.
     */
    LEGAL_ACCEPTED
}
