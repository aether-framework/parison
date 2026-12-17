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
 * The shapes of the requests and answers of the Parison REST API, as the server's OpenAPI document describes them.
 *
 * @remarks
 * Timestamps are ISO 8601 strings in UTC. Every `version` is the optimistic-locking counter of the resource: a change
 * sends the version the client read and fails with `409` if someone changed the resource in between.
 *
 * @packageDocumentation
 */

/**
 * The role of a user in a project, from least to most rights.
 */
export type Role = "VIEWER" | "COMMENTER" | "EDITOR" | "ADMIN" | "OWNER";

/**
 * Every role, from least to most rights.
 */
export const ROLES: readonly Role[] = ["VIEWER", "COMMENTER", "EDITOR", "ADMIN", "OWNER"];

/**
 * Tells whether a role has at least the rights of another.
 *
 * @param role - the role the user has
 * @param needed - the least role an action needs
 * @returns `true` if `role` is `needed` or above it
 */
export function hasRole(role: Role, needed: Role): boolean {
  return ROLES.indexOf(role) >= ROLES.indexOf(needed);
}

/**
 * Tells whether a role only reads documents, so the person is offered no editing and no activities: a viewer, and a
 * commenter, who also comments.
 *
 * @param role - the role the user has
 * @returns `true` below `EDITOR`
 */
export function readsOnly(role: Role): boolean {
  return !hasRole(role, "EDITOR");
}

/**
 * Describes the running server: `GET /api/v1/system`.
 */
export interface SystemInfo {
  /** The product name, always `Parison`. */
  name: string;
  /** The server version, for example `0.1.0`. */
  version: string;
  /**
   * A random id of this run of the server, new at every start; a tab that sees it change knows the server restarted,
   * which alone is no reason to reload: only a changed `version` or `modulesHash` is.
   */
  bootId: string;
  /**
   * A fingerprint of the active modules: their ids, versions and jar hashes. It stays the same when the server
   * restarts with the same modules and changes when one is added, removed, upgraded or rebuilt. Compare it, with
   * `version`, to tell an update from a plain restart; see `compareSystem`.
   */
  modulesHash: string;
  /** How long the server keeps the content history. */
  history: SystemHistory;
}

/**
 * How long the server keeps the content history, as its administrator set it; part of {@link SystemInfo}.
 */
export interface SystemHistory {
  /** Changes older than this many days are removed; whole days, rounded down. */
  retentionDays: number;
  /** Of each property of a document, at most this many changes are kept, the newest. */
  maxEntriesPerPath: number;
}

/**
 * Whether the server still waits for its first administrator: `GET /api/v1/setup`.
 */
export interface SetupStatus {
  /** `true` while no account exists. */
  required: boolean;
}

/**
 * An account of the server.
 */
export interface User {
  /** The login name. */
  username: string;
  /** The name other users see. */
  displayName: string;
  /** Whether the user administers the server. */
  administrator: boolean;
  /** Whether the account is disabled; the same as `state` being `DISABLED`. */
  disabled: boolean;
  /**
   * Where the account stands: `INVITED` waits for its person to accept the invitation, `ACTIVE` is in use,
   * `DISABLED` is switched off with its memberships kept.
   */
  state: "INVITED" | "ACTIVE" | "DISABLED";
  /** When the account was created. */
  createdAt: string;
  /** When the person last signed in, or `null` if never. */
  lastSignInAt: string | null;
  /** The version to send with a change. */
  version: number;
  /** The address emails to the person go to, in lower case; `null` or absent if none is known. */
  email?: string | null;
}

/**
 * The fields of a new account, used by the first-run setup.
 */
export interface NewUser {
  /** The login name. */
  username: string;
  /** The name other users see. */
  displayName: string;
  /** The password. */
  password: string;
  /**
   * The address people open the server at, such as `https://parison.example.com`; invitation links and passkeys
   * depend on it. Absent to set it later.
   */
  publicUrl?: string;
}

/**
 * The answer of the first-run setup.
 */
export interface SetupResult {
  /** The first administrator. */
  user: User;
  /** The command that prints a one-time reset link on the server's host when nobody can sign in any more. */
  recoveryCommand: string;
}

/**
 * A project as the asking user sees it.
 */
export interface Project {
  /** The project id. */
  id: string;
  /** The name users see. */
  name: string;
  /** A short description of the project, `null` when there is none. */
  description: string | null;
  /**
   * The effective role of the asking user: the highest of their own membership, the roles of their teams, and `OWNER`
   * for owners of the project's organization; server administrators act as `OWNER`.
   */
  role: Role;
  /** The organization the project belongs to; `null` when it belongs to the people who own it. */
  organization: OrganizationReference | null;
  /** When the project was created. */
  createdAt: string;
  /** When the project itself (name, modules) was last changed; document changes do not count. */
  updatedAt: string;
  /** Who made that change; `null` when it is not known. */
  updatedBy: UserReference | null;
  /** The version to send with a change. */
  version: number;
  /** The ids of the modules the project uses, in the order they were enabled. */
  modules: string[];
}

/**
 * A module that goes on, or went on, when a person turns a module on.
 */
export interface ModuleStep {
  /** The module id. */
  readonly module: string;
  /** The module that needs this one and brings it along; absent for the module the person turns on. */
  readonly neededBy?: string;
  /**
   * What {@link ModuleStep.neededBy} uses this module for, a phrase that completes "Characters builds on World ...",
   * such as "for its calendar and clock"; absent if that module declared none.
   */
  readonly reason?: LocalizedText;
}

/**
 * A document that turning a module on creates, before it is created: the one document of a type a project holds once.
 */
export interface PlannedDocument {
  /** The id of the module the document belongs to. */
  readonly module: string;
  /** The document type name. */
  readonly type: string;
  /** The name it gets, free in its folder. */
  readonly name: string;
  /** The folder it goes into; `null` for the top of the project. */
  readonly folder: string | null;
}

/**
 * What turning a module on would do, shown before the person agrees.
 *
 * @remarks
 * Turning the module on with the same folder, while the project does not change in between, does exactly this.
 */
export interface ModulePlan {
  /** The module the person turns on. */
  readonly module: string;
  /** The modules that go on, each after those it needs, the module itself last; empty if the project uses it already. */
  readonly modules: readonly ModuleStep[];
  /** The documents that are created, in the order of the modules. */
  readonly documents: readonly PlannedDocument[];
}

