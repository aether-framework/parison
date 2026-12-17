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
 * The document a view edits, as `useDocument` hands it out: content, changes, saving, undo and the paths that name a
 * place inside the content; and how a document type's content is parsed, named and checked.
 *
 * @packageDocumentation
 */

import type { UndoStep } from "../document/store/undo.ts";
import type { UiLanguage } from "./context.ts";
import type { UserReferenceView } from "./protocol.ts";

/**
 * One step of a {@link JsonPath}: an object property, an array index, or the element of an array whose key property
 * has the given value.
 *
 * @remarks
 * Prefer `{ id }` over an index for arrays of objects with ids: an id still names the same element after someone else
 * inserted or removed one before it, an index does not. The merge treats such arrays per id. The key property is `id`
 * unless `key` names another, such as `{ id: 12, key: "tileId" }` for the element whose `tileId` is 12; see
 * {@link DocumentOptions.matchArray} for which arrays are keyed.
 *
 * @category Document
 */
export type JsonPathSegment = string | number | { readonly id: string | number; readonly key?: string };

/**
 * How the elements of an array are matched between two versions of a document: by a key property (`{ key }`), by
 * their position while the array keeps its length on every side (`"index"`), or not at all, so the array is one value
 * (`"whole"`).
 *
 * @remarks
 * Two people who each add an element with the same key but different contents did not change the same thing, as a
 * key handed out by counting means. Without `renumber`, that is a conflict: the preferred side's element is kept whole
 * and the place is reported; the two are never mixed field by field. With `renumber`, both are kept: the other side's
 * element keeps the key, and the local one gets a key `renumber` returns, one that none of the array's elements has.
 * A key that names something existing before anyone adds an element for it, such as a tile by its number, sets
 * `shared`: two elements added under it are the same thing, and their fields merge.
 *
 * Fields of an element merge on their own. Where several of them are only valid with each other, such as a type and a
 * value of that type, name them in `together`: two people who changed them differently are asked about the element as
 * a whole, and it never ends up with the type of one and the value of the other.
 *
 * @category Document
 */
export type ArrayMatch =
  | {
      readonly key: string;
      /**
       * Gives an element a new key, for two elements both sides added under the same key.
       *
       * @param element - the local element
       * @param taken - the keys the array's elements have on every side
       * @returns the element with a key not in `taken`
       */
      readonly renumber?: (element: unknown, taken: ReadonlySet<unknown>) => unknown;
      /**
       * Whether the key names one thing on every side, even when both sides added its element, so their fields merge.
       *
       * @defaultValue false
       */
      readonly shared?: boolean;
      /**
       * Groups of properties that are one value together. When both sides changed a group, differently, the element is
       * a conflict as a whole; otherwise its properties merge on their own.
       *
       * @defaultValue no groups
       * @example
       * ```ts
       * matchArray: (path) => (path[0] === "variables" ? { key: "id", together: [["type", "start"]] } : undefined),
       * ```
       */
      readonly together?: readonly (readonly string[])[];
    }
  | "index"
  | "whole";

/**
 * A place inside a document's content, from the root down.
 *
 * @example
 * ```ts
 * // The German text of the entry with the id 0190…: content.entries[i].texts.de
 * const path: JsonPath = ["entries", { id: "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9f" }, "texts", "de"];
 * ```
 *
 * @category Document
 */
export type JsonPath = readonly JsonPathSegment[];

/**
 * A rule of the module that a document's content breaks.
 *
 * @category Document
 */
export interface ContentProblem {
  /** Where the problem is; the empty path for the document as a whole. */
  readonly path: JsonPath;
  /** What is wrong and how to fix it, already translated into the language of the {@link ContentContext}. */
  readonly message: string;
}

/**
 * What `describe` and `validate` learn about the moment they run.
 *
 * @remarks
 * Both run inside the document's store, outside React and possibly with no view mounted, so they cannot call hooks.
 * Translate with the module's `messages.translate(key, values, context.language)` instead of `useT`.
 *
 * @category Document
 */
