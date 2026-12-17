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
 * Legal information: Parison's own notices (its license, the open-source software it ships, module licenses, security
 * information), the operator's documents with the person's agreements, and the administration of those documents.
 *
 * @remarks
 * Everything a person reads works signed out, except what concerns the person (their agreements) and documents the
 * operator did not mark for public reading. A server without documents of its own answers with empty lists and asks
 * nobody to agree to anything.
 *
 * @packageDocumentation
 */

import { request, requestText } from "./client.ts";

/** The addresses of the legal resources, for loading and invalidating them. */
export const legalKeys = {
  /** Everything the area shows at a glance; every key of the reader starts with it. */
  root: "/api/v1/legal",
  /**
   * The overview of the area in a language.
   *
   * @param language - the reader's language
   * @returns the key
   */
  overview: (language: string): string => `/api/v1/legal?language=${encodeURIComponent(language)}`,
  /** The open-source software Parison ships, without texts. */
  notices: "/api/v1/legal/notices",
  /**
   * One license text.
   *
   * @param key - the text's key
   * @returns the key
   */
  license: (key: string): string => `/api/v1/legal/notices/licenses/${encodeURIComponent(key)}`,
  /**
   * One notice file of a component.
   *
   * @param key - the notice's key
   * @returns the key
   */
  notice: (key: string): string => `/api/v1/legal/notices/notices/${encodeURIComponent(key)}`,
  /**
   * Parison's own notices in a language.
   *
   * @param language - the reader's language
   * @returns the key
   */
  parison: (language: string): string => `/api/v1/legal/parison?language=${encodeURIComponent(language)}`,
  /**
   * The security information in a language.
   *
   * @param language - the reader's language
   * @returns the key
   */
  security: (language: string): string => `/api/v1/legal/security?language=${encodeURIComponent(language)}`,
  /** The licenses and notices the installed modules declare. */
  modules: "/api/v1/legal/modules",
  /**
   * One license text a module ships.
   *
   * @param module - the module's id
   * @param key - the text's key
   * @returns the key
   */
  moduleText: (module: string, key: string): string =>
    `/api/v1/legal/modules/${encodeURIComponent(module)}/texts/${encodeURIComponent(key)}`,
  /** How agents may process the data, as the server is set up. */
  agents: "/api/v1/legal/agents",
  /**
   * The current version of one of the operator's documents in a language.
   *
   * @param slug - the document's slug
   * @param language - the reader's language
   * @returns the key
   */
  document: (slug: string, language: string): string =>
    `/api/v1/legal/documents/${encodeURIComponent(slug)}?language=${encodeURIComponent(language)}`,
  /** What the signed-in person agreed to. */
  agreements: "/api/v1/legal/agreements",
  /** Everything of the administration; every administration key starts with it. */
  admin: "/api/v1/server/legal",
  /** The operator's documents with all their versions. */
  adminDocuments: "/api/v1/server/legal/documents",
  /** The templates Parison ships. */
  templates: "/api/v1/server/legal/templates",
  /** The settings of the legal area. */
  settings: "/api/v1/server/legal/settings",
  /**
   * Who agreed to a version of a document, and who not yet.
   *
   * @param slug - the document's slug
   * @param label - the version's label
   * @returns the key
   */
  documentAgreements: (slug: string, label: string): string =>
    `/api/v1/server/legal/documents/${encodeURIComponent(slug)}/agreements?label=${encodeURIComponent(label)}`,
} as const;

/** What kind of text one of the operator's documents is. */
export type LegalDocumentKind = "PRIVACY" | "TERMS" | "IMPRINT" | "AGENTS" | "OTHER";

/** The kinds, in the order people look for them. */
export const LEGAL_DOCUMENT_KINDS: readonly LegalDocumentKind[] = ["PRIVACY", "TERMS", "IMPRINT", "AGENTS", "OTHER"];

/** The current version of one of the operator's documents, as the overview lists it. */
export interface LegalDocumentSummary {
  /** The document's slug, its address. */
  slug: string;
  /** What kind of text it is. */
  kind: LegalDocumentKind;
  /** Its title in the language it is shown in. */
  title: string;
  /** The language of the title. */
  language: string;
  /** The label of its current version, as the operator wrote it, such as `2026-12`. */
  currentLabel: string;
  /** When the version applies from, if the operator said so. */
  effectiveAt?: string | null;
  /** When the version was published. */
  publishedAt: string;
  /** Whether people have to agree to it. */
  needsAgreement: boolean;
  /** Whether it can be read without signing in. */
  publicReading: boolean;
}