/**
 * A document turning a module on created.
 */
export interface CreatedDocument extends PlannedDocument {
  /** The document id. */
  readonly id: string;
}

/**
 * What turning a module on did, to tell the person afterwards.
 */
export interface ModulesEnabled {
  /** The module the person turned on. */
  readonly module: string;
  /** The modules turned on, in order, the module itself last; empty if it was on already. */
  readonly modules: readonly ModuleStep[];
  /** The documents created, in the order of the modules. */
  readonly documents: readonly CreatedDocument[];
}

/**
 * An organization, by its short name and its name.
 */
export interface OrganizationReference {
  /** The short name in addresses; it never changes. */
  slug: string;
  /** The name people see. */
  name: string;
}

/**
 * A team, by its id and its name.
 */
export interface TeamReference {
  /** The team id. */
  id: string;
  /** The name people see. */
  name: string;
}

/**
 * Where a person's role in a project comes from: their own membership, a team's role, or owning the project's
 * organization.
 */
export type AccessSource = "DIRECT" | "TEAM" | "ORGANIZATION";

/**
 * One way a person reaches a project.
 */
export interface ProjectAccess {
  /** The kind of way. */
  source: AccessSource;
  /** The role this way gives. */
  role: Role;
  /** The team, for `TEAM`; `null` otherwise. */
  team: TeamReference | null;
  /** The team's organization for `TEAM`, the project's for `ORGANIZATION`; `null` for `DIRECT`. */
  organization: OrganizationReference | null;
}

/**
 * A person who works on a project: a member, a member of a team with a role in it, or an owner of its organization.
 */
export interface ProjectMember {
  /** The login name. */
  username: string;
  /** The name other users see. */
  displayName: string;
  /** The effective role in the project: the highest of every way in {@link ProjectMember.access}. */
  role: Role;
  /** The role of the person's own membership, which the members endpoints change; `null` when they have none. */
  directRole: Role | null;
  /** Every way the person reaches the project, highest role first; never empty. */
  access: ProjectAccess[];
  /**
   * What the person who added the member suggested they would do: activities as `<module id>:<activity id>` and a
   * language. A suggestion only; the member chooses. `null` or absent when nothing was suggested.
   */
  suggestion?: { activities: string[]; language: string | null } | null;
  /**
   * The last day of the member's own membership, inclusive, `YYYY-MM-DD`; the membership ends once that day is over
   * (UTC). `null` or absent without an end.
   */
  endsAt?: string | null;
}

/**
 * A short text a module wrote, with its translations.
 *
 * @remarks
 * Show the entry of {@link LocalizedText.translations} for the user's interface language and fall back to
 * {@link LocalizedText.text}. A tag that has no entry of its own tries the tag with its last subtags removed first, so
 * `de-AT` finds `de`. {@link pickLocalized} implements exactly this rule.
 */
export interface LocalizedText {
  /** The text in the module's own language, shown when no translation fits. */
  text: string;
  /** The text in other languages by BCP 47 language tag. */
  translations: Record<string, string>;
}

/**
 * Chooses the text that fits a language.
 *
 * @remarks
 * Tries the tag as given, ignoring case, then the tag with its last subtag removed, and so on down to the language, so
 * `zh-Hant-TW` finds `zh-Hant` and then `zh`. The same rule as the server's Java API uses.
 *
 * @param text - The text with its translations.
 * @param languageTag - The BCP 47 tag of the user's interface language, for example `de`.
 * @returns The translation that fits best, or {@link LocalizedText.text}.
 */
export function pickLocalized(text: LocalizedText, languageTag: string): string {
  const lowered = new Map(Object.entries(text.translations).map(([tag, value]) => [tag.toLowerCase(), value]));
  let candidate = languageTag.toLowerCase();
  while (candidate !== "") {
    const found = lowered.get(candidate);
    if (found !== undefined) {
      return found;
    }
    const cut = candidate.lastIndexOf("-");
    candidate = cut < 0 ? "" : candidate.slice(0, cut);
  }
  return text.text;
}

/**
 * How people see one export format of a document type.
 */
export interface FormatInfo {
  /** The name of the format, the key export settings use, for example `csv`. */
  name: string;
  /** The name people choose the format by, for example `CSV (one table)`. */
  displayName: LocalizedText;
  /** A one-line description of what the format is for; `null` when there is none. */
  description: LocalizedText | null;
  /**
   * The extension of the one file the format writes, with its dot, for example `.md`; absent when the format writes a
   * folder or several files, or declares nothing.
   */
  extension?: string | null;
}

/**
 * An export format another module contributes to a document type.
 */
export interface ContributedFormatInfo extends FormatInfo {
  /** The id of the module that contributes it; a project offers the format while it uses this module. */
  contributor: string;
}

/**
 * A document type of a module.
 */
export interface DocumentTypeInfo {
  /** The name within the module, for example `table`. */
  name: string;
  /** The current data version of stored documents. */
  dataVersion: number;
  /** The names of the export formats, the default first. */
  formats: string[];
  /** The name people know the type by, for example `Translation table`; absent when the module declares none. */
  displayName?: LocalizedText;
  /** A one-line description of what the type holds; absent when the module declares none. */
  description?: LocalizedText;
  /**
   * The human name and description of each export format, in the order of {@link DocumentTypeInfo.formats}.
   *
   * @remarks
   * Absent unless a format of the type declares a description or a translation; show the format names then.
   */
  formatDetails?: FormatInfo[];
  /**
   * The kinds of open work in documents of the type, in the module's order; absent when the type has no work.
   *
   * @remarks
   * {@link DocumentSummary.work} counts them per document. A type that reports progress but names no queue gets the
   * generic queues `missing`, `in-progress`, `attention` and `problem`, counted from its progress breakdowns.
   */
  queues?: WorkQueueInfo[];
  /** The formats other installed modules contribute to the type, in load order; absent when there are none. */
  contributedFormats?: ContributedFormatInfo[];
  /**
   * The Lucide name of the type's own icon, shown for its documents in place of the module's, for example `grid-3x3`;
   * absent when the type shows its module's icon.
   */
  icon?: string;
  /**
   * Whether a project holds at most one document of the type, such as a project's one world; absent when it may hold
   * any number.
   *
   * @remarks
   * The server creates that document itself when the project's documents are listed, and refuses a second with the
   * problem `urn:parison:problem:one-per-project`, also while the first is in the trash. Offer to open the existing
   * document instead of creating one.
   */
  onePerProject?: boolean;
  /**
   * Whether other modules make documents of the type for themselves and name them after themselves, such as the table
   * of a module's texts; absent when only people name them. `documentTitle` shows such a document by its module's name
   * in the person's language.
   */
  namedAfterModules?: boolean;
}

