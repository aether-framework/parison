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
 * What the explorer shows, worked out without React: the tree of a project's content areas and documents, the one
 * marker of each document's most urgent open work, and which areas start open for the person.
 *
 * @remarks
 * Everything here treats every module alike. Names come from what the modules declare, markers from their work
 * queues and progress facets, and the open areas from the person's setup.
 *
 * @packageDocumentation
 */

import type { Folder } from "../../api/folders.ts";
import { pickLocalized, type DocumentSummary, type ModuleInfo, type ProgressFacet, type ProgressState, type WorkQueueInfo } from "../../api/types.ts";
import type { ProjectFile } from "../../api/files.ts";
import { documentTitle, moduleName } from "../../lib/moduleNames.ts";
import { hiddenQueues, type Setup } from "../../modules/runtime/setup.ts";

/**
 * One node of the project tree: a folder, a document, the line that counts what a lens leaves out of a folder, or, in
 * the grouping by type, a content area or a document type inside an area.
 */
export interface TreeNode {
  /**
   * The node's key, unique in the tree: `f:<folder id>`, `d:<document id>`, `k:<file id>`, `o:<folder id>`
   * (`o:` at the top), or `m:<module>` and `t:<module>:<type>` in the grouping by type.
   */
  readonly key: string;
  /** What the node stands for; a `file` is a file the project keeps as it was brought in, not a document. */
  readonly kind: "folder" | "document" | "file" | "others" | "module" | "type";
  /**
   * The name shown: the folder's or the document's name, the module's or the type's name in the interface language;
   * empty for `others`, whose words come from {@link TreeNode.others}.
   */
  readonly label: string;
  /** How deep the node sits, from 1. */
  readonly level: number;
  /** The key of the node it sits in; absent at the top. */
  readonly parent?: string;
  /** Whether the node has children. */
  readonly branch: boolean;
  /** The module the node belongs to; absent for folders and `others`. */
  readonly module?: string;
  /** The document type, for type and document nodes. */
  readonly type?: string;
  /** The document, for document nodes. */
  readonly document?: DocumentSummary;
  /** The folder, for folder nodes. */
  readonly folder?: Folder;
  /** The file, for file nodes. */
  readonly file?: ProjectFile;
  /** How many documents a lens leaves out here, for `others` nodes. */
  readonly others?: number;
  /** How many files a lens leaves out here, for `others` nodes; absent for none. */
  readonly otherFiles?: number;
}

/**
 * The open states a marker can show, the most urgent first.
 */
export const MARKER_ORDER: readonly ProgressState[] = Object.freeze(["PROBLEM", "ATTENTION", "MISSING", "IN_PROGRESS"] as const);

/**
 * The one mark of a document or an area at the end of its row.
 */
export type Marker =
  | {
      /** Open work: the most urgent state that has any, with its count. */
      readonly kind: "open";
      /** The state. */
      readonly state: ProgressState;
      /** How many pieces of work are in the state. */
      readonly count: number;
      /** The module's name for that work when one queue holds all of it, else `null` for the generic word. */
      readonly label: string | null;
    }
  | {
      /** Nothing open and the progress complete: the quiet done check. */
      readonly kind: "done";
    }
  | {
      /**
       * How far the document is, for a person who reads the project and works on nothing: the done check once
       * complete, else the share done.
       */
      readonly kind: "progress";
      /** How many pieces are done. */
      readonly done: number;
      /** How many pieces there are; more than 0. */
      readonly total: number;
    };

/**
 * What a marker is worked out from, beside the document itself.
 */
export interface MarkerContext {
  /** The person's language focus, a BCP 47 tag, or `null` to count every language. */
  readonly focus: string | null;
  /** The setup, or `null` while it is not known; only queues it lists first count once the person chose activities. */
  readonly setup: Setup | null;
  /** The installed modules, for the queues each document type declares. */
  readonly modules: readonly ModuleInfo[] | undefined;
  /** The interface language, for the queues' names. */
  readonly language: string;
  /**
   * The modules the project has turned on. A document of any other module is kept read only and asks nothing of
   * anyone, so it shows no marker.
   */
  readonly enabled: readonly string[];
}