/** How many components and texts Parison's open-source notices hold. */
export interface NoticeCounts {
  /** Every component. */
  components: number;
  /** The Java libraries. */
  maven: number;
  /** The browser libraries. */
  npm: number;
  /** Fonts and data files. */
  assets: number;
  /** The libraries on the server's class path. */
  classpathArtifacts: number;
  /** Parison's own artifacts. */
  ownArtifacts: number;
  /** The distinct license texts. */
  licenses: number;
  /** The distinct notice files. */
  notices: number;
  /** The license texts taken from the canonical SPDX text, because the component shipped none. */
  canonicalTexts: number;
}

/** The overview of the legal area. */
export interface LegalOverview {
  /** The operator's published documents the reader may see; empty when the server has none. */
  documents: LegalDocumentSummary[];
  /** The counts of the open-source notices. */
  notices: NoticeCounts;
  /** The operator's contact for security matters of this server, if set. */
  securityContact?: string | null;
  /** Parison's own contact for vulnerabilities in the software. */
  parisonSecurityContact: string;
  /** Whether agents are switched on. */
  agentsEnabled: boolean;
  /** Whether someone is signed in. */
  signedIn: boolean;
  /** How many documents the signed-in person still has to agree to. */
  pendingCount: number;
}

/** A license text a component ships, by key. */
export interface ComponentText {
  /** The text's key, for {@link getLicenseText}. */
  key: string;
  /** The file it was read from; `null` for a canonical text, which comes from no file. */
  file: string | null;
  /** Where the text comes from: the component itself, or the canonical SPDX text. */
  source: string;
  /** Whether it is the license of code bundled inside the component rather than its own. */
  bundled: boolean;
}

/** A notice file a component ships, by key. */
export interface ComponentNotice {
  /** The notice's key, for {@link getNoticeText}. */
  key: string;
  /** The file it was read from. */
  file: string;
}

/** One library, font or data file Parison ships. */
export interface NoticeComponent {
  /** Its id, unique among the components. */
  id: string;
  /** `maven`, `npm` or `asset`. */
  ecosystem: string;
  /** What it is, such as `library` or `font`. */
  kind: string;
  /** Its group or scope, if any. */
  group?: string | null;
  /** Its name. */
  name: string;
  /** Its name for people. */
  displayName: string;
  /** Its version. */
  version: string;
  /** Its home page, if known. */
  url?: string | null;
  /** The license as the component declares it. */
  declaredLicense?: string | null;
  /** The SPDX ids of its license. */
  licenses: string[];
  /** The license Parison chose where the component offers several. */
  elected?: string | null;
  /** Why that license was chosen. */
  electionReason?: string | null;
  /** Its license texts. */
  licenseTexts: ComponentText[];
  /** Its notice files. */
  notices: ComponentNotice[];
  /** Its copyright lines. */
  copyright: string[];
}

/** One distinct license text, without the text. */
export interface LicenseSummary {
  /** Its key. */
  key: string;
  /** The SPDX ids it carries. */
  ids: string[];
  /** Where the text comes from. */
  source: string;
  /** The canonical source, for a canonical text. */
  canonicalSource?: string | null;
  /** The ids of the components that ship it. */
  components: string[];
}

/** One distinct license text with the text. */
export interface LicenseText extends LicenseSummary {
  /** The full text. */
  text: string;
}

/** One distinct notice file with its text. */
export interface NoticeText {
  /** Its key. */
  key: string;
  /** The ids of the components that ship it. */
  components: string[];
  /** The full text. */
  text: string;
}

/** The open-source software Parison ships. */
export interface NoticesOverview {
  /** Whether a part was left out of this build (the browser libraries, in a build without the web part). */
  partial: boolean;
  /** Why the notices are partial. */
  partialReasons: string[];
  /** The counts. */
  counts: NoticeCounts;
  /** Every component. */
  components: NoticeComponent[];
  /** Every distinct license text, without the texts. */
  licenses: LicenseSummary[];
  /** Every distinct notice file, without the texts. */
  notices: { key: string; components: string[] }[];
}