/**
 * A thing people do in a project with a module, named in their words, such as `Paint maps`.
 *
 * @remarks
 * The shell asks a person which activities they do and sets the project up from the answer, the same way for every
 * module. Answers are stored as `<module>:<id>`, for example `acme.tilemap:paint-maps`.
 */
export interface ActivityInfo {
  /** The id of the activity, unique in the module. */
  id: string;
  /** The name a person chooses the activity by. */
  displayName: LocalizedText;
  /** One line that tells a person whether the activity is theirs; absent when the activity has none. */
  description?: LocalizedText;
  /** The names of the document types the activity opens first, in the module's order; never empty. */
  areas: string[];
  /** Whether a person does the activity in one language at a time. */
  perLanguage: boolean;
  /**
   * Whether a person does the activity in the project's source language; the project's source answers the language
   * question then. Never `true` together with {@link ActivityInfo.perLanguage}.
   */
  inSourceLanguage?: boolean;
  /** The name of one of {@link ModuleInfo.illustrations}, shown on the activity's card; absent when it has none. */
  illustration?: string;
  /**
   * The id of one of the module's live demos, its contribution to `shell/demo@1`, played on the activity's card in
   * place of the illustration where it can run; absent when it has none.
   */
  demo?: string;
}

/**
 * A picture a module ships, still or as a short scene, as {@link ModuleInfo.illustrations} lists it.
 */
export interface IllustrationInfo {
  /** The name, unique in the module; activities, the cover and the module's options name it. */
  name: string;
  /** The path of the checked illustration, {@link Illustration}. */
  url: string;
  /** Whether it is a scene with steps the shell plays. */
  scene: boolean;
}

/**
 * One SVG element of a checked illustration; build it element by element, never as markup.
 */
export interface IllustrationNode {
  /** The SVG element name: svg, g, defs, path, rect, circle, ellipse, line, polyline, polygon, clipPath or mask. */
  name: string;
  /** The attributes; `data-layer` names the color role (ink, accent, wash), `data-scene` a layer a scene moves. */
  attributes: Record<string, string>;
  /** The child elements in document order. */
  children: IllustrationNode[];
}

/**
 * One step of a scene, from the shell's fixed presets.
 */
export interface IllustrationStep {
  /** What happens. */
  kind: "pointTo" | "click" | "layerIn" | "layerOut" | "swap" | "hold" | "still";
  /** The layer it happens to; absent for click, hold and still. */
  layer?: string;
  /** The layer that appears in a swap. */
  to?: string;
  /** How long it lasts, in milliseconds. */
  millis: number;
}

/**
 * A checked illustration, as `GET /api/v1/modules/{id}/illustrations/{name}` returns it.
 */
export interface Illustration {
  /** The module id. */
  module: string;
  /** The illustration's name. */
  name: string;
  /** The svg root element. */
  picture: IllustrationNode;
  /** The scene; absent for a still picture. */
  scene?: {
    /** The steps in order; the scene plays them and starts again. */
    steps: IllustrationStep[];
    /** How long one pass lasts, at most 12000 ms. */
    millis: number;
    /** How many steps play before the still frame. */
    stillAfter: number;
    /** The layers hidden when the scene starts. */
    hiddenAtStart: string[];
  };
}

/**
 * A kind of open work in documents of one type, named in the words of the people who do it.
 *
 * @remarks
 * Show a queue as its count and {@link WorkQueueInfo.name}, in the color of {@link WorkQueueInfo.state}. The urgency
 * of the states is `PROBLEM`, then `ATTENTION`, then `MISSING`, then `IN_PROGRESS`.
 */
export interface WorkQueueInfo {
  /** The id of the queue, unique within the document type; {@link WorkCount.queue} names it. */
  id: string;
  /** What the open work is called, for example `Unplaced spawn points`. */
  name: LocalizedText;
  /** The state of the open items; never `DONE`. Show an unknown state like `ATTENTION`. */
  state: ProgressState;
  /** The ids of the module's activities the queue serves; empty when it serves everybody. */
  activities: string[];
  /**
   * Whether only a person who chose one of the activities sees the queue: nobody else is shown it, not even under
   * other work; absent when everybody does.
   */
  exclusive?: boolean;
}

/**
 * A module jar the server found.
 */
export interface ModuleInfo {
  /** The file name of the jar. */
  file: string;
  /** `ACTIVE` if the module is in use, `FAILED` if it could not be loaded. */
  state: "ACTIVE" | "FAILED";
  /** The module id; `null` if the manifest could not be read. */
  id: string | null;
  /** The module version; `null` if the manifest could not be read. */
  version: string | null;
  /** The name users see; `null` if the manifest could not be read. */
  displayName: string | null;
  /** The display name in other languages by BCP 47 language tag; absent when the module declares no translation. */
  displayNames?: Record<string, string>;
  /** Why the module failed, one sentence each; empty for an active module. */
  problems: string[];
  /** The module's icon: a Lucide icon name in kebab case, `null` when the module names none. */
  icon: string | null;
  /**
   * The path of the module's own SVG icon, checked by the server when it scanned the module; absent when the module
   * brings none or is not active. Preferred over {@link ModuleInfo.icon}, drawn as a mask in the module's color.
   */
  iconUrl?: string;
  /** A one-line description of what the module is for; absent when the module declares none. */
  description?: LocalizedText;
  /** The document types of the module. */
  documents: DocumentTypeInfo[];
  /** What may go wrong although the module runs, one sentence each, for administrators; empty if nothing. */
  warnings: string[];
  /** What people do in a project with the module, in the module's order; absent when it declares none. */
  activities?: ActivityInfo[];
  /** The module's browser UI, from which the shell loads its editors; `null` if it has none or is not active. */
  ui: ModuleUi | null;
  /** The SHA-256 hash of the jar in lower-case hexadecimal; `null` if the file could not be read. */
  sha256: string | null;
  /** When the jar was copied into the modules directory; `null` if the file could not be read. */
  installedAt: string | null;
  /**
   * The ids of the extension points the module offers other modules, `<owner>/<name>@<major>`, in declaration order:
   * places where other modules can add to what it does. Absent when it offers none or failed to load.
   */
  extensionPoints?: string[];
  /** The modules this module adds to when they are installed, in declaration order; absent when it adds to none. */
  integrations?: IntegrationInfo[];
  /** The pictures the module ships, checked by the server; absent when it declares none or is not active. */
  illustrations?: IllustrationInfo[];
  /** The name of the illustration that stands for the module, for its card; absent when it declares none. */
  coverIllustration?: string;
  /**
   * The ids of the modules a project must use before it can use this one; absent when it needs none. The server
   * refuses to turn the module on while one of them is off.
   */
  requires?: string[];
}

