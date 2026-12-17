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

/**
 * The kinds of security log entries, grouped by the question an administrator brings to the log.
 *
 * @remarks
 * A server test reads this file and fails when a kind the server knows is in no group, so a new kind cannot slip into
 * the log without a place in its filter.
 *
 * @packageDocumentation
 */

/** The groups the log can be limited to, in the order the filter offers them. */
export const KIND_GROUPS = ["signIn", "account", "access", "server"] as const;

/** One group of kinds. */
export type KindGroup = (typeof KIND_GROUPS)[number];

/** The kinds of each group. */
export const KINDS_BY_GROUP: Readonly<Record<KindGroup, readonly string[]>> = {
  signIn: [
    "SIGN_IN_SUCCEEDED",
    "SIGN_IN_FAILED",
    "SIGN_IN_THROTTLED",
    "SIGN_IN_SECOND_STEP",
    "SIGNED_OUT",
    "SESSIONS_ENDED",
    "OWN_SESSIONS_ENDED",
  ],
  account: [
    "SETUP_COMPLETED",
    "ACCOUNT_CREATED",
    "ACCOUNT_RENAMED",
    "ACCOUNT_DISABLED",
    "ACCOUNT_ENABLED",
    "ACCOUNT_REMOVED",
    "ACCOUNT_DELETED",
    "EMAIL_CHANGED",
    "PASSWORD_CHANGED",
    "PASSWORD_SET_BY_LINK",
    "PASSWORD_RESET_REQUESTED",
    "LINK_CREATED",
    "LINK_CANCELED",
    "LINK_REDEEMED",
    "LINK_REFUSED",
    "LINK_EMAILED",
    "TOKEN_CREATED",
    "TOKEN_REVOKED",
    "SECOND_FACTOR_ADDED",
    "SECOND_FACTOR_REMOVED",
    "IDENTITY_LINKED",
    "IDENTITY_UNLINKED",
  ],
  access: [
    "ADMINISTRATOR_GRANTED",
    "ADMINISTRATOR_REVOKED",
    "LAST_ADMINISTRATOR_PROTECTED",
    "PROJECT_ROLE_CHANGED",
    "PROJECT_MEMBER_REMOVED",
    "PROJECT_ACCESS_END_CHANGED",
    "PROJECT_ACCESS_ENDED",
    "PROJECT_MOVED",
    "ORGANIZATION_MEMBERSHIP_CHANGED",
    "ORGANIZATION_CHANGED",
    "TEAM_PROJECT_ROLE_CHANGED",
    "FOLDER_ACCESS_CHANGED",
    "PATH_LIMITS_CHANGED",
    "AGENT_CONNECTED",
    "AGENT_CHANGED",
    "AGENT_REVOKED",
    "AGENT_KEY_ISSUED",
    "AGENT_KEY_REVOKED",
    "AGENTS_SWITCHED",
    "AGENT_TOKEN_REFUSED",
    "AGENT_REGISTRATION_REFUSED",
    "AGENT_SIGN_IN_ENDED",
    "PROJECT_PERMISSIONS_CHANGED",
    "AGENT_POLICY_CHANGED",
  ],
  server: [
    "SETTINGS_CHANGED",
    "HOST_RECOVERY",
    "PROVIDER_CHANGED",
    "LEGAL_DOCUMENT_CHANGED",
    "LEGAL_PUBLISHED",
    "LEGAL_ACCEPTED",
  ],
};

/**
 * Names the group of a kind.
 *
 * @param kind - the kind, such as `SIGN_IN_FAILED`
 * @returns its group, or `null` for a kind this interface does not know yet
 */
export function groupOf(kind: string): KindGroup | null {
  return KIND_GROUPS.find((group) => KINDS_BY_GROUP[group].includes(kind)) ?? null;
}