/** Parison's own notices in a language. */
export interface ParisonNotices {
  /** The language of the texts. */
  language: string;
  /** The software's name. */
  name: string;
  /** The publisher, Splatgames.de Software. */
  publisher: string;
  /** The running version. */
  version: string;
  /** Its license, as an SPDX id. */
  license: string;
  /** Its copyright line. */
  copyright: string;
  /** The key of its license text. */
  licenseKey: string;
  /** Its license text. */
  licenseText: string;
  /** Its NOTICE file. */
  notice: string;
  /** What Parison is and who publishes it. */
  about: string;
  /** Which software the notices apply to, and what a modified version has to do. */
  scope: string;
  /** How the software of others is credited. */
  thirdParty: string;
  /** Who made the artwork. */
  artwork: string;
  /** The trademark notices. */
  trademarks: string[];
}

/** The security information in a language. */
export interface SecurityInformation {
  /** The language of the text. */
  language: string;
  /** Parison's contact for vulnerabilities in the software. */
  contact: string;
  /** The publisher. */
  publisher: string;
  /** The running version. */
  version: string;
  /** How to report a vulnerability. */
  text: string;
  /** The server's security.txt. */
  securityTxt: string;
}

/** A library a module ships, as the module declares it. */
export interface ModuleThirdParty {
  /** Its name. */
  name: string;
  /** Its version, if declared. */
  version?: string | null;
  /** Its license, if declared. */
  license?: string | null;
  /** The key of its license text, for {@link getModuleLegalText}; `null` when the module ships none. */
  textKey?: string | null;
}

/** The license and notices one installed module declares. */
export interface ModuleLegalInfo {
  /** The module's id. */
  id: string;
  /** Its name. */
  name: string;
  /** Its version. */
  version: string;
  /** Whether the module declares anything at all. */
  declared: boolean;
  /** Its license, if declared. */
  license?: string | null;
  /** The key of its own license text, for {@link getModuleLegalText}; `null` when it ships none. */
  textKey?: string | null;
  /** Its copyright line, if declared. */
  copyright?: string | null;
  /** The libraries it ships. */
  thirdParty: ModuleThirdParty[];
  /** Its trademark notices. */
  trademarks: string[];
  /** Its notice, in its own language. */
  notice?: string | null;
  /** Its notice by language. */
  noticeTranslations?: Record<string, string> | null;
}

/** One license text a module ships: its own or that of a library it brings along. */
export interface ModuleLegalText {
  /** The module's name. */
  module: string;
  /** The name of what the text is the license of: the module's or the library's. */
  name: string;
  /** The version of the module or the library. */
  version: string;
  /** The license, if declared. */
  license?: string | null;
  /** The full text. */
  text: string;
}

/** How agents may process the data, as the server is set up. */
export interface AgentFacts {
  /** Whether agents are switched on. */
  agentsEnabled: boolean;
  /** Whether people may give agents connection keys. */
  connectionKeysAllowed: boolean;
  /** Whether agent programs may register themselves. */
  dynamicRegistration: boolean;
  /** The modes an agent may work in. */
  modes: string[];
  /** How long a key lives, as an ISO-8601 duration. */
  keyLifetime: string;
  /** How long an unused agent stays, as an ISO-8601 duration. */
  unusedExpiry: string;
  /** How many calls an agent may make per minute. */
  callsPerMinute: number;
  /** How many changes an agent may store per hour. */
  writesPerHour: number;
  /** How many characters one answer to an agent may hold. */
  resultCharacters: number;
  /** Whether every call is logged. */
  callLog: boolean;
}

/** A version of one of the operator's documents with its text. */
export interface LegalDocumentText {
  /** The document's slug. */
  slug: string;
  /** What kind of text it is. */
  kind: LegalDocumentKind;
  /** The version's label. */
  label: string;
  /** Whether it is the current version. */
  current: boolean;
  /** The language of the text. */
  language: string;
  /** Every language the version has. */
  languages: string[];
  /** The title. */
  title: string;
  /** A short summary, if any. */
  summary?: string | null;
  /** The text, in Markdown. */
  body: string;
  /** The text's SHA-256, sent back when agreeing. */
  sha256: string;
  /** When it applies from, if said. */
  effectiveAt?: string | null;
  /** When it was published. */
  publishedAt: string;
  /** What changed, if the operator said so. */
  changeNote?: string | null;
  /** Whether people have to agree to it. */
  needsAgreement: boolean;
}