/**
 * The name a module gave itself when the server last loaded it, kept after its jar is gone.
 *
 * @remarks
 * A project keeps the documents of a module that is no longer installed; this is what still names them, so the shell
 * never shows a module id where a name belongs.
 */
export interface ModuleName {
  /** The module id. */
  id: string;
  /** The name users see, in the module's own language. */
  displayName: string;
  /** The name in other languages by BCP 47 language tag; absent when the module declared no translation. */
  displayNames?: Record<string, string>;
}

/**
 * A module that another module adds to, as {@link ModuleInfo.integrations} lists it.
 *
 * @remarks
 * A project uses the contributions only while it has both modules turned on.
 */
export interface IntegrationInfo {
  /** The id of the module added to. */
  module: string;
  /** Whether the module added to is installed and loaded, so the integration runs. */
  active: boolean;
  /** The ids of that module's extension points this module contributes to; empty while that module is not loaded. */
  points: string[];
}

/**
 * The browser UI of a module, as the server describes it in {@link ModuleInfo.ui}.
 *
 * @remarks
 * The paths are absolute. The path segment after the module id is the module version, or `dev-<millis>` while the UI
 * is served from a local folder in development mode, so every rebuild has new URLs.
 */
export interface ModuleUi {
  /** The absolute path of the entry module, for example `/modules/acme.tilemap/0.1.0-3f2a1b9c/entry-3f2a1b9c.js`. */
  entry: string;
  /** The absolute paths of the stylesheets, to insert in this order before the entry is imported. */
  styles: string[];
  /** The version of `@parison/module-sdk` the bundle was built with. */
  sdk: string;
  /** Whether the bundle is served from a local folder in development mode. */
  development: boolean;
  /** The data version each document type's views were written for, by type name. */
  documents: Record<string, number>;
}

/**
 * A document of a project without its content.
 */
export interface DocumentSummary {
  /** The document id. */
  id: string;
  /** The module that owns the document type. */
  module: string;
  /** The document type within the module. */
  type: string;
  /** The name users see. */
  name: string;
  /** The data version the content is stored in. */
  dataVersion: number;
  /** When the document was last changed. */
  updatedAt: string;
  /** Who made the last change; `null` for changes from before the server recorded it, or a removed account. */
  updatedBy: UserReference | null;
  /** The version to send with a change. */
  version: number;
  /** How far the document is, as its module reports it; empty when the module reports nothing. */
  progress: ProgressFacet[];
  /**
   * What is left to do in the document, as counts of its type's {@link DocumentTypeInfo.queues}.
   *
   * @remarks
   * Only counts above 0 are listed; an empty list means nothing is open, or the type reports no work.
   */
  work: WorkCount[];
  /**
   * The folder the document sits in; `null` at the top of the project. The server always sends it; it is optional
   * here so summaries made up in tests may leave it out, which reads as the top.
   */
  folder?: string | null;
  /**
   * Where the document sits, for people: its folders from the top down joined by ` › `; empty at the top. Meant to
   * be shown beside a name that repeats, never parsed. Always sent by the server; optional like {@link folder}.
   */
  location?: string;
}

/**
 * Where in a document a work count sits: a language, or a plain name such as a map region.
 */
export interface WorkScope {
  /** Whether {@link WorkScope.id} is a language tag or a plain name; show an unknown kind like `PLAIN`. */
  kind: "LANGUAGE" | "PLAIN";
  /** The language tag or the name. */
  id: string;
}

/**
 * How much of one work queue is open in a document, in the whole document or in one {@link WorkScope}.
 */
export interface WorkCount {
  /** The id of the queue, one of {@link DocumentTypeInfo.queues}. */
  queue: string;
  /** The part of the document the count is for; absent for the whole document. */
  scope?: WorkScope;
  /** How many items are open; at least 1. */
  count: number;
}

/**
 * A user as other records name them.
 */
export interface UserReference {
  /** The login name. */
  username: string;
  /** The name people see. */
  displayName: string;
}

/**
 * A person a search found for someone adding people to a project or an organization: the names only, never an email
 * address.
 */
export interface PersonToAdd extends UserReference {
  /** Whether the person belongs to the project or organization already; they cannot be added again. */
  member: boolean;
  /** Whether the person was invited to the server and has not accepted the invitation yet. */
  invited: boolean;
}

/**
 * What state items of a document are in, in the five words every module's progress shares.
 *
 * @remarks
 * - `MISSING`: nothing exists yet.
 * - `IN_PROGRESS`: started, but not finished or not yet confirmed.
 * - `ATTENTION`: was finished, but something around it changed.
 * - `PROBLEM`: breaks a rule of the module.
 * - `DONE`: nothing is left to do.
 *
 * The set may grow; show an unknown state like `ATTENTION`.
 */
export type ProgressState = "MISSING" | "IN_PROGRESS" | "ATTENTION" | "PROBLEM" | "DONE";

/**
 * One measure of a document's progress, as its module reports it, such as one language of a text table or one layer of a map.
 *
 * @remarks
 * A facet of kind `LANGUAGE` names a language by its BCP 47 tag, to be shown as the language's name; any other kind
 * is shown as written. A facet with nothing to do (`total` of 0) counts as complete. A module that counts by state
 * adds {@link ProgressFacet.breakdown}; one that does not leaves it out, and only `done` and `total` are known.
 */
