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
 * The speakers other modules offer and the names of the documents strings belong to, for the grid and the panel.
 *
 * @remarks
 * Modules fill `core.translation/speaker-field@1` with documents that can say a line, such as characters. One hidden
 * component per source runs its `useSpeakers` hook in the contributor's scope and reports the choices up; the editor
 * puts them, with the names of the project's documents, into a context that the grid's cells and the panel read, so
 * a renamed character shows by its new name at once without the rows rendering again by themselves.
 *
 * @packageDocumentation
 */

import { createContext, useContext, useEffect, useLayoutEffect, useMemo, useState } from "react";
import type { ComponentType, ReactElement, ReactNode } from "react";

import { ContributionOutlet, useModule, useProjectWork, useSlot } from "@parison/module-sdk";

import type { SpeakerChoice, SpeakerField, SpeakerFieldImplementation } from "../api.ts";
import { messages } from "../messages.ts";
import { ownerOf, speakerRefOf } from "../table.ts";
import type { EntryOwner, TranslationEntry } from "../table.ts";

/** A speaker the field offers, with the module that offers it. */
export interface SpeakerOption {
  /** The id of the document. */
  readonly id: string;
  /** Its name as the module gives it now. */
  readonly name: string;
  /** The words that tell it apart, or `null`. */
  readonly detail: string | null;
  /** The name of the module that offers it. */
  readonly module: string;
}

/** What the editor knows about speakers and owners. */
export interface Speakers {
  /** Whether a module offers speakers, so the speaker field becomes a list to pick from. */
  readonly offered: boolean;
  /** The speakers, by the order of their modules, then as each module gives them. */
  readonly choices: readonly SpeakerOption[];
  /** The speakers by document id. */
  readonly byId: ReadonlyMap<string, SpeakerOption>;
  /** The names of the project's documents by id, as the project lists them. */
  readonly documentNames: ReadonlyMap<string, string>;
}

/** The context the editor provides; empty outside it. */
const SpeakersContext = createContext<Speakers>({ offered: false, choices: [], byId: new Map(), documentNames: new Map() });

/** The properties of the component that runs a source's hook. */
interface SourceProps {
  /**
   * Receives the source's choices whenever they change.
   *
   * @param choices - the choices
   */
  readonly report: (choices: readonly SpeakerChoice[]) => void;
}

/** The loaded code of every source, by its contribution's value: loaded once. */
const implementations = new WeakMap<SpeakerField, Promise<SpeakerFieldImplementation>>();

/** The source component of every loaded source. */
const sources = new WeakMap<SpeakerFieldImplementation, ComponentType<SourceProps>>();

/** The load function each outlet gets, per source: the same function every time, so the outlet loads once. */
const loaders = new WeakMap<SpeakerField, () => Promise<ComponentType<SourceProps>>>();

/**
 * Does nothing; stands in for a callback of a source that just appeared.
 *
 * @returns nothing
 */
const noop = (): void => undefined;

/**
 * Returns the component that runs a source's hook and reports its choices; it renders nothing.
 *
 * @param implementation - the source's code
 * @returns the component
 */
function sourceOf(implementation: SpeakerFieldImplementation): ComponentType<SourceProps> {
  let known = sources.get(implementation);
  if (known === undefined) {
    const Source = ({ report }: SourceProps): null => {
      const choices = implementation.useSpeakers();
      useLayoutEffect(() => report(choices), [report, choices]);
      return null;
    };
    known = Source;
    sources.set(implementation, known);
  }
  return known;
}

/**
 * Returns the load function of a source's outlet.
 *
 * @param field - the contribution's value
 * @returns the loader of the source component
 */
function loaderOf(field: SpeakerField): () => Promise<ComponentType<SourceProps>> {
  let known = loaders.get(field);
  if (known === undefined) {
    known = async () => {
      let code = implementations.get(field);
      if (code === undefined) {
        code = field.load();
        // A failed load is tried again when the editor opens next.
        code.catch(() => implementations.delete(field));
        implementations.set(field, code);
      }
      return sourceOf(await code);
    };
    loaders.set(field, known);
  }
  return known;
}

/**
 * Tells its owner, once, that the outlet it stands in for failed.
 *
 * @param props - what to call
 * @returns nothing
 */
function Failed({ onFail }: { readonly onFail: () => void }): null {
  useEffect(() => onFail(), [onFail]);
  return null;
}

/**
 * Keeps only the choices a speaker can be: a document id and a name that is not blank; the first of a document wins.
 *
 * @param choices - what a source reported
 * @param seen - the ids already taken by an earlier source
 * @returns the usable choices
 */
function usable(choices: readonly SpeakerChoice[], seen: Set<string>): readonly SpeakerChoice[] {
  const kept: SpeakerChoice[] = [];
  for (const choice of Array.isArray(choices) ? choices : []) {
    if (typeof choice?.id !== "string" || typeof choice.name !== "string" || choice.name.trim() === "" || seen.has(choice.id)) {
      continue;
    }
    seen.add(choice.id);
    kept.push(choice);
  }
  return kept;
}

/**
 * The speakers and document names of the editor, and the hidden components that gather them.
 */
export interface SpeakerDirectory {
  /** What the grid and the panel read; put it in {@link SpeakersProvider}. */
  readonly speakers: Speakers;
  /** The hidden components that run each source's hook; render them once, anywhere inside the view. */
  readonly sources: ReactElement;
}

/**
 * Gathers the speakers other modules offer and the names of the project's documents.
 *
 * @remarks
 * A source that fails to load or throws is left out for the session; the field then works with typed names as before.
 *
 * @returns the directory
 */