/** One document the signed-in person still has to agree to, with the text to show. */
export interface PendingAgreement {
  /** The document's slug. */
  slug: string;
  /** What kind of text it is. */
  kind: LegalDocumentKind;
  /** The label of the version to agree to. */
  label: string;
  /** The title. */
  title: string;
  /** The language of the text. */
  language: string;
  /** A short summary, if any. */
  summary?: string | null;
  /** What changed, if the operator said so. */
  changeNote?: string | null;
  /** The text, in Markdown. */
  body: string;
  /** The text's SHA-256, sent back when agreeing. */
  sha256: string;
  /** When it applies from, if said. */
  effectiveAt?: string | null;
  /** Whether the person never agreed to this document before. */
  first: boolean;
}

/** One agreement of the signed-in person. */
export interface Agreement {
  /** The document's slug. */
  slug: string;
  /** The label agreed to. */
  label: string;
  /** The language of the text agreed to. */
  language: string;
  /** The SHA-256 of that text. */
  sha256: string;
  /** When the person agreed. */
  acceptedAt: string;
  /** Whether the agreement still counts. */
  valid: boolean;
}

/** One version of a document to agree to, as sent. */
export interface AcceptVersion {
  /** The document's slug. */
  slug: string;
  /** The label shown. */
  label: string;
  /** The SHA-256 of the text shown. */
  sha256: string;
}

/** A label that is current now, from a refused agreement. */
export interface CurrentLabel {
  /** The document's slug. */
  slug: string;
  /** The current label. */
  label: string;
}

/** One language's text of a version, in the administration. */
export interface VersionText {
  /** The language. */
  language: string;
  /** The title. */
  title: string;
  /** A short summary, if any. */
  summary?: string | null;
  /** The text, in Markdown. */
  body: string;
  /** The text's SHA-256. */
  sha256: string;
}

/** A version of a document, in the administration. */
export interface AdminVersion {
  /** The label. */
  label: string;
  /** `DRAFT` or `PUBLISHED`. */
  state: "DRAFT" | "PUBLISHED";
  /** Whether it is the current version. */
  current: boolean;
  /** What a save, a delete or a publish of the draft names as the text it saw; absent once published. */
  revision?: string | null;
  /** Whether publishing it asked everyone to agree again. */
  reagree: boolean;
  /** The agreement epoch, absent for a draft. */
  agreementEpoch?: number | null;
  /** The day it applies from as `YYYY-MM-DD`, if said. */
  effectiveAt?: string | null;
  /** The note shown to people, if any. */
  changeNote?: string | null;
  /** When the version was made. */
  createdAt: string;
  /** When it was published, absent for a draft. */
  publishedAt?: string | null;
  /** Its texts, one per language. */
  texts: VersionText[];
}

/** One of the operator's documents, in the administration. */
export interface AdminDocument {
  /** The slug. */
  slug: string;
  /** What kind of text it is. */
  kind: LegalDocumentKind;
  /** Whether people have to agree to it. */
  needsAgreement: boolean;
  /** Whether it can be read without signing in. */
  publicReading: boolean;
  /** Its place in the list. */
  position: number;
  /** The current version's label, if one is published. */
  currentLabel?: string | null;
  /** When it was made. */
  createdAt: string;
  /** Its versions, newest first. */
  versions: AdminVersion[];
}

/** A new document. */
export interface NewLegalDocument {
  /** The slug, or absent for one made from the kind. */
  slug?: string;
  /** What kind of text it is. */
  kind: LegalDocumentKind;
  /** Whether people have to agree to it. */
  needsAgreement: boolean;
  /** Whether it can be read without signing in. */
  publicReading: boolean;
}

/** A change of a document's settings. */
export interface LegalDocumentChange {
  /** The new kind. */
  kind?: LegalDocumentKind;
  /** Whether people have to agree to it. */
  needsAgreement?: boolean;
  /** Whether it can be read without signing in. */
  publicReading?: boolean;
  /** Its place in the list. */
  position?: number;
}

/** A new draft: empty, a copy of a version, or a template. */
export interface NewDraft {
  /** The label; absent for one the server suggests. */
  label?: string;
  /** The label of the version to copy. */
  copyFrom?: string;
  /** The id of the template to start from. */
  template?: string;
}