export interface ProgressFacet {
  /** Whether {@link ProgressFacet.id} is a language tag or a plain name. */
  kind: "LANGUAGE" | "PLAIN";
  /** The language tag or the name of the facet. */
  id: string;
  /** How many of the items are done. */
  done: number;
  /** How many items there are. */
  total: number;
  /**
   * How many items are in each state; states with no item are left out.
   *
   * @remarks
   * Absent when the module reports no breakdown. When present, the counts add up to `total` and `DONE` equals `done`.
   */
  breakdown?: Partial<Record<ProgressState, number>>;
}

/**
 * A project as other records name it.
 */
export interface ProjectReference {
  /** The project id. */
  id: string;
  /** The project's name. */
  name: string;
}

/**
 * A document the user recently opened or changed.
 */
export interface RecentDocument {
  /** The document. */
  document: DocumentSummary;
  /** The project it belongs to. */
  project: ProjectReference;
  /** When the user last opened or changed it. */
  touchedAt: string;
}

/**
 * What happened to a document in one change.
 */
export type ChangeKind =
  | "CREATED"
  | "IMPORTED"
  | "UPDATED"
  | "RENAMED"
  | "MOVED"
  | "DELETED"
  | "RESTORED"
  | "FOLDER_CREATED"
  | "FOLDER_RENAMED"
  | "FOLDER_MOVED"
  | "FOLDER_DELETED"
  | "FOLDER_RESTORED"
  | "FILE_ADDED"
  | "FILE_REPLACED"
  | "FILE_RENAMED"
  | "FILE_MOVED"
  | "FILE_DELETED"
  | "COMMENT_ADDED"
  | "COMMENT_REPLIED"
  | "COMMENT_RESOLVED"
  | "COMMENT_REOPENED";

/** Where a recorded move started or ended. */
export interface ChangePlace {
  /** The folder; `null` at the top of the project or when {@link ChangePlace.hidden}. */
  folder: string | null;
  /** The folder's place for people, joined by ` › `; empty at the top or when hidden. */
  location: string;
  /** Whether the place is a folder the reader may not see or that no longer exists; nothing more is said. */
  hidden: boolean;
}

/**
 * One change to a document or a folder, from the log the server keeps.
 */
export interface DocumentChange {
  /** The change id; pass it as `before` to read the changes older than this one. */
  id: string;
  /** What happened. */
  kind: ChangeKind;
  /** When it happened. */
  at: string;
  /** Who did it; `null` if the account no longer exists. */
  user: UserReference | null;
  /** The project. */
  project: ProjectReference;
  /** The document: its current name, or its last name and `deleted` once it is gone; `null` for a folder's change. */
  document: { id: string; name: string; deleted: boolean } | null;
  /** The module that owns the document type; `null` for a folder's change. */
  module: string | null;
  /** The document type within the module; `null` for a folder's change. */
  type: string | null;
  /** The folder, for the `FOLDER_` kinds: its current name, or its last name and `deleted` once it is gone. */
  folder?: { id: string; name: string; deleted: boolean };
  /** The file, for the `FILE_` kinds, with its name at the time of the change. */
  file?: { id: string; name: string };
  /** The name before, for `RENAMED`, `FOLDER_RENAMED` and `FILE_RENAMED`. */
  previousName?: string;
  /** Where a `MOVED`, `FOLDER_MOVED` or `FILE_MOVED` started. */
  from?: ChangePlace;
  /** Where a `MOVED`, `FOLDER_MOVED` or `FILE_MOVED` ended. */
  to?: ChangePlace;
}

/**
 * Something an import changed or left out, for the importer.
 *
 * @remarks
 * The kind says what happened and which fields are set; `text` says it in English for logs. The shell translates the
 * note from its kind and fields:
 * - `numbered`: two entries shared a name in one place; the later one got a number.
 * - `restriction-dropped`: a folder restricted in the exported project is open, since the importer may not restrict.
 * - `access-left-out`: a folder keeps its restriction, but teams or people it named do not reach the new project.
 * - `pin-dropped`: a document showed fixed revisions of files; the archive carries each file only as it was when it
 *   was exported, so the document now shows that.
 * - `paths-unresolved`: a document's file names files the upload does not have, listed in `paths`; a file uploaded
 *   or moved to such a place later becomes the one the document shows.
 * - `references-left`: the module that knows a document's references failed or is missing, and some texts in the
 *   document still name the documents and files in `paths` by the ids they had in the archive.
 */
export interface ImportNote {
  /** What happened. */
  readonly kind: "numbered" | "restriction-dropped" | "access-left-out" | "pin-dropped" | "paths-unresolved" | "references-left";
  /** The note in English. */
  readonly text: string;
  /** The folder or place it is about, its names joined by `/`; empty for the top of the project. */
  readonly path: string;
  /** For `numbered`: what the renamed entry is; for `pin-dropped` and the kinds after it: `document`; otherwise `null`. */
  readonly entry: "folder" | "document" | "file" | null;
  /**
   * For `numbered`: the name the entries shared; for `pin-dropped` and the kinds after it: the document's name;
   * otherwise `null`.
   */
  readonly name: string | null;
  /** For `numbered`: the name the later entry got; otherwise `null`. */
  readonly renamed: string | null;
  /** For `access-left-out`: the names of the teams left out; otherwise empty. */
  readonly teams: readonly string[];
  /** For `access-left-out`: the usernames of the people left out; otherwise empty. */
  readonly people: readonly string[];
  /**
   * For `paths-unresolved`: each path that found nothing, as a place from the project's top such as
   * `Images/forest.png`, or as written where it leaves the project. For `references-left`: the names of the
   * documents and files still named by their old ids. Otherwise empty. Absent from servers that do not
   * send it.
   */
  readonly paths?: readonly string[];
  /** For `paths-unresolved` and `references-left`: how many there are, of which `paths` lists the first; otherwise `null`. */
  readonly count?: number | null;
}

/**
 * The answer to an archive import.
 */
export interface ImportResult {
  /** The id of the new project. */
  id: string;
  /** The name of the new project. */
  name: string;
  /** How many documents were imported. */
  documents: number;
  /** How many folders were imported, empty ones included. */
  folders: number;
  /**
   * What the import changed or left out: a name that clashed in its folder and got a number, folder access that named
   * someone without a role in the new project. Empty if everything arrived as it was.
   */
  notes: ImportNote[];
}