export interface ContentContext {
  /** The interface language at the moment of the call, the language to write texts in. */
  readonly language: UiLanguage;
}

/**
 * How a document type's content is read, named and checked; given to `documentType`.
 *
 * @remarks
 * The options belong to the document type rather than to a view. The shell opens a document's store with them before
 * the view's code loads, and the store applies them to every content that comes from the server and to every merge,
 * whether a view is mounted or not. Every function must be pure: the store may call it at any time and any number of
 * times.
 *
 * @example
 * ```ts
 * export const TREE = documentType<DialogueTree>("acme.dialogue", "tree", {
 *   parse: parseTree,
 *   describe: (path, tree, context) => describePlace(path, tree, context.language),
 *   validate: (tree, context) => danglingLinks(tree).map((link) => ({
 *     path: link.path,
 *     message: messages.translate("problems.danglingLink", { node: link.target }, context.language),
 *   })),
 * });
 * ```
 *
 * @typeParam T - the content of the document
 * @category Document
 */
export interface DocumentOptions<T> {
  /**
   * Narrows the server's JSON to the content type.
   *
   * @remarks
   * It must keep properties it does not know, so a newer module's data survives an older editor. It runs on every
   * content that comes from the server: the seed, re-reads, restored backups and the canonical content a save
   * returns. Throwing shows the view's error boundary.
   *
   * @defaultValue the JSON unchanged, cast to `T`
   * @param content - the content as the server sent it
   * @returns the typed content
   */
  parse?(content: unknown): T;
  /**
   * Names a place for people, such as `menu.start · Deutsch`; used in the notices about replaced and skipped changes.
   *
   * @defaultValue the path's segments joined with dots
   * @param path - the place
   * @param content - the content the place is in
   * @param context - the language to name the place in
   * @returns the name, already translated
   */
  describe?(path: JsonPath, content: T, context: ContentContext): string;
  /**
   * Says how the elements of an array are matched when two people's changes are merged, for arrays the default rule
   * does not key the way the content means.
   *
   * @remarks
   * By default, an array whose elements are all objects with an `id` (a string or a number) is matched by `id`; a
   * repeated id is matched by its occurrence. An array of unique
   * strings, numbers or booleans is matched as a set, and every other array is one value: two people changing
   * different elements of it then conflict, and one change is lost. Name the key of such arrays here (`{ key }`), or
   * `"index"` for an array whose elements have no identity but keep their places, such as the layers of a fixed
   * list; a side that changed the array's length makes it one value again. Return `undefined` to keep the default.
   * The function sees the place and the three versions of the array, so it can decline when the sides disagree in a
   * way that must not be merged element by element.
   *
   * @example
   * ```ts
   * matchArray: (path) => (path.at(-1) === "objects" ? { key: "tmxId" } : path.at(-1) === "colors" ? "index" : undefined),
   * ```
   *
   * @defaultValue the default rule for every array
   * @param path - the place of the array, with `{ id }` segments for the keyed arrays above it
   * @param sides - the array in the base and on both sides; a side without it has an empty array
   * @returns how to match, or `undefined` for the default
   */
  matchArray?(path: JsonPath, sides: { readonly base: readonly unknown[]; readonly mine: readonly unknown[]; readonly theirs: readonly unknown[] }): ArrayMatch | undefined;
  /**
   * Says whether an object is one value when two people's changes are merged, because its properties only make sense
   * together.
   *
   * @remarks
   * By default, objects merge property by property: when one person moves a point from x 5 to x 8 and another moves it
   * from y 5 to y 9, it ends up at (8, 9), where neither of them put it. Return `true` for such an object, and for one
   * that is a reference or one of several shapes: the merge then takes it from one side as a whole, and where both
   * sides changed it differently, it is a conflict the person decides. The function is asked for every object both
   * sides changed, from the outside in, and not for what is inside an object it answered `true` for. For properties
   * that belong together in an element of a keyed array, see `together` of {@link ArrayMatch}.
   *
   * @example
   * ```ts
   * isOneValue: (path) => path.at(-1) === "position",
   * ```
   *
   * @defaultValue no object is one value
   * @param path - the place of the object, with `{ id }` segments for the keyed arrays above it
   * @param sides - the object on both sides, and what the base has at the place: `undefined` when it has nothing
   * @returns whether the object is one value
   */
  isOneValue?(path: JsonPath, sides: { readonly base: unknown; readonly mine: Readonly<Record<string, unknown>>; readonly theirs: Readonly<Record<string, unknown>> }): boolean;
  /**
   * Says what writing one value over another at a place does, for a person who decides a conflict at a place that is
   * one value as a whole, such as a set of terrains: "brings back Sand and removes Lava and 4 marks".
   *
   * @remarks
   * A conflict (see {@link DocumentConflict}) offers to keep the person's version or to take the other one. Where the
   * place is an object or an array, either choice also undoes what the other side did inside it; the store asks this
   * function once per choice and hands the words to the view as {@link DocumentConflict.keepMineEffect} and
   * {@link DocumentConflict.takeTheirsEffect}. Without it, or when it returns `undefined`, the view says only which
   * version the place takes.
   *
   * @defaultValue no description
   * @param path - the place
   * @param current - what the place holds before the choice
   * @param mine - what the choice would put there
   * @param context - the language to write in
   * @param content - the person's own version of the whole content ({@link DocumentHandle.held}), to name what the
   *   values refer to, such as the terrains a mark's numbers stand for
   * @returns the effect, starting with a verb in the interface language, or `undefined`
   */
  describeChange?(path: JsonPath, current: unknown, mine: unknown, context: ContentContext, content: T): string | undefined;
  /**
   * Checks the result of a merge, and every change made while the store waits for review, against the module's own
   * rules.
   *
   * @remarks
   * Problems after a merge hold the store in review: saving pauses, and the shell's review dialog lists the problems
   * with a way to take the server's content instead. A change after which `validate` finds no problems ends the
   * review and saving resumes. Rules the server enforces anyway, such as unique keys, belong here so that a merge
   * never sends content the server would reject.
   *
   * @defaultValue no rules
   * @param content - the merged content
   * @param context - the language to write the problems in
   * @returns the problems, empty when the content is valid
   */
  validate?(content: T, context: ContentContext): readonly ContentProblem[];
  /**
   * Names the values of the module's scopes that a change at a place touches, so a view can show a place read-only
   * before the server would refuse a change there.
   *
   * @remarks
   * It mirrors the module's server-side scope resolver: for a text table with the scope `language`, a place under
   * `texts.ja` touches `{ language: ["ja"] }`. A place that touches no scope returns an empty record. Without it, a
   * scope rule is learned from the server's refusal: the value is kept and held as refused, nothing is lost, but the
   * place is not shown read-only beforehand.
   *
   * @example
   * ```ts
   * scopes: (path): Record<string, string[]> => (path[2] === "texts" && typeof path[3] === "string" ? { language: [path[3]] } : {}),
   * ```
   *
   * @param path - the place, with `{ id }` segments into keyed arrays
   * @param content - the content as it is now
   * @returns the values per scope id
   */
  scopes?(path: JsonPath, content: T): Readonly<Record<string, readonly string[]>>;
}