/**
 * Builds the tree of a project: its content areas in the order the project enabled them, below each the document
 * types as folders when the module has more than one, and the documents sorted by name.
 *
 * @remarks
 * An area is named by its module's display name in the interface language, a type folder by the type's display name;
 * a document by the name people read for it ({@link documentTitle});
 * a module that is no longer installed keeps the name the server remembers it gave itself ({@link moduleName}). A
 * content area with nothing in it has no expander.
 *
 * @param projectModules - the module ids the project enables, in its order
 * @param documents - the project's documents
 * @param modules - the installed modules, once known
 * @param language - the interface language
 * @returns the nodes in tree order, regardless of what is collapsed
 */
export function buildTree(
  projectModules: readonly string[],
  documents: readonly DocumentSummary[],
  modules: readonly ModuleInfo[] | undefined,
  language: string,
): TreeNode[] {
  const nodes: TreeNode[] = [];
  const moduleIds = [...projectModules, ...documents.map((document) => document.module)].filter((id, index, all) => all.indexOf(id) === index);
  const collator = new Intl.Collator(language, { numeric: true, sensitivity: "base" });
  const titleOf = (document: DocumentSummary): string => documentTitle(document, modules, language);
  for (const moduleId of moduleIds) {
    const info = modules?.find((module) => module.id === moduleId);
    const own = documents.filter((document) => document.module === moduleId).sort((a, b) => collator.compare(titleOf(a), titleOf(b)));
    const declared = info?.documents.map((type) => type.name) ?? [];
    const types = [...declared, ...own.map((document) => document.type)].filter((type, index, all) => all.indexOf(type) === index);
    const moduleKey = `m:${moduleId}`;
    const name = moduleName(modules, moduleId, language);
    nodes.push({ key: moduleKey, kind: "module", label: name, level: 1, branch: own.length > 0, module: moduleId });
    if (types.length > 1) {
      for (const type of types) {
        const ofType = own.filter((document) => document.type === type);
        const typeInfo = info?.documents.find((candidate) => candidate.name === type);
        const typeKey = `t:${moduleId}:${type}`;
        const typeLabel = typeInfo?.displayName === undefined ? type : pickLocalized(typeInfo.displayName, language);
        nodes.push({ key: typeKey, kind: "type", label: typeLabel, level: 2, parent: moduleKey, branch: ofType.length > 0, module: moduleId, type });
        for (const document of ofType) {
          nodes.push({ key: `d:${document.id}`, kind: "document", label: titleOf(document), level: 3, parent: typeKey, branch: false, module: moduleId, type, document });
        }
      }
    } else {
      for (const document of own) {
        nodes.push({ key: `d:${document.id}`, kind: "document", label: titleOf(document), level: 2, parent: moduleKey, branch: false, module: moduleId, type: document.type, document });
      }
    }
  }
  return nodes;
}

/**
 * Tells whether a scoped count or facet lies within the person's language focus.
 *
 * @param scope - the scope, or `undefined` for work that belongs to the whole document
 * @param focus - the language focus, or `null` for every language
 * @returns `true` when it counts for the person
 */
function inFocus(scope: { readonly kind: "LANGUAGE" | "PLAIN"; readonly id: string } | undefined, focus: string | null): boolean {
  return focus === null || scope === undefined || scope.kind !== "LANGUAGE" || scope.id.toLowerCase() === focus.toLowerCase();
}

/**
 * Folds a state the server sent into one the marker knows: a state from a newer server reads like `ATTENTION`.
 *
 * @param state - the state as sent
 * @returns the state
 */
function knownState(state: string): ProgressState {
  return (["MISSING", "IN_PROGRESS", "ATTENTION", "PROBLEM", "DONE"] as const).find((known) => known === state) ?? "ATTENTION";
}