/** One language's text of a draft, as saved. */
export interface TextChange {
  /** The language. */
  language: string;
  /** The title. */
  title: string;
  /** The summary. */
  summary: string;
  /** The text, in Markdown; empty removes the language. */
  body: string;
}

/** A change of a draft. */
export interface DraftChange {
  /** The revision of the draft the change is based on. */
  revision: string;
  /** The note shown to people. */
  changeNote?: string;
  /** Every text of the draft; a language left out is removed. */
  texts?: TextChange[];
}

/** How a draft is published. */
export interface PublishRequest {
  /** The revision of the draft the person saw. */
  revision: string;
  /** Whether everyone has to agree again. */
  reagree: boolean;
  /** The day it applies from as `YYYY-MM-DD`, if said. It is only shown; it delays nothing. */
  effectiveAt?: string;
  /** Whether it becomes the current version at once. */
  makeCurrent: boolean;
}

/** One reason a draft cannot be published. */
export interface PublishError {
  /** What is wrong, such as `UNRESOLVED_PLACEHOLDER`, `EMPTY_TEXT` or `TOO_COMPLEX`. */
  code: string;
  /** The language it concerns, if any. */
  language?: string | null;
  /** A sentence that says what is wrong. */
  message: string;
}

/** One template Parison ships. */
export interface TemplateSummary {
  /** Its id. */
  id: string;
  /** What kind of text it is. */
  kind: LegalDocumentKind;
  /** Its title. */
  title: string;
  /** The languages it has. */
  languages: string[];
  /** Whether it says it is no legal advice. */
  notLegalAdvice: boolean;
}

/** One template's text in a language. */
export interface TemplateText {
  /** Its id. */
  id: string;
  /** What kind of text it is. */
  kind: LegalDocumentKind;
  /** The language. */
  language: string;
  /** Its title. */
  title: string;
  /** The text, in Markdown. */
  body: string;
  /** The placeholders it holds, which block publishing until replaced. */
  placeholders: string[];
  /** Whether it says it is no legal advice. */
  notLegalAdvice: boolean;
}

/** The settings of the legal area. */
export interface LegalSettings {
  /** Whether API tokens and agents have to agree too. */
  gateTokens: boolean;
  /** The operator's security contact, if set. */
  securityContact?: string | null;
  /** The language shown where a document lacks the reader's. */
  fallbackLanguage: string;
}

/** A change of the legal settings; absent values stay. */
export interface LegalSettingsChange {
  /** Whether API tokens and agents have to agree too. */
  gateTokens?: boolean;
  /** The operator's security contact; empty removes it. */
  securityContact?: string;
  /** The fallback language. */
  fallbackLanguage?: string;
}

/** Who agreed to a version of a document. */
export interface Agreed {
  /** The login name. */
  username: string;
  /** The name shown. */
  displayName: string;
  /** The label agreed to, which may be an earlier one that still counts. */
  label: string;
  /** The language of the text agreed to. */
  language: string;
  /** The SHA-256 of that text. */
  sha256: string;
  /** When. */
  acceptedAt: string;
}

/** Who agreed to a version of a document, and who not yet. */
export interface DocumentAgreements {
  /** The document's slug. */
  slug: string;
  /** The version's label. */
  label: string;
  /** Who agreed. */
  agreed: Agreed[];
  /** Who has not agreed yet. */
  pending: { username: string; displayName: string }[];
}

/**
 * Loads the overview of the legal area.
 *
 * @param language - the reader's language
 * @returns the overview
 */
export function getLegalOverview(language: string): Promise<LegalOverview> {
  return request<LegalOverview>("GET", legalKeys.overview(language));
}

/**
 * Loads the open-source software Parison ships, without texts.
 *
 * @returns the notices
 */
export function getNotices(): Promise<NoticesOverview> {
  return request<NoticesOverview>("GET", legalKeys.notices);
}

/**
 * Loads one license text.
 *
 * @param key - its key
 * @returns the text
 */
export function getLicenseText(key: string): Promise<LicenseText> {
  return request<LicenseText>("GET", legalKeys.license(key));
}

/**
 * Loads one notice file.
 *
 * @param key - its key
 * @returns the text
 */
export function getNoticeText(key: string): Promise<NoticeText> {
  return request<NoticeText>("GET", legalKeys.notice(key));
}

/**
 * Loads Parison's own notices.
 *
 * @param language - the reader's language
 * @returns the notices
 */