/**
 * The options of one change.
 *
 * @category Document
 */
export interface ChangeOptions {
  /**
   * What the change did, for the undo history, already translated, such as "Rename key".
   *
   * @defaultValue no label
   */
  readonly label?: string;
  /**
   * Joins this change with the previous one into one undo entry when both carry the same key and follow each other
   * within the typing pause (the 800 ms after which a save starts).
   *
   * @remarks
   * Give a text field a key that names the place it edits, such as `text:<entry id>:de`, so that typing a word is one
   * undo step rather than one per keystroke. A change with another key, a change without one, an undo, a redo and
   * a save each end the run. The joined entry keeps the first change's before and the last change's after, and the
   * label of the last change.
   *
   * @defaultValue no joining: the change is an entry of its own
   */
  readonly coalesce?: string;
  /**
   * Why the content changes, for the content history: `restore` when the change writes back a value read from the
   * history, so the history shows it as a restore rather than as an edit.
   *
   * @remarks
   * A restore is saved at once, without waiting for the typing pause. Changes still unsaved when it is made travel
   * in the same save and are recorded as part of the restore. An undo of a restore is an ordinary edit.
   *
   * @example
   * ```tsx
   * document.change((current) => restoreRevision(current, revision), { label: t("history.restored"), kind: "restore" });
   * ```
   *
   * @defaultValue `edit`
   */
  readonly kind?: "edit" | "restore";
  /**
   * Whether the change is the person's decision against a value another person saved meanwhile, such as a value
   * stored with Enter over a field that showed "changed meanwhile". The person whose saved value it replaces is told,
   * with an undo. Keeping one's own version of a conflict is such a decision already.
   *
   * @defaultValue `false`
   */
  readonly decided?: boolean;
}