/**
 * One export of a project: by a person in the browser, or by a pipeline with an API token.
 */
export interface ExportRecord {
  /** The export id. */
  id: string;
  /** When it happened. */
  at: string;
  /** The exported project. */
  project: ProjectReference;
  /** Who exported; `null` if the account no longer exists. */
  user: UserReference | null;
  /** Whether it was fetched with an API token, which is how pipelines fetch. */
  viaToken: boolean;
  /** The name of the token, when it was one. */
  tokenName: string | null;
  /** The format chosen per document type; the first one where a type went out in several. */
  formats: Record<string, string>;
  /** Every format used per document type; absent when no type went out in more than one. */
  profile?: Record<string, string[]>;
}

/**
 * The export settings of a project: which formats an export writes per document type.
 */
export interface ExportProfile {
  /**
   * The saved formats per document type, keyed `module:type`, as saved.
   *
   * @remarks
   * A format whose contributing module the project does not use stays here and is left out of
   * {@link ExportProfile.effective}; an empty list means Parison's data only, and a missing type its first format.
   */
  formats: Record<string, readonly string[]>;
  /** The formats an export writes now, for every document type of the modules the project uses. */
  effective: Record<string, readonly string[]>;
}

/**
 * How a daily count of changes is split into series.
 */
export type ActivityGroup = "MODULE" | "PROJECT" | "USER" | "KIND";

/**
 * Changes per local day, split into series.
 */
export interface DailyActivity {
  /** The days as `yyyy-mm-dd`, oldest first, ending today. */
  days: string[];
  /** One series per module, project, person or kind of change, each with one count per day. */
  series: { key: string; label: string; counts: number[] }[];
}

/**
 * A document with its content, as the module stores it.
 */
export interface DocumentWithContent {
  /** The document without its content. */
  summary: DocumentSummary;
  /** The module's data, in the module's own shape; for a document stored in parts read with its head alone, `{ head, parts: {} }`. */
  content: unknown;
  /** `head` when the document is stored in parts and `content` holds its head alone; absent when it is whole. */
  parts?: "head";
}

/**
 * The kind of change a release entry describes, which decides its icon and word.
 *
 * @remarks
 * `ACTION_NEEDED` is the one kind with a color of its own, the outdated amber: someone has to act. `SECURITY` entries
 * are listed apart for administrators on Server → Modules, whatever else they concern.
 */
export type ReleaseKind = "NEW" | "IMPROVED" | "FIXED" | "CHANGED" | "SECURITY" | "ACTION_NEEDED";

/**
 * An illustration a highlight shows, still or a scene.
 *
 * @remarks
 * {@link ReleasePicture.url} serves an {@link Illustration}: `/api/v1/modules/{id}/illustrations/{name}` for a module,
 * `/api/v1/releases/shell/illustrations/{name}` for Parison itself.
 */
export interface ReleasePicture {
  /** The illustration's name. */
  readonly name: string;
  /** The path of the checked illustration. */
  readonly url: string;
  /** Whether it is a scene with steps. */
  readonly scene: boolean;
}

/**
 * One file of a screenshot.
 */
export interface ReleaseScreenshotVariant {
  /** The BCP 47 tag of the variant's language; `null` for the owner's own language, usually English. */
  readonly language: string | null;
  /** The theme the variant shows. */
  readonly theme: "light" | "dark";
  /** The path of the file; it names the file's content, so it may be cached for a year. */
  readonly url: string;
  /** The media type of the file. */
  readonly mediaType: "image/png" | "image/webp";
}

/**
 * A screenshot of a highlight in its variants, always 16:10.
 *
 * @remarks
 * Pick the language first: the person's, by the rule of {@link pickLocalized}, else the variants with a `null`
 * language. Within it take the person's theme, else the light variant. Show the highlight's illustration only when the
 * screenshot is absent. Reserve {@link ReleaseScreenshot.width} by {@link ReleaseScreenshot.height} before the file
 * loads, and use {@link ReleaseScreenshot.alt} as its alternative text.
 */
export interface ReleaseScreenshot {
  /** The screenshot's name. */
  readonly name: string;
  /** What the picture shows, for people who cannot see it. */
  readonly alt: LocalizedText;
  /** The width of every variant in pixels, 1200 to 2880. */
  readonly width: number;
  /** The height of every variant in pixels, the width times 10/16. */
  readonly height: number;
  /** The variants: the owner's own language first, light then dark. */
  readonly variants: readonly ReleaseScreenshotVariant[];
}

/**
 * One video file of a clip and its poster.
 */
export interface ReleaseClipVariant {
  /** The BCP 47 tag of the variant's language; `null` for the owner's own language, usually English. */
  readonly language: string | null;
  /** The theme the variant shows. */
  readonly theme: "light" | "dark";
  /** The path of the video file; it names the file's content, and the server answers byte ranges. */
  readonly url: string;
  /** The media type of the video file. */
  readonly mediaType: "video/webm" | "video/mp4";
  /** The size of the video file in bytes, named before playing on a slow connection. */
  readonly size: number;
  /** The duration of this variant in milliseconds, at most 20 000. */
  readonly durationMillis: number;
  /** The path of the poster, a still of the clip. */
  readonly poster: string;
  /** The media type of the poster. */
  readonly posterType: "image/png" | "image/webp";
}

/**
 * A short silent video of a highlight or feature in its variants, always 16:10 and without sound.
 *
 * @remarks
 * Pick the variant as for a {@link ReleaseScreenshot}. Show the poster until the clip plays; play it muted and in a
 * loop only while it is in view, never with reduced motion asked for or on a slow connection unless the person
 * presses play, and always with a pause control. Name it by {@link ReleaseClip.alt} and offer
 * {@link ReleaseClip.transcript} beside it.
 */
export interface ReleaseClip {
  /** The clip's name. */
  readonly name: string;
  /** What the clip shows, for people who cannot see it. */
  readonly alt: LocalizedText;
  /** What happens in the clip, step by step. */
  readonly transcript: LocalizedText;
  /** The width of every variant in pixels, 1280 to 1920. */
  readonly width: number;
  /** The height of every variant in pixels, the width times 10/16. */
  readonly height: number;
  /** The duration in milliseconds, at most 20 000. */
  readonly durationMillis: number;
  /** The variants: the owner's own language first, light then dark. */
  readonly variants: readonly ReleaseClipVariant[];
}