/**
 * Works out the marker of one document: the most urgent state of its open work within the person's focus, with its
 * count.
 *
 * @remarks
 * - Open work comes from the document's work counts: only queues its type declares, only scopes in the language focus
 *   (work without a language scope always counts), and once the person chose activities only the queues their setup
 *   lists first. A queue exclusive to activities the person did not choose never counts. The states rank `PROBLEM`,
 *   `ATTENTION`, `MISSING`, `IN_PROGRESS`.
 * - A document with no counts of declared queues falls back to its progress facets' breakdowns, the same way; a facet
 *   without a breakdown counts what is not done as `MISSING`.
 * - Nothing open, and every facet in focus complete: the done check. Nothing open and no progress: no marker.
 * - A document of a module the project turned off is kept read only: no one can work on it, so it has no marker.
 *
 * @example
 * ```ts
 * documentMarker(document, { focus: "ja", setup, modules, language: "en", enabled: project.modules });
 * // { kind: "open", state: "PROBLEM", count: 2, label: "Problems" }
 * ```
 *
 * @param document - the document
 * @param context - the focus, the setup, the installed modules and the interface language
 * @returns the marker, or `null` for none
 */
export function documentMarker(document: DocumentSummary, context: MarkerContext): Marker | null {
  if (!context.enabled.includes(document.module)) {
    return null;
  }
  const declared: readonly WorkQueueInfo[] =
    context.modules?.find((module) => module.id === document.module)?.documents.find((type) => type.name === document.type)?.queues ?? [];
  // A queue the person never sees is no work of theirs, not even under other work.
  const hidden = hiddenQueues(context.setup, document.module, document.type);
  const chosen = context.setup?.configured === true
    ? new Set(context.setup.queues.filter((queue) => queue.chosen && queue.module === document.module && queue.type === document.type).map((queue) => queue.queue))
    : null;
  const counts = new Map<ProgressState, { count: number; queues: Set<string> }>();
  const add = (state: ProgressState, count: number, queue: string | null): void => {
    if (state === "DONE" || !Number.isFinite(count) || count <= 0) {
      return;
    }
    const entry = counts.get(state) ?? { count: 0, queues: new Set<string>() };
    entry.count += count;
    entry.queues.add(queue ?? "");
    counts.set(state, entry);
  };
  // Counts of queues the type does not declare (stored by an older version of the module, say) are no work.
  const work = document.work.filter((count) => declared.some((candidate) => candidate.id === count.queue));
  for (const count of work) {
    const queue = declared.find((candidate) => candidate.id === count.queue);
    if (queue === undefined || hidden.has(queue.id) || (chosen !== null && !chosen.has(queue.id)) || !inFocus(count.scope, context.focus)) {
      continue;
    }
    add(knownState(queue.state), count.count, queue.id);
  }
  const facets = document.progress.filter((facet) => inFocus(facet, context.focus));
  if (work.length === 0) {
    for (const facet of facets) {
      if (facet.breakdown === undefined) {
        // Only how much is done is known; the rest is not done yet, which is what "missing" says.
        add("MISSING", facet.total - facet.done, null);
      } else {
        for (const [state, count] of Object.entries(facet.breakdown)) {
          add(knownState(state), count, null);
        }
      }
    }
  }
  for (const state of MARKER_ORDER) {
    const entry = counts.get(state);
    if (entry !== undefined) {
      const [only] = [...entry.queues];
      const queue = entry.queues.size === 1 && only !== undefined && only !== "" ? declared.find((candidate) => candidate.id === only) : undefined;
      return { kind: "open", state, count: entry.count, label: queue === undefined ? null : pickLocalized(queue.name, context.language) };
    }
  }
  if (facets.length > 0 && facets.every((facet) => facet.total > 0 && facet.done >= facet.total)) {
    return { kind: "done" };
  }
  return null;
}

/**
 * The progress facets that say how far a document is for a person: its facet in the language focus when it has one,
 * else all of them, so a document in several languages reads as one share.
 *
 * @param facets - the document's progress facets
 * @param focus - the language focus, or `null`
 * @returns the facets to sum
 */