/**
 * The undo history of a document, shared by every view of it.
 *
 * @category Document
 */
export interface DocumentHistory {
  /** Whether there is a change to undo. */
  readonly canUndo: boolean;
  /** Whether there is an undone change to redo. */
  readonly canRedo: boolean;
  /**
   * The label of the change an undo would take back, as the change was made with (`{ label }` in
   * {@link ChangeOptions}), or `null` when there is nothing to undo or the change carries no label.
   *
   * @remarks
   * The shell names it when the person undoes, so "Undo" says what it undid ("Undone: Paint stroke"). Optional, so
   * that a view's own history may leave it out; it then counts as `null`.
   */
  readonly undoLabel?: string | null;
  /**
   * The label of the change a redo would bring back, or `null`; see {@link DocumentHistory.undoLabel}.
   */
  readonly redoLabel?: string | null;
  /**
   * Undoes the latest change, keeping everyone else's changes made since; does nothing when there is nothing to undo.
   *
   * @remarks
   * Where someone else changed a place since, that place is skipped and a toast says so.
   *
   * The SDK's own histories return `false` when nothing was undone (no step, the document is read only, or every
   * place of the step was skipped), and the shell then says nothing; a view's own history may do the same, and one
   * that returns nothing counts as having undone.
   */
  undo(): void;
  /**
   * Redoes the latest undone change; does nothing when there is nothing to redo.
   *
   * @remarks
   * Returns `false` when nothing was redone, as {@link DocumentHistory.undo} does.
   */
  redo(): void;
}

/**
 * The undo history of a document handle, which also takes steps the content of the document does not hold.
 *
 * @category Document
 */
export interface RecordingHistory extends DocumentHistory {
  /**
   * Records something the person did that the content of this document does not hold, such as a text stored with
   * another document, so that undo and redo reach it in one order with the edits.
   *
   * @remarks
   * Make the change first, then record one step per finished action. Recording drops what could be redone, as an edit
   * does, and typing before and after the step is never joined across it.
   *
   * The step's `undo` and `redo` must compare what is there now with what the step left, and return `false` where
   * someone else changed it since. The step is then given up, and a toast names it by its label. One that throws
   * stays where it was and can be tried again; the error reaches whoever called undo. They must not record a step
   * themselves, which throws.
   *
   * The steps live as long as the edits in the same history: discarding the unsaved changes, reloading the page or
   * handing the document to another tab forgets them, and leaves what they did as it is. A step is undone only while
   * the document can be edited.
   *
   * In a view with a history of its own (see `useHistorySource`), the shell undoes that history first. A view with
   * live grids or object sets records with `useLiveSteps` instead, which keeps one order with the strokes.
   *
   * @example
   * ```ts
   * texts.replace(slot, { from: before, to: after });
   * handle.history.record({
   *   label: t("writeLine"),
   *   undo: () => texts.replace(slot, { from: after, to: before }),
   *   redo: () => texts.replace(slot, { from: before, to: after }),
   * });
   * ```
   *
   * @param step - what was done, with the ways to take it back and to do it again
   * @throws Error if called while a step is being undone or redone
   */
  record(step: UndoStep): void;
}