/**
 * One frame of a sequence: the step it shows and its screenshot.
 */
export interface ReleaseFrame {
  /** The step the frame shows, at most 60 characters. */
  readonly caption: LocalizedText;
  /** The screenshot of the step. */
  readonly screenshot: ReleaseScreenshot;
}

/**
 * Two to six screenshots with captions that walk through a gesture; nothing moves on its own.
 */
export interface ReleaseFrames {
  /** The name of the frames. */
  readonly name: string;
  /** The frames in order. */
  readonly frames: readonly ReleaseFrame[];
}

/**
 * An area of an owner's work, such as Painting, by which the changelog groups the changes of a release.
 */
export interface ReleaseArea {
  /** The id, which {@link ReleaseEntry.area} names. */
  readonly id: string;
  /** The name people read. */
  readonly name: LocalizedText;
}

/**
 * How the changelog tells an entry: a highlight, which also opens the page of news; a feature, a section of the story
 * with its picture; or an entry, in the grid of smaller changes with a title, else a line of the compact list.
 */
export type ReleaseTier = "HIGHLIGHT" | "FEATURE" | "ENTRY";

/**
 * Whom a release entry concerns, as its owner declares it.
 *
 * @remarks
 * An entry that names nobody concerns everyone who does any of the owner's activities, or everyone in the project for
 * an owner without activities, but no viewer. The server applies the rule; {@link ReleaseEntry.concernsYou} and
 * {@link News} carry its answer.
 */
export interface ReleaseAudience {
  /** Ids of the owner's activities. */
  readonly activities: readonly string[];
  /** Names of the owner's document types. */
  readonly documentTypes: readonly string[];
  /** Whether the server's administrators are concerned. */
  readonly administrators: boolean;
  /** Whether everyone is concerned, viewers included. */
  readonly everyone: boolean;
}

/**
 * Where "Show me" leads.
 *
 * @remarks
 * `documentType` names one of the module's document types and `place` one of the pages its interface declares.
 * `parisonPlace` names one of Parison's own places, alike for every module and for Parison (owner `shell`):
 * `project-start`, `project-modules`, `project-members`, `project-languages`, `project-export`, `project-settings`,
 * `how-i-work`, `account`, `organizations`, `server-modules`, `server-people`, `server-sign-in`,
 * `server-security-log` or `server-settings`. A `server-*` place is only on entries for administrators. Offer nothing
 * where the person cannot open the place.
 */
export interface ReleaseTarget {
  /** What the name names. */
  readonly kind: "documentType" | "place" | "parisonPlace";
  /** The document type name in the module, the module's place name, or the name of Parison's place. */
  readonly name: string;
}

/**
 * A documentation link of a release entry: a plain https address, never previewed.
 *
 * @remarks
 * Open it in a new tab with `rel="noopener noreferrer"` and always show {@link ReleaseLink.host} beside it with an
 * external mark.
 */
export interface ReleaseLink {
  /** The https address. */
  readonly url: string;
  /** Its host. */
  readonly host: string;
}

/**
 * One highlight, feature or entry of a release.
 *
 * @remarks
 * Texts are plain text, never markup. A text without a translation for the person's language is the owner's own,
 * usually English; mark it with `lang="en"`.
 */
export interface ReleaseEntry {
  /** The id, unique in the release. */
  readonly id: string;
  /** The kind of change. */
  readonly kind: ReleaseKind;
  /** Whether it is a highlight, which has a title and may have pictures. */
  readonly highlight: boolean;
  /** How the changelog tells it. */
  readonly tier: ReleaseTier;
  /** The title, at most 80 characters; always present for a highlight and a feature, absent for an entry without one. */
  readonly title?: LocalizedText;
  /** The sentence that says what changed, at most 200 characters. */
  readonly text: LocalizedText;
  /** The id of the owner's area it belongs to; absent if it names none. */
  readonly area?: string;
  /** Whether the picture of a highlight or feature spans the width of the page. */
  readonly wide: boolean;
  /** The illustration of a highlight or feature; absent if it has none. */
  readonly illustration?: ReleasePicture;
  /** The screenshot of a highlight or feature; absent if it has none or its files were refused. */
  readonly screenshot?: ReleaseScreenshot;
  /** The clip of a highlight or feature; absent if it has none or its files were refused. */
  readonly clip?: ReleaseClip;
  /** The frames of a highlight or feature; absent if it has none or a screenshot of them was refused. */
  readonly frames?: ReleaseFrames;
  /**
   * The id of the live demo a highlight plays: the owner's contribution to `shell/demo@1`, or one of Parison's own
   * for the owner `shell`; absent if it has none. The pictures stay its fallback.
   */
  readonly demo?: string;
  /** Whom it concerns. */
  readonly audience: ReleaseAudience;
  /** Where "Show me" leads; absent if nowhere. */
  readonly opens?: ReleaseTarget;
  /** At most three documentation links; empty if none. */
  readonly documentation: readonly ReleaseLink[];
  /** Whether it concerns the person in the project the changelog was asked for; absent without a project. */
  readonly concernsYou?: boolean;
}

/**
 * One release of an owner.
 */
export interface Release {
  /** The version. */
  readonly version: string;
  /** The day it came out as `yyyy-mm-dd`; `null` if the owner declares none. */
  readonly date: string | null;
  /** Whether it is a patch release, which has no highlights and never opens the page of news. */
  readonly patch: boolean;
  /** What the release is about, at most 80 characters; absent if the owner declares none. */
  readonly headline?: LocalizedText;
  /** One or two sentences under the headline; absent if the owner declares none. */
  readonly lead?: LocalizedText;
  /** At most three highlights. */
  readonly highlights: readonly ReleaseEntry[];
  /** The features, at most six, and the entries, at most 24, in the owner's order; {@link ReleaseEntry.tier} tells them apart. */
  readonly entries: readonly ReleaseEntry[];
}

/**
 * The changelog of Parison (owner `shell`) or one active module, as `GET /api/v1/releases` lists them.
 */