export function getParisonNotices(language: string): Promise<ParisonNotices> {
  return request<ParisonNotices>("GET", legalKeys.parison(language));
}

/**
 * Loads the security information.
 *
 * @param language - the reader's language
 * @returns the information
 */
export function getSecurityInformation(language: string): Promise<SecurityInformation> {
  return request<SecurityInformation>("GET", legalKeys.security(language));
}

/**
 * Loads what the installed modules declare.
 *
 * @returns one entry per module
 */
export function getModuleLegal(): Promise<ModuleLegalInfo[]> {
  return request<ModuleLegalInfo[]>("GET", legalKeys.modules);
}

/**
 * Loads one license text a module ships.
 *
 * @param module - the module's id
 * @param key - the text's key
 * @returns the text and what it is the license of
 */
export function getModuleLegalText(module: string, key: string): Promise<ModuleLegalText> {
  return request<ModuleLegalText>("GET", legalKeys.moduleText(module, key));
}

/**
 * Loads how agents may process the data.
 *
 * @returns the facts
 */
export function getAgentFacts(): Promise<AgentFacts> {
  return request<AgentFacts>("GET", legalKeys.agents);
}

/**
 * Loads the current version of one of the operator's documents.
 *
 * @param slug - the document's slug
 * @param language - the reader's language
 * @returns the text
 */
export function getLegalDocument(slug: string, language: string): Promise<LegalDocumentText> {
  return request<LegalDocumentText>("GET", legalKeys.document(slug, language));
}

/**
 * Loads what the signed-in person agreed to.
 *
 * @returns the agreements
 */
export async function getMyAgreements(): Promise<Agreement[]> {
  return (await request<{ agreements: Agreement[] }>("GET", legalKeys.agreements)).agreements;
}

/**
 * Loads what the signed-in person still has to agree to, with the texts to show.
 *
 * @param language - the reader's language
 * @returns the pending documents; empty when nothing is asked
 */
export async function getPendingAgreements(language: string): Promise<PendingAgreement[]> {
  return (await request<{ pending: PendingAgreement[] }>("GET", `${legalKeys.agreements}/pending?language=${encodeURIComponent(language)}`)).pending;
}

/**
 * Agrees to the versions shown. All or nothing: a version that is no longer current, or a text that changed, refuses
 * the whole agreement with `409` and the problem type `legal-stale`, whose `current` names the current labels.
 *
 * @param versions - the versions with the hashes of the texts shown
 * @returns the person's agreements afterwards
 */
export async function acceptAgreements(versions: readonly AcceptVersion[]): Promise<Agreement[]> {
  return (await request<{ agreements: Agreement[] }>("POST", legalKeys.agreements, { versions })).agreements;
}

/**
 * Loads the operator's documents with all their versions.
 *
 * @returns the documents
 */
export async function getAdminDocuments(): Promise<AdminDocument[]> {
  return (await request<{ documents: AdminDocument[] }>("GET", legalKeys.adminDocuments)).documents;
}

/**
 * Makes a document.
 *
 * @param document - the new document
 * @returns the document
 */
export function createLegalDocument(document: NewLegalDocument): Promise<AdminDocument> {
  return request<AdminDocument>("POST", legalKeys.adminDocuments, document);
}

/**
 * Changes a document's settings.
 *
 * @param slug - the document's slug
 * @param change - the change
 * @returns the document afterwards
 */
export function changeLegalDocument(slug: string, change: LegalDocumentChange): Promise<AdminDocument> {
  return request<AdminDocument>("PATCH", `${legalKeys.adminDocuments}/${encodeURIComponent(slug)}`, change);
}

/**
 * Deletes a document that was never published, unless its drafts are not exactly the ones named: somebody saved, made
 * or deleted one since. That is refused with `409` and the problem type `legal-draft-stale`.
 *
 * @param slug - the document's slug
 * @param revisions - the revisions of all its drafts as the person saw them
 * @returns once deleted
 */
export async function deleteLegalDocument(slug: string, revisions: readonly string[]): Promise<void> {
  const query = new URLSearchParams(revisions.map((revision) => ["revision", revision])).toString();
  await request<undefined>("DELETE", `${legalKeys.adminDocuments}/${encodeURIComponent(slug)}${query === "" ? "" : `?${query}`}`);
}

/**
 * Makes a draft of a document.
 *
 * @param slug - the document's slug
 * @param draft - how the draft starts
 * @returns the draft
 */