/**
 * Why a document cannot be changed right now.
 *
 * @remarks
 * - `role`: the user's role does not allow changes. A 403 from the server leads here too, and the host then refreshes
 *   the permissions: a 403 can also come from a missing or expired XSRF token rather than a lowered role. When the
 *   refreshed permissions allow editing, the state lifts and the store saves again.
 * - `moduleUpdated`: the module was upgraded on the server; a reload loads the new editor and keeps the changes.
 * - `gone`: the document, or its project, no longer exists for this user: someone deleted it, or the user lost the
 *   project's membership. The local content stays visible so it can be copied.
 * - `moduleUnavailable`: the module is not installed, failed to load, or could not migrate the document.
 * - `otherTab`: another browser tab of this user has the document open with unsaved changes; this tab shows it
 *   read-only until that tab saved or closed, or until this tab takes the document over.
 *
 * More reasons may follow in a minor release. Treat a reason you do not know like `moduleUnavailable`: the document
 * cannot be changed here, and the shell explains why.
 *
 * @category Document
 */
export type ReadOnlyReason = "role" | "moduleUpdated" | "gone" | "moduleUnavailable" | "otherTab";

/**
 * Where saving stands; the shell's header shows it, and views may too.
 *
 * @remarks
 * - `saved`: everything is on the server.
 * - `pending`: there are changes, and a save will start after a short pause.
 * - `saving`: a save is in flight.
 * - `review`: a merge produced content the module's `validate` or the server rejects; saving pauses until the user
 *   resolves it in the shell's review dialog, or until a change leaves `validate` without problems.
 * - `failed`: the last save failed; with `retryable` the store tries again with growing pauses.
 * - `readOnly`: changes are refused for the given reason.
 * - `signedOut`: the session expired; changes are kept and saving resumes after the user signs in again.
 *
 * More states may follow in a minor release. Treat a status you do not know like `saving`: work is under way, and
 * the shell shows it.
 *
 * @example
 * ```ts
 * function saveLabel(state: SaveState, t: Translate<typeof messages.catalogs.en>): string {
 *   switch (state.status) {
 *     case "saved": return t("save.saved");
 *     case "failed": return state.message;
 *     case "readOnly": return t("save.readOnly");
 *     default: return t("save.saving"); // pending, saving, review, signedOut and any later state
 *   }
 * }
 * ```
 *
 * @category Document
 */
export type SaveState =
  | {
      /** Everything is on the server. */
      readonly status: "saved";
    }
  | {
      /** A save will start after a short pause. */
      readonly status: "pending";
    }
  | {
      /** A save is in flight. */
      readonly status: "saving";
    }
  | {
      /** A merge result waits for the user's review. */
      readonly status: "review";
    }
  | {
      /** The last save failed. */
      readonly status: "failed";
      /** Why, already translated. */
      readonly message: string;
      /** Whether the store retries by itself. */
      readonly retryable: boolean;
    }
  | {
      /** Changes are refused. */
      readonly status: "readOnly";
      /** Why. */
      readonly reason: ReadOnlyReason;
      /** The server's detail, such as the reason a migration failed, or `null` when there is none. */
      readonly message: string | null;
    }
  | {
      /** The session expired. */
      readonly status: "signedOut";
    };