export function shownFacets(facets: readonly ProgressFacet[], focus: string | null): readonly ProgressFacet[] {
  const focused = focus === null ? [] : facets.filter((facet) => facet.kind === "LANGUAGE" && facet.id.toLowerCase() === focus.toLowerCase());
  return focused.length > 0 ? focused : facets;
}

/**
 * Works out the marker of one document for a person who reads the project and works on nothing: how far it is in
 * their language focus, never its open work.
 *
 * @remarks
 * The share is summed over {@link shownFacets}, the same as the start page's status overview, so both say the same.
 * A document that reports no progress, or belongs to a module the project turned off, has no marker.
 *
 * @example
 * ```ts
 * progressMarker(document, "de", project.modules); // { kind: "progress", done: 140, total: 212 }
 * ```
 *
 * @param document - the document
 * @param focus - the language focus, or `null`
 * @param enabled - the modules the project has turned on
 * @returns the marker, or `null` for none
 */
export function progressMarker(document: DocumentSummary, focus: string | null, enabled: readonly string[]): Marker | null {
  if (!enabled.includes(document.module)) {
    return null;
  }
  const facets = shownFacets(document.progress, focus);
  const total = facets.reduce((sum, facet) => sum + Math.max(0, facet.total), 0);
  if (total === 0) {
    return null;
  }
  const done = facets.reduce((sum, facet) => sum + Math.max(0, Math.min(facet.done, facet.total)), 0);
  return { kind: "progress", done, total };
}

/**
 * Says how much of something is done as a percentage in the interface language.
 *
 * @remarks
 * Rounding never says "100 %" while something is left, nor "0 %" once something is done.
 *
 * @example
 * ```ts
 * donePercent(211, 212, "de"); // "99 %"
 * ```
 *
 * @param done - how many pieces are done
 * @param total - how many pieces there are
 * @param language - the interface language, a BCP 47 tag
 * @returns the percentage
 */
export function donePercent(done: number, total: number, language: string): string {
  const share = total <= 0 || done >= total ? 1 : Math.min(0.99, Math.max(done > 0 ? 0.01 : 0, done / total));
  return new Intl.NumberFormat(language, { style: "percent", maximumFractionDigits: 0 }).format(share);
}

/**
 * Sums the markers of the documents in an area into the area's own: the most urgent state among them, with the sum
 * of the counts in that state, or the done check when every document is done. For a reader the area's marker is the
 * share done over its documents' progress markers.
 *
 * @param markers - the markers of the area's documents, `null` for those without one
 * @returns the area's marker, or `null`
 */
export function areaMarker(markers: readonly (Marker | null)[]): Marker | null {
  const progress = markers.filter((marker): marker is Extract<Marker, { kind: "progress" }> => marker?.kind === "progress");
  if (progress.length > 0) {
    return { kind: "progress", done: progress.reduce((sum, marker) => sum + marker.done, 0), total: progress.reduce((sum, marker) => sum + marker.total, 0) };
  }
  for (const state of MARKER_ORDER) {
    const open = markers.filter((marker): marker is Extract<Marker, { kind: "open" }> => marker?.kind === "open" && marker.state === state);
    if (open.length > 0) {
      const labels = new Set(open.map((marker) => marker.label));
      const [label] = [...labels];
      return { kind: "open", state, count: open.reduce((sum, marker) => sum + marker.count, 0), label: labels.size === 1 ? (label ?? null) : null };
    }
  }
  return markers.length > 0 && markers.every((marker) => marker?.kind === "done") ? { kind: "done" } : null;
}

/**
 * The facets of a document as its tooltip lists them: those in the language focus first, then the others, each once.
 *
 * @param facets - the document's progress facets
 * @param focus - the language focus, or `null`
 * @returns the facets in order
 */
export function orderedFacets(facets: readonly ProgressFacet[], focus: string | null): ProgressFacet[] {
  const first = focus === null ? [] : facets.filter((facet) => facet.kind === "LANGUAGE" && facet.id.toLowerCase() === focus.toLowerCase());
  return [...first, ...facets.filter((facet) => !first.includes(facet))];
}