export function createDraft(slug: string, draft: NewDraft): Promise<AdminVersion> {
  return request<AdminVersion>("POST", `${legalKeys.adminDocuments}/${encodeURIComponent(slug)}/versions`, draft);
}

/**
 * Saves a draft. When somebody else saved or published it since the revision named, it is refused with `409` and the
 * problem type `legal-draft-stale`, whose `current` is the version as it is now.
 *
 * @param slug - the document's slug
 * @param label - the draft's label
 * @param change - the change
 * @returns the draft afterwards
 */
export function saveDraft(slug: string, label: string, change: DraftChange): Promise<AdminVersion> {
  return request<AdminVersion>("PUT", `${legalKeys.adminDocuments}/${encodeURIComponent(slug)}/versions/${encodeURIComponent(label)}`, change);
}

/**
 * Deletes a draft, unless somebody else saved it since the revision named; that is refused as for {@link saveDraft}.
 *
 * @param slug - the document's slug
 * @param label - the draft's label
 * @param revision - the revision the person saw
 * @returns once deleted
 */
export async function deleteDraft(slug: string, label: string, revision: string): Promise<void> {
  await request<undefined>("DELETE", `${legalKeys.adminDocuments}/${encodeURIComponent(slug)}/versions/${encodeURIComponent(label)}?revision=${encodeURIComponent(revision)}`);
}

/**
 * Publishes a draft. A draft that cannot be published yet is refused with `422` and the problem type
 * `legal-publish-invalid`, whose `errors` name each problem; one somebody else changed is refused as for {@link saveDraft}.
 *
 * @param slug - the document's slug
 * @param label - the draft's label
 * @param publish - how it is published
 * @returns the published version
 */
export function publishDraft(slug: string, label: string, publish: PublishRequest): Promise<AdminVersion> {
  return request<AdminVersion>("POST", `${legalKeys.adminDocuments}/${encodeURIComponent(slug)}/versions/${encodeURIComponent(label)}/publish`, publish);
}

/**
 * Makes a published version the current one.
 *
 * @param slug - the document's slug
 * @param label - the version's label
 * @returns the document afterwards
 */
export function makeVersionCurrent(slug: string, label: string): Promise<AdminDocument> {
  return request<AdminDocument>("POST", `${legalKeys.adminDocuments}/${encodeURIComponent(slug)}/versions/${encodeURIComponent(label)}/current`);
}

/**
 * Loads the templates Parison ships.
 *
 * @returns the templates
 */
export async function getTemplates(): Promise<TemplateSummary[]> {
  return (await request<{ templates: TemplateSummary[] }>("GET", legalKeys.templates)).templates;
}

/**
 * Loads one template's text.
 *
 * @param id - the template's id
 * @param language - the language
 * @returns the text
 */
export function getTemplate(id: string, language: string): Promise<TemplateText> {
  return request<TemplateText>("GET", `${legalKeys.templates}/${encodeURIComponent(id)}?language=${encodeURIComponent(language)}`);
}

/**
 * Loads the settings of the legal area.
 *
 * @returns the settings
 */
export function getLegalSettings(): Promise<LegalSettings> {
  return request<LegalSettings>("GET", legalKeys.settings);
}

/**
 * Changes the settings of the legal area: a sensitive change an administrator may have to confirm first.
 *
 * @param change - the change
 * @returns the settings afterwards
 */
export function changeLegalSettings(change: LegalSettingsChange): Promise<LegalSettings> {
  return request<LegalSettings>("PATCH", legalKeys.settings, change);
}

/**
 * Loads who agreed to a version of a document, and who not yet.
 *
 * @param slug - the document's slug
 * @param label - the version's label
 * @returns the agreements
 */
export function getDocumentAgreements(slug: string, label: string): Promise<DocumentAgreements> {
  return request<DocumentAgreements>("GET", `${legalKeys.documentAgreements(slug, label)}&format=json`);
}

/**
 * Loads who agreed to a version of a document and who not yet, as a CSV file for a spreadsheet.
 *
 * @param slug - the document's slug
 * @param label - the version's label
 * @returns the CSV text
 */
export function getDocumentAgreementsCsv(slug: string, label: string): Promise<string> {
  return requestText(`${legalKeys.documentAgreements(slug, label)}&format=csv`, "text/csv");
}
