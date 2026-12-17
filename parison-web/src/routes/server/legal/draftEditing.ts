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
 * A legal draft while a person edits it: what they typed, the saved text it is based on, and what to do when another
 * person saved meanwhile.
 *
 * @remarks
 * Every function is pure. Texts are merged field by field: a field the person did not touch follows the saved text,
 * a field only they touched keeps theirs, and a field both changed keeps theirs and becomes a {@link Conflict} the
 * person decides. So no text is dropped without somebody choosing it.
 *
 * @packageDocumentation
 */

import type { AdminVersion, TextChange } from "@/api/legal";

/** One language's text as edited. */
export interface EditedText {
  /** The title. */
  title: string;
  /** The summary. */
  summary: string;
  /** The text, in Markdown. */
  body: string;
}

/** A field of a draft: one of a language's, or the change note. */
export type DraftField = keyof EditedText | "note";

/** Everything a draft says. */
export interface DraftContent {
  /** The note that says what changed. */
  readonly note: string;
  /** The texts by language; a missing language is an empty one. */
  readonly texts: Readonly<Record<string, EditedText>>;
}

/** One field of one language. */
export interface FieldPlace {
  /** The language, empty for the change note. */
  readonly language: string;
  /** The field. */
  readonly field: DraftField;
}

/** A field that the person and somebody else changed. */
export interface Conflict extends FieldPlace {
  /** What the other person saved first, when the decision opened. */
  readonly theirs: string;
  /** Texts saved for the field since, oldest first and each once; absent while there are none. */
  readonly later?: readonly string[];
}

/**
 * Lists every text of a decision that somebody else saved.
 *
 * @param conflict - the decision
 * @returns the first text and the ones saved since
 */
export function savedTexts(conflict: Conflict): readonly string[] {
  return [conflict.theirs, ...(conflict.later ?? [])];
}

/**
 * Adds a newly saved text to a decision, unless the decision shows it already.
 *
 * @param conflict - the decision
 * @param text - what is saved now
 * @returns the decision with the text among the saved ones
 */
function withSaved(conflict: Conflict, text: string): Conflict {
  return savedTexts(conflict).some((one) => same(one, text)) ? conflict : { ...conflict, later: [...(conflict.later ?? []), text] };
}

/** A draft being edited. */
export interface Editing {
  /** The revision of the saved draft the text is based on. */
  readonly revision: string;
  /** The saved draft of that revision. */
  readonly base: DraftContent;
  /** The text as the person has it. */
  readonly mine: DraftContent;
  /** The fields to decide. */
  readonly conflicts: readonly Conflict[];
  /** What was sent to be saved over this revision and whose answer is missing. */
  readonly sent: readonly DraftContent[];
  /** The revisions this one replaced, so an answer that arrives late does not bring them back. */
  readonly past: readonly string[];
  /** The fields somebody else changed and the person has not said they saw. */
  readonly news: readonly FieldPlace[];
}

/** The fields of one language's text. */
const FIELDS = ["title", "summary", "body"] as const;

/** A text nobody wrote yet. */
const EMPTY: EditedText = Object.freeze({ title: "", summary: "", body: "" });

/** How many replaced revisions are remembered. */
const PAST = 50;

/**
 * Reads a field.
 *
 * @param content - the content
 * @param language - the language, empty for the note
 * @param field - the field
 * @returns its text
 */
export function fieldOf(content: DraftContent, language: string, field: DraftField): string {
  return field === "note" ? content.note : (content.texts[language] ?? EMPTY)[field];
}

/**
 * Replaces a field.
 *
 * @param content - the content
 * @param language - the language, empty for the note
 * @param field - the field
 * @param value - its new text
 * @returns the content with it
 */
function withField(content: DraftContent, language: string, field: DraftField, value: string): DraftContent {
  return field === "note"
    ? { ...content, note: value }
    : { ...content, texts: { ...content.texts, [language]: { ...(content.texts[language] ?? EMPTY), [field]: value } } };
}

/**
 * Tells whether two texts are the same once saved: line ends and white space around a text do not count.
 *
 * @param one - a text
 * @param other - another
 * @returns `true` when they are
 */
function same(one: string, other: string): boolean {
  return one === other || one.replace(/\r\n?/g, "\n").trim() === other.replace(/\r\n?/g, "\n").trim();
}

/**
 * Lists every field any of the contents has.
 *
 * @param contents - the contents
 * @returns the fields with their language
 */
function fieldsOf(...contents: readonly DraftContent[]): { language: string; field: DraftField }[] {
  const languages = new Set(contents.flatMap((content) => Object.keys(content.texts)));
  return [...[...languages].flatMap((language) => FIELDS.map((field) => ({ language, field }))), { language: "", field: "note" as const }];
}

/**
 * Tells whether two contents are the same once saved.
 *
 * @param one - a content
 * @param other - another
 * @returns `true` when they are
 */
function sameContent(one: DraftContent, other: DraftContent): boolean {
  return fieldsOf(one, other).every(({ language, field }) => same(fieldOf(one, language, field), fieldOf(other, language, field)));
}