/**
 * Tells whether any document of the project reports work or progress per language, which is when a language focus
 * means something and the explorer offers to choose one.
 *
 * @param documents - the project's documents
 * @returns `true` when some document has a language facet or a count scoped to a language
 */
export function reportsLanguages(documents: readonly DocumentSummary[]): boolean {
  return documents.some(
    (document) =>
      document.progress.some((facet) => facet.kind === "LANGUAGE") || document.work.some((count) => count.scope?.kind === "LANGUAGE"),
  );
}

/**
 * The languages the project's documents report, in the order they first appear, each once.
 *
 * @param documents - the project's documents
 * @returns the BCP 47 tags
 */
export function reportedLanguages(documents: readonly DocumentSummary[]): string[] {
  const found: string[] = [];
  for (const document of documents) {
    const tags = [
      ...document.progress.filter((facet) => facet.kind === "LANGUAGE").map((facet) => facet.id),
      ...document.work.flatMap((count) => (count.scope?.kind === "LANGUAGE" ? [count.scope.id] : [])),
    ];
    for (const tag of tags) {
      if (!found.some((known) => known.toLowerCase() === tag.toLowerCase())) {
        found.push(tag);
      }
    }
  }
  return found;
}

/**
 * A short fingerprint of the open areas a setup asks for, so the explorer can tell when the setup changed and opens
 * the areas afresh.
 *
 * @param setup - the setup, or `null` while it is not known
 * @returns `all` without a choice, else the areas joined in order
 */
export function setupSignature(setup: Setup | null): string {
  if (setup?.openAreas === null || setup?.openAreas === undefined) {
    return "all";
  }
  return setup.openAreas.map((area) => `${area.module}:${area.type}`).join(",");
}

/**
 * Works out which branches start collapsed for a setup: every content area and type folder outside the person's open
 * areas. Without a setup, or without a choice of activities, everything starts open.
 *
 * @example
 * ```ts
 * collapsedFor(nodes, setup); // Set { "m:acme.tilemap" } when the person only chose another module's activities
 * ```
 *
 * @param nodes - the tree
 * @param setup - the setup, or `null`
 * @returns the keys of the branches to collapse
 */
export function collapsedFor(nodes: readonly TreeNode[], setup: Setup | null): Set<string> {
  const collapsed = new Set<string>();
  const open = setup?.openAreas;
  if (open === null || open === undefined) {
    return collapsed;
  }
  const opens = (module: string, type?: string): boolean => open.some((area) => area.module === module && (type === undefined || area.type === type));
  for (const node of nodes) {
    if (node.kind === "module" && node.branch && !opens(node.module ?? "")) {
      collapsed.add(node.key);
    } else if (node.kind === "type" && node.branch && !opens(node.module ?? "", node.type)) {
      collapsed.add(node.key);
    }
  }
  return collapsed;
}

/**
 * The collapsed branches of a project as this browser remembers them, with the setup they were derived from.
 */
export interface StoredCollapse {
  /** The {@link setupSignature} the branches were last opened for. */
  readonly setup: string;
  /** The keys of the collapsed branches. */
  readonly collapsed: readonly string[];
}

/**
 * Reads what this browser remembers of a project's collapsed branches, in either of the forms it has been stored in.
 *
 * @remarks
 * An older form, a plain list of keys, was written before the explorer knew setups; it reads as remembered for "all".
 *
 * @param raw - the stored text, or `null`
 * @returns what was stored, or `null` when nothing readable was
 */
export function parseCollapse(raw: string | null): StoredCollapse | null {
  if (raw === null) {
    return null;
  }
  try {
    const value: unknown = JSON.parse(raw);
    if (Array.isArray(value)) {
      return { setup: "all", collapsed: value.filter((key): key is string => typeof key === "string") };
    }
    if (typeof value === "object" && value !== null) {
      const { setup, collapsed } = value as { setup?: unknown; collapsed?: unknown };
      if (typeof setup === "string" && Array.isArray(collapsed)) {
        return { setup, collapsed: collapsed.filter((key): key is string => typeof key === "string") };
      }
    }
  } catch {
    // Unreadable storage counts as nothing stored.
  }
  return null;
}