/**
 * A place where the person's unsaved change met another person's save of the same place, held until the person
 * decides.
 *
 * @remarks
 * A save is made against the version the person's changes started from. When newer content stands in its way (the
 * server refuses the save as outdated, or a re-read brings another person's save while changes are unsaved), the store
 * merges the two. Places only one side changed take that side's value, and two people who each add to a set both keep
 * theirs; that is saved without a word. A place both changed differently is a conflict: the content takes the other
 * value, so nothing anyone saved is written over unseen, and the person's value waits here until they choose:
 *
 * - {@link DocumentConflict.keepMine} writes the person's value over the other one as a change of their own, which is
 *   saved like any other (and could meet a third person's save in turn);
 * - {@link DocumentConflict.takeTheirs} drops the person's value.
 *
 * Nobody else is told: whoever saved the other value sees the person's choice as an ordinary update. A conflict ends
 * only by one of the two choices; when the other side saves the place again meanwhile, `theirs` follows it, and
 * should that save bring exactly the person's value, nothing is left to decide and the conflict is over.
 * Open conflicts count as unsaved work, so leaving the page or closing the document warns about them as about unsaved
 * changes, and the backup keeps the person's values.
 *
 * A conflict locks the element it is in until the person decides it: the smallest thing with a key of its own around
 * the place (the string of a text, the tile of a field, the shape of a coordinate); where the way to the place passes
 * through an array matched by position, that whole array (the terrain sets); otherwise the place itself. Every change
 * that would leave a locked element different is refused whole: an edit inside it, its removal or renumbering, the
 * removal of what it is in, and an undo or redo that would do any of these. {@link DocumentHandle.change} then returns
 * `"locked"`, nothing is recorded, and the shell shows a notice that names the element, with a button that shows the
 * conflicts. Changes anywhere else go on as usual. Only the field at exactly the conflict's place may go on changing
 * the person's value, with {@link DocumentConflict.setMine}. A view that writes back a whole list must build it from
 * {@link DocumentHandle.content}, as `change` hands it over, not from {@link DocumentHandle.held}: a list that carries
 * a held value would change the locked element and is refused.
 *
 * "Keep mine" is an ordinary change of the person's: undoing it puts the other value back and redoing it the person's;
 * neither opens the conflict again.
 *
 * When someone removes what the place was in (the string of a text, the tile of a property), the conflict moves to the
 * removed thing, with the person's value in it: `theirs` is `undefined`, "Keep mine" brings the thing back and "Take
 * theirs" leaves it removed. Places inside one conflict are never conflicts of their own. Where both moved the
 * elements of a keyed array into different orders, `mine` is the array as it is now in the person's order, "Keep mine"
 * puts the elements into that order without changing them, and until then the array's elements can be edited but not added, removed or
 * moved.
 *
 * @example
 * ```tsx
 * function Probability(props: { readonly tile: number }): ReactElement {
 *   const tileset = useDocument(TILESET);
 *   const conflict = conflictsAt(tileset.conflicts, ["tiles", { id: props.tile, key: "id" }, "probability"])[0];
 *   return conflict === undefined ? <ProbabilityField tile={props.tile} /> : (
 *     <p role="status">
 *       {conflict.by?.displayName} set it to {String(conflict.theirs)}; you had {String(conflict.mine)}.
 *       <Button onClick={conflict.keepMine}>Keep mine</Button>
 *       <Button onClick={conflict.takeTheirs}>Take theirs</Button>
 *     </p>
 *   );
 * }
 * ```
 *
 * @category Document
 */
export interface DocumentConflict {
  /** Names the conflict while it is open, for React keys; a later conflict at the same place gets a new one. */
  readonly id: string;
  /** The place, with `{ id }` segments into keyed arrays, as the merge matched them. */
  readonly path: JsonPath;
  /** The person's value, or `undefined` when they removed the place. */
  readonly mine: unknown;
  /** What the place holds now, the other value, or `undefined` when the other side removed it. */
  readonly theirs: unknown;
  /** Who saved the other value, as far as the store knows (the author of the newest save it read), or `null`. */
  readonly by: UserReferenceView | null;
  /**
   * Whether "Keep mine" adds the person's element beside the other one instead of replacing it: both added an element
   * under the same number in an array that numbers its elements (two shapes drawn at once), and the person's gets a
   * new number. A view words the choice accordingly ("Keep both").
   */
  readonly adds: boolean;
  /**
   * Whether the server refused the person's value because they may not change this place (a module or scope rule,
   * such as "only Japanese"), rather than someone else having changed it.
   *
   * @remarks
   * `theirs` is then the saved value, `by` is `null`, and nothing was stored. The person decides like any other
   * conflict: copy the value and take the saved one, or keep theirs once the rules allow it again (keeping it while
   * they still forbid it is refused again and held again). A view words it as "not allowed here", never as someone
   * else's change.
   *
   * @defaultValue false
   */
  readonly refused?: boolean;
  /** The place named for people, with the type's {@link DocumentOptions.describe}. */
  readonly place: string;
  /** What keeping the person's value does, in the type's {@link DocumentOptions.describeChange} words, or `undefined`. */
  readonly keepMineEffect: string | undefined;
  /** What taking the other value does to the person's version, in the same words, or `undefined`. */
  readonly takeTheirsEffect: string | undefined;
  /**
   * Writes the person's value over the other one, as one change of theirs that can be undone, and ends the conflict.
   * Does nothing while the document cannot be edited.
   */
  keepMine(): void;
  /** Drops the person's value; the place keeps the other one. */
  takeTheirs(): void;
  /**
   * Changes the person's held value, for a field at exactly the conflict's place: the person goes on editing their
   * version, which stays held, and the content keeps the other value until they decide.
   *
   * @param value - the person's new value at the place
   */
  setMine(value: unknown): void;
}