/**
 * Tells whether a text holds anything.
 *
 * @param text - the text
 * @returns `true` when it has a title, a summary or a body
 */
export function present(text: EditedText | undefined): text is EditedText {
  return text !== undefined && FIELDS.some((field) => text[field].trim() !== "");
}

/**
 * What a version says.
 *
 * @param version - the version
 * @returns its content
 */
export function contentOf(version: AdminVersion): DraftContent {
  return {
    note: version.changeNote ?? "",
    texts: Object.fromEntries(version.texts.map((text) => [text.language, { title: text.title, summary: text.summary ?? "", body: text.body }])),
  };
}

/**
 * Starts editing a saved draft.
 *
 * @param version - the draft
 * @returns the editing, without changes
 */
export function start(version: AdminVersion): Editing {
  const content = contentOf(version);
  return { revision: version.revision ?? "", base: content, mine: content, conflicts: [], sent: [], past: [], news: [] };
}

/**
 * Changes a field.
 *
 * @param state - the editing
 * @param language - the language, empty for the note
 * @param field - the field
 * @param value - what it says now
 * @returns the editing with it
 */
export function edit(state: Editing, language: string, field: DraftField, value: string): Editing {
  return {
    ...state,
    mine: withField(state.mine, language, field, value),
    conflicts: state.conflicts.filter((one) => one.language !== language || one.field !== field || !same(savedTexts(one).at(-1) ?? "", value)),
  };
}

/**
 * Tells whether two places are the same field.
 *
 * @param one - a place
 * @param other - another
 * @returns `true` when they are
 */
function samePlace(one: FieldPlace, other: FieldPlace): boolean {
  return one.language === other.language && one.field === other.field;
}

/**
 * Takes in the draft as it is saved now. The same revision, and one that was replaced already, changes nothing.
 *
 * @param state - the editing
 * @param version - the saved draft
 * @param certain - whether the server just said that this is the saved one, as when it refused a save
 * @returns the editing based on the saved draft, with the person's text kept
 */
export function receive(state: Editing, version: AdminVersion, certain = false): Editing {
  const revision = version.revision ?? "";
  if (revision === state.revision || (!certain && state.past.includes(revision))) {
    return state;
  }
  const theirs = contentOf(version);
  let mine = state.mine;
  const conflicts: Conflict[] = [];
  const foreign: FieldPlace[] = [];
  // Carried to a draft that did not start from this text: the other person's text is nowhere but in the open decision.
  const elsewhere = state.revision === "" && Object.keys(state.base.texts).length === 0;
  for (const { language, field } of fieldsOf(state.base, state.mine, theirs)) {
    const base = fieldOf(state.base, language, field);
    const own = fieldOf(state.mine, language, field);
    const saved = fieldOf(theirs, language, field);
    const open = state.conflicts.find((one) => samePlace(one, { language, field }));
    if (open !== undefined && elsewhere) {
      // What the new draft holds is shown beside the carried text, unless it is empty or the person's own.
      conflicts.push(saved.trim() === "" || same(saved, own) ? open : withSaved(open, saved));
      foreign.push({ language, field });
      continue;
    }
    if (same(saved, own)) {
      continue;
    }
    // Saved as it was, or as the person sent it.
    const familiar = same(saved, base) || state.sent.some((sent) => same(saved, fieldOf(sent, language, field)));
    if (!familiar) {
      foreign.push({ language, field });
    }
    if (open !== undefined) {
      // Nothing new saved leaves the decision as it is; a new text is shown beside the others, never over them.
      conflicts.push(familiar ? open : withSaved(open, saved));
    } else if (familiar) {
      // What the person has is theirs.
      continue;
    } else if (same(own, base)) {
      mine = withField(mine, language, field, saved);
    } else {
      conflicts.push({ language, field, theirs: saved });
    }
  }
  return {
    revision,
    base: theirs,
    mine,
    conflicts,
    // Nothing sent over the replaced revision can still be saved.
    sent: [],
    past: [...state.past, state.revision].filter((one) => one !== revision).slice(-PAST),
    news: foreign.length === 0 ? state.news : [...state.news.filter((one) => !foreign.some((place) => samePlace(one, place))), ...foreign],
  };
}

/**
 * Notes that the person saw what somebody else changed.
 *
 * @param state - the editing
 * @returns the editing without news
 */
export function seen(state: Editing): Editing {
  return state.news.length === 0 ? state : { ...state, news: [] };
}

/**
 * Gives up what the person typed. What others changed stays news, and an open decision stays open where the other
 * person's text is not in the saved draft either.
 *
 * @param state - the editing
 * @returns the editing with the saved draft's text
 */
export function discarded(state: Editing): Editing {
  return {
    ...state,
    mine: state.base,
    conflicts: state.conflicts.filter((one) => !same(savedTexts(one).at(-1) ?? "", fieldOf(state.base, one.language, one.field))),
    sent: [],
  };
}

/**
 * Decides a field both changed.
 *
 * @param state - the editing
 * @param conflict - the field
 * @param choice - whose text stays: the person's, the first saved one, or the saved one at an index of `later`
 * @returns the editing with the decision
 */