export interface ReleaseOwner {
  /** `shell` for Parison, otherwise the module id. */
  readonly owner: string;
  /** The owner's name: `Parison`, or the module's display name. */
  readonly name: LocalizedText;
  /** The version the server runs, as declared. */
  readonly version: string;
  /** The version the server ran before the last change; `null` if it never changed. */
  readonly previous: string | null;
  /** When this server first ran the current version, as an ISO instant; `null` before it recorded it. */
  readonly since: string | null;
  /** The releases, newest first. */
  readonly releases: readonly Release[];
  /** The areas of the owner's work, in its order. */
  readonly areas: readonly ReleaseArea[];
}

/**
 * A highlight or entry of an unseen release that concerns the person.
 */
export interface NewsEntry {
  /** `shell` for Parison, otherwise the module id. */
  readonly owner: string;
  /** The owner's name. */
  readonly ownerName: LocalizedText;
  /** The version of the release. */
  readonly version: string;
  /** The highlight or entry. */
  readonly entry: ReleaseEntry;
}

/**
 * An owner with news for the person, and the version to mark seen.
 */
export interface NewsOwner {
  /** `shell` for Parison, otherwise the module id. */
  readonly owner: string;
  /** The owner's name. */
  readonly name: LocalizedText;
  /** The version the person had heard up to. */
  readonly seen: string;
  /** The version to mark seen with `PUT /api/v1/me/releases/seen`. */
  readonly upTo: string;
}

/**
 * What changed for one person in one project, as `GET /api/v1/projects/{projectId}/news` answers.
 *
 * @remarks
 * Open the page of news only when {@link News.page} is true and the person lands on the project's start, never over
 * open work or on a deep link, and after the onboarding gate. Show {@link News.highlights} as cards, a quiet line on
 * the start page for {@link News.entries}, and once the page or the changelog was shown, send {@link News.owners} to
 * `PUT /api/v1/me/releases/seen`. Everything is empty for anyone new.
 */
export interface News {
  /** Whether to open the page of news: a highlight concerns the person and their switch is on. */
  readonly page: boolean;
  /** The person's switch for the page of news. */
  readonly showPage: boolean;
  /** At most five highlights: Parison's first, then the modules' most recently updated first, newest release first. */
  readonly highlights: readonly NewsEntry[];
  /** How many highlights that concern the person did not fit. */
  readonly more: number;
  /** The entries of the same releases that concern the person. */
  readonly entries: readonly NewsEntry[];
  /** Every owner with news for the person. */
  readonly owners: readonly NewsOwner[];
}

/**
 * The person's switch for the page of news, on by default.
 */
export interface WhatsNewSetting {
  /** Whether the page of news opens. */
  readonly showPage: boolean;
}

/**
 * One change of the server's last restart.
 */
export interface ServerModuleChange {
  /** `shell` for Parison, otherwise the module id. */
  readonly owner: string;
  /** The owner's name. */
  readonly name: LocalizedText;
  /** The version before; `null` for an owner run for the first time. */
  readonly from: string | null;
  /** The version now; `null` for a removed module. */
  readonly to: string | null;
  /** What happened. */
  readonly kind: "INSTALLED" | "UPDATED" | "DOWNGRADED" | "REMOVED";
}

/**
 * A release text without a translation into some of the languages of its owner's name, as Server, Modules names it;
 * people in those languages read the owner's own text.
 */
export interface UntranslatedText {
  /** The text: a highlight's title, an entry's text or a screenshot's alternative text. */
  readonly text: LocalizedText;
  /** The language tags it lacks. */
  readonly languages: readonly string[];
}

/**
 * Parison or one module with its state and versions.
 */
export interface ServerModuleState {
  /** `shell` for Parison, otherwise the module id. */
  readonly owner: string;
  /** The owner's name; for a removed module the name it last gave itself. */
  readonly name: LocalizedText;
  /** Whether it runs, failed to load, or was removed. */
  readonly state: "ACTIVE" | "FAILED" | "REMOVED";
  /** The version installed, or the one a removed module last ran; `null` if unknown. */
  readonly version: string | null;
  /** When this server first ran the recorded version, as an ISO instant. */
  readonly since: string | null;
  /** The version before the last change. */
  readonly previous: string | null;
  /** Why a failed module failed. */
  readonly problems: readonly string[];
  /** Releases and screenshots left out, and other warnings. */
  readonly warnings: readonly string[];
  /** Texts of the releases without a translation into a language of the owner's name. */
  readonly untranslated: readonly UntranslatedText[];
}

/**
 * An entry that needs action, open until an administrator marks it done.
 */
export interface ServerModuleAction {
  /** `shell` for Parison, otherwise the module id. */
  readonly owner: string;
  /** The owner's name. */
  readonly ownerName: LocalizedText;
  /** The release version. */
  readonly version: string;
  /** The entry. */
  readonly entry: ReleaseEntry;
  /** Who marked it done and when; `null` while it is open. */
  readonly done: { readonly by: UserReference | null; readonly at: string } | null;
}

/**
 * A document type whose stored documents are upgraded to a newer data version when opened and saved; after that, an
 * older version of the module cannot read them back.
 */
export interface ServerModuleDataNote {
  /** The module id. */
  readonly owner: string;
  /** The module's name. */
  readonly ownerName: LocalizedText;
  /** The document type name within the module. */
  readonly documentType: string;
  /** The type's display name; `null` if the module declares none. */
  readonly documentTypeName: LocalizedText | null;
  /** The data version before the last update; `null` if it did not change. */
  readonly previousDataVersion: number | null;
  /** The current data version. */
  readonly dataVersion: number;
  /** How many stored documents, in every project, are in an older data version. */
  readonly documentsToUpgrade: number;
}

/**
 * What is installed on the server and what changed, as `GET /api/v1/server/modules` answers administrators.
 */
export interface ServerModules {
  /** When the current start recorded the versions, as an ISO instant. */
  readonly startedAt: string | null;
  /** The changes of the last restart. */
  readonly changes: readonly ServerModuleChange[];
  /** Parison first, then every module by id. */
  readonly owners: readonly ServerModuleState[];
  /** Every entry that needs action, open ones first. */
  readonly actions: readonly ServerModuleAction[];
  /** Every security entry of the installed releases, shown apart even when nothing is to be done. */
  readonly security: readonly NewsEntry[];
  /** The document types with documents left in an older data version. */
  readonly dataNotes: readonly ServerModuleDataNote[];
}