/**
 * What became of a {@link DocumentHandle.change}.
 *
 * @remarks
 * - `applied`: the content changed, and the change is in the undo history and will be saved.
 * - `unchanged`: the update returned its argument; nothing happened.
 * - `locked`: the change touched an element an open conflict locks (see {@link DocumentConflict}); it was refused
 *   whole, the content is as before, and the shell told the person to decide the conflict first.
 * - `readOnly`: the document cannot be edited now ({@link DocumentHandle.canEdit} is `false`), or the person asked to
 *   discard their changes and the server's content is not there yet, which the shell tells them; nothing happened.
 *
 * Most views ignore the result, since the shell tells the person. A view that keeps a draft of its own (a drag in
 * progress, a text being typed) drops or keeps the draft by it.
 *
 * @category Document
 */
export type ChangeOutcome = "applied" | "unchanged" | "locked" | "readOnly";

/**
 * The document a view edits, returned by `useDocument`.
 *
 * @remarks
 * The handle is a snapshot: a change produces a new handle and re-renders every view of the document. The content is
 * immutable; `change` takes a function that returns the next content and must not modify its argument. Return the
 * unchanged parts as they are (structural sharing): the store compares by identity first and skips unchanged
 * subtrees, which keeps large documents fast.
 *
 * Changes are saved automatically after a short pause. A change while {@link DocumentHandle.canEdit} is `false` is
 * ignored.
 *
 * @example
 * ```tsx
 * function TitleField(): ReactElement {
 *   const document = useDocument(SCENE);
 *   return (
 *     <Input
 *       value={document.content.title}
 *       readOnly={!document.canEdit}
 *       onChange={(event) => document.change((scene) => ({ ...scene, title: event.target.value }),
 *         { label: "Title", coalesce: "title" })}
 *     />
 *   );
 * }
 * ```
 *
 * @typeParam T - the content of the document
 * @category Document
 */