export function resolve(state: Editing, conflict: Conflict, choice: "mine" | "theirs" | number): Editing {
  const text = choice === "mine" ? null : choice === "theirs" ? conflict.theirs : conflict.later?.[choice] ?? null;
  return {
    ...state,
    mine: text === null ? state.mine : withField(state.mine, conflict.language, conflict.field, text),
    conflicts: state.conflicts.filter((one) => !samePlace(one, conflict)),
  };
}

/**
 * Notes that the text as it is now is sent to be saved. A text that was sent before is remembered once.
 *
 * @param state - the editing
 * @returns the editing that awaits the answer
 */
export function sending(state: Editing): Editing {
  return state.sent.some((sent) => sameContent(sent, state.mine)) ? state : { ...state, sent: [...state.sent, state.mine] };
}

/**
 * Takes in the answer to a save. What was typed while it ran stays a change, and what somebody else changed stays news:
 * a save says nothing about having read it.
 *
 * @param state - the editing
 * @param over - the revision the save named
 * @param sent - what was sent
 * @param revision - the revision it became
 * @returns the editing based on what was saved
 */
export function saved(state: Editing, over: string, sent: DraftContent, revision: string): Editing {
  if (state.revision === revision) {
    return { ...state, sent: [] };
  }
  if (state.revision !== over) {
    // The saved draft moved on before this answer came, and what it holds was taken in already.
    return { ...state, past: [...state.past, revision].slice(-PAST) };
  }
  return { ...state, revision, base: sent, conflicts: [], sent: [], past: [...state.past, over].slice(-PAST) };
}

/**
 * Lists the fields that differ from the saved draft.
 *
 * @param state - the editing
 * @returns the fields with what the person has there
 */
export function changes(state: Editing): { language: string; field: DraftField; value: string }[] {
  return fieldsOf(state.base, state.mine)
    .map(({ language, field }) => ({ language, field, value: fieldOf(state.mine, language, field) }))
    .filter(({ language, field, value }) => !same(value, fieldOf(state.base, language, field)));
}

/**
 * The texts to send: every language that holds anything.
 *
 * @param content - the content
 * @returns the texts
 */
export function textsOf(content: DraftContent): TextChange[] {
  return Object.entries(content.texts).filter(([, text]) => present(text))
    .map(([language, text]) => ({ language, title: text.title.trim(), summary: text.summary.trim(), body: text.body }));
}

/**
 * Carries a text over to another draft: opened there, everything the person has differs from the new draft's text and
 * is merged into it. Decisions that are open stay open, and what the person has not seen stays news.
 *
 * @param state - the editing of a draft that is gone
 * @param whole - whether to carry the unchanged fields too, because the new draft does not start from the same text
 * @returns the editing to keep for the other draft
 */
export function carried(state: Editing, whole: boolean): Editing {
  return { revision: "", base: whole ? { note: "", texts: {} } : state.base, mine: state.mine, conflicts: state.conflicts, sent: [], past: [], news: state.news };
}

/**
 * Tells whether a value names a field.
 *
 * @param value - the value
 * @returns `true` when it has the shape
 */
function isPlace(value: unknown): value is FieldPlace {
  const place = value as FieldPlace | null;
  return typeof place === "object" && place !== null && typeof place.language === "string" && (place.field === "note" || FIELDS.includes(place.field));
}

/**
 * Tells whether a value is a content.
 *
 * @param value - the value
 * @returns `true` when it has the shape
 */
function isContent(value: unknown): value is DraftContent {
  const content = value as DraftContent | null;
  return typeof content === "object" && content !== null && typeof content.note === "string"
    && typeof content.texts === "object" && content.texts !== null
    && Object.values(content.texts).every((text: unknown) => typeof text === "object" && text !== null
      && FIELDS.every((field) => typeof (text as Record<string, unknown>)[field] === "string"));
}

/**
 * Reads an editing that was kept as JSON.
 *
 * @param kept - the JSON, or `null`
 * @returns the editing, or `null` when there is none that can be read
 */
export function parseEditing(kept: string | null): Editing | null {
  if (kept === null) {
    return null;
  }
  try {
    const value = JSON.parse(kept) as Partial<Editing> | null;
    if (typeof value !== "object" || value === null || typeof value.revision !== "string" || !isContent(value.base) || !isContent(value.mine)) {
      return null;
    }
    const conflicts: unknown[] = Array.isArray(value.conflicts) ? value.conflicts : [];
    const past: unknown[] = Array.isArray(value.past) ? value.past : [];
    return {
      revision: value.revision,
      base: value.base,
      mine: value.mine,
      conflicts: conflicts.filter((one): one is Conflict => isPlace(one) && typeof (one as Conflict).theirs === "string")
        .map((one) => (Array.isArray(one.later) ? { ...one, later: one.later.filter((text): text is string => typeof text === "string") } : { language: one.language, field: one.field, theirs: one.theirs })),
      sent: Array.isArray(value.sent) ? value.sent.filter(isContent) : [],
      past: past.filter((one): one is string => typeof one === "string"),
      news: Array.isArray(value.news) ? value.news.filter(isPlace) : [],
    };
  } catch {
    return null;
  }
}