export function useSpeakerDirectory(): SpeakerDirectory {
  const contributions = useSlot("core.translation/speaker-field@1");
  const work = useProjectWork();
  const [reported, setReported] = useState<ReadonlyMap<string, readonly SpeakerChoice[]>>(new Map());
  const [failed, setFailed] = useState<ReadonlySet<string>>(new Set());
  const keyList = contributions.map((each) => each.key).join("\u0000");
  // One reporter and one failure callback per source, the same functions while the sources stay.
  const callbacks = useMemo(() => {
    const made = new Map<string, { readonly report: (choices: readonly SpeakerChoice[]) => void; readonly fail: () => void }>();
    for (const key of keyList === "" ? [] : keyList.split("\u0000")) {
      made.set(key, {
        report: (choices) => setReported((current) => (Object.is(current.get(key), choices) ? current : new Map(current).set(key, choices))),
        fail: () => setFailed((current) => (current.has(key) ? current : new Set([...current, key]))),
      });
    }
    return made;
  }, [keyList]);

  const documents = work.documents;
  const speakers = useMemo((): Speakers => {
    const live = contributions.filter((each) => !failed.has(each.key));
    const seen = new Set<string>();
    const choices: SpeakerOption[] = [];
    for (const contribution of live) {
      for (const choice of usable(reported.get(contribution.key) ?? [], seen)) {
        choices.push({ id: choice.id, name: choice.name.trim(), detail: choice.detail?.trim() || null, module: contribution.module.displayName });
      }
    }
    const documentNames = new Map<string, string>();
    for (const document of documents) {
      documentNames.set(document.id, document.name);
    }
    return { offered: live.length > 0, choices, byId: new Map(choices.map((each) => [each.id, each])), documentNames };
  }, [contributions, failed, reported, documents]);

  const sourceElements = (
    <div hidden>
      {contributions.map((contribution) =>
        failed.has(contribution.key) ? null : (
          <ContributionOutlet
            key={contribution.key}
            contribution={contribution}
            load={loaderOf(contribution.value)}
            props={{ report: callbacks.get(contribution.key)?.report ?? noop }}
            fallback={<Failed onFail={callbacks.get(contribution.key)?.fail ?? noop} />}
          />
        ),
      )}
    </div>
  );
  return { speakers, sources: sourceElements };
}

/**
 * Gives the grid and the panel the editor's speakers and document names.
 *
 * @param props - the speakers and what they reach
 * @returns the provider
 */
export function SpeakersProvider(props: { readonly value: Speakers; readonly children: ReactNode }): ReactElement {
  return <SpeakersContext.Provider value={props.value}>{props.children}</SpeakersContext.Provider>;
}

/**
 * Returns the editor's speakers and document names.
 *
 * @returns them; empty outside the editor
 */
export function useSpeakers(): Speakers {
  return useContext(SpeakersContext);
}

/**
 * Returns the name to show for who says a string's line: the current name of the document it names, so a rename
 * shows at once, else the name stored with it.
 *
 * @param speakers - the editor's speakers
 * @param entry - the string
 * @returns the name, or `null` when the string names no speaker
 */
export function speakerName(speakers: Speakers, entry: TranslationEntry): string | null {
  const ref = speakerRefOf(entry);
  const named = ref === null ? undefined : (speakers.byId.get(ref)?.name ?? speakers.documentNames.get(ref));
  return named ?? entry.speaker ?? null;
}

/**
 * What the editor says about the document a string belongs to.
 */
export interface OwnerWords {
  /** The owner as read from the string. */
  readonly owner: EntryOwner;
  /** The document's name, or `null` when nobody here knows it. */
  readonly name: string | null;
  /** The sentence that says the string belongs to the document and what follows from it; never an id. */
  readonly sentence: string;
}

/**
 * Says why a string is set aside and what brings it back. Of several reasons the one that lasts longest counts.
 *
 * @param t - the module's translate function
 * @param owner - the owner as read from the string
 * @param name - the document's name, or `null` when nobody here knows it
 * @returns the sentence
 */
function asideSentence(t: ReturnType<typeof messages.useT>, owner: EntryOwner, name: string | null): string {
  if (owner.aside.includes("owner-removed")) {
    return name === null ? t("owned.removedUnknown") : t("owned.removed", { owner: name });
  }
  if (owner.aside.includes("slot-gone") && !owner.aside.includes("owner-trashed")) {
    return name === null ? t("owned.lineGoneUnknown") : t("owned.lineGone", { owner: name });
  }
  return name === null ? t("owned.retiredUnknown") : t("owned.retired", { owner: name });
}

/**
 * Returns what to say about the document a string belongs to.
 *
 * @param entry - the string
 * @returns the words, or `null` when the string belongs to no document the editor can read
 */
export function useOwnerWords(entry: TranslationEntry | null): OwnerWords | null {
  const t = messages.useT();
  const speakers = useSpeakers();
  const owner = entry === null ? null : ownerOf(entry);
  const module = useModule(owner?.module ?? "")?.displayName ?? null;
  if (owner === null) {
    return null;
  }
  const name = speakers.byId.get(owner.document)?.name ?? speakers.documentNames.get(owner.document) ?? null;
  let sentence =
    name === null
      ? module === null
        ? t("owned.lockUnknownNoModule")
        : t("owned.lockUnknown", { module })
      : module === null
        ? t("owned.lockNoModule", { owner: name })
        : t("owned.lock", { owner: name, module });
  if (owner.retired) {
    sentence = `${sentence} ${asideSentence(t, owner, name)}`;
  }
  return { owner, name, sentence };
}