export interface DocumentHandle<T> {
  /** The current content, local changes included. */
  readonly content: T;
  /**
   * Whether changes are accepted now: exactly when {@link DocumentHandle.saveState} is not `readOnly`, except for a
   * document stored in parts.
   *
   * @remarks
   * A role without edit rights, another tab owning the document and every other refusal show as a `readOnly` save
   * state, so this one flag covers them all. A document stored in parts is opened with its head alone, which is never
   * saved whole: its handle's `canEdit` is always `false` while its save state stays `saved`, and its head and parts
   * change through `useDocumentParts`, `useGrid` and `useObjectSet`; ask `usePermissions().canEdit` there whether the
   * person may edit.
   */
  readonly canEdit: boolean;
  /** Whether there are changes the server has not acknowledged yet; open {@link DocumentHandle.conflicts} do not count. */
  readonly dirty: boolean;
  /** Where saving stands. */
  readonly saveState: SaveState;
  /**
   * The places where the person's unsaved changes met another person's save, each waiting for the person to decide.
   *
   * @remarks
   * Empty almost always. See {@link DocumentConflict}: the content holds the other value at each place, the person's
   * value waits in the conflict, and everything else is saved as usual. A view shows a conflict where the person works
   * on its place (a field, a tile, a cell); the shell's document header counts them and lists every one, so a conflict
   * no view shows is still decided. {@link conflictsAt} finds those of one place.
   */
  readonly conflicts: readonly DocumentConflict[];
  /**
   * The content as the person's own version: {@link DocumentHandle.content} with the person's value at every open
   * conflict; the content itself while none is open.
   *
   * @remarks
   * A view shows this where the person's work would otherwise disappear while a conflict waits (terrain marks on a
   * sheet, the pixels of a mask, the frames of an animation), beside a mark that says the place shows their unsaved
   * version; once the person takes the other version, the place shows that. Changes go through
   * {@link DocumentHandle.change} as usual and work on {@link DocumentHandle.content}; an element a conflict locks
   * cannot be changed until the person decides it (see {@link DocumentConflict}).
   */
  readonly held: T;
  /**
   * Holds a value the person typed in a view, and the document never had, as a conflict at a place whose value moved
   * under the typing.
   *
   * @remarks
   * For a view that keeps a draft of its own (a field being typed in, a text an input method still composes): when a
   * re-read brings another person's value for the draft's place, the document had nothing unsaved there and simply
   * took it. Writing the draft with {@link DocumentHandle.change} would then write over a value the person never
   * saw; this holds it instead, as a {@link DocumentConflict} like any other, with the person's value waiting and the
   * content left as it is. A conflict already open at exactly the place takes the value as its held one, as
   * {@link DocumentConflict.setMine} does.
   *
   * Where what the place was in is gone (the string of a text was removed), the place cannot be held: hold the
   * removed thing itself, with its place and its whole value; "Keep mine" then brings it back.
   *
   * @param path - the place
   * @param mine - the person's value
   * @param seen - for an element of a keyed array someone else removed: the content the person last saw it in, so that
   *   it comes back among the same neighbors; it comes back at the end of the array when omitted
   * @returns `true` when the value is held now; `false` when the place holds exactly this value, what the place is
   *   in does not exist, or the document cannot be edited
   */
  hold(path: JsonPath, mine: unknown, seen?: T): boolean;
  /**
   * Changes the content.
   *
   * @remarks
   * The update runs at once, against the current content, and becomes one entry of the undo history, or joins the
   * previous one (see {@link ChangeOptions.coalesce}). Returning the argument itself changes nothing and records
   * nothing. A change that touches an element an open conflict locks is refused (see {@link DocumentConflict}).
   *
   * The key of an element of a keyed array (see {@link DocumentOptions.matchArray}) is what the element is. An update
   * that gives an element another key removes that element and adds a new one, for merging, conflicts and undo alike:
   * a view that lets a person rename something keeps the name in a property of its own, not in the key.
   *
   * @param update - computes the next content from the current one, without modifying it
   * @param options - the label for the undo history and the key that joins typing into one entry
   * @returns what became of the change; only `"applied"` changed the content
   */
  change(update: (current: T) => T, options?: ChangeOptions): ChangeOutcome;
  /**
   * Saves now instead of after the pause; the shell binds it to Ctrl/⌘+S.
   *
   * @remarks
   * Starts a save at once and resolves with the save state after that attempt: `saved` when the server acknowledged
   * every change made before the call, otherwise the state that says why not, such as `failed` while offline. A save in
   * flight is waited for first. It resolves at once, with the current state, when there is nothing to save or saving
   * is refused or paused: `saved`, `readOnly`, `review` and `signedOut`. It never waits for a retry pause and never
   * rejects.
   *
   * @returns a promise of the save state after the attempt
   */
  flush(): Promise<SaveState>;
  /**
   * Drops every local change and the undo history and reloads the server's content.
   *
   * @remarks
   * The shell asks for confirmation before it calls this; a view that offers Revert itself asks too.
   *
   * @returns a promise that settles when the server's content is shown; it never rejects
   */
  revert(): Promise<void>;
  /** The undo history. */
  readonly history: RecordingHistory;
}
