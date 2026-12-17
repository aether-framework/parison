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
 * The extension API of the Translation module: the types of the slots other modules fill and of the service other
 * modules read strings through, published as the types-only
 * package `@parison-api/core.translation`.
 *
 * @remarks
 * A contributor installs the package as a development dependency, lists it in the `types` of its `tsconfig.json` or
 * imports a type from it, and contributes with `contribute` from the SDK:
 *
 * ```ts
 * import { contribute, defineModule } from "@parison/module-sdk";
 * import type { EntryContextBlock } from "@parison-api/core.translation";
 *
 * const CAST: EntryContextBlock = {
 *   load: async () => (await import("./SpeakerCard.tsx")).SpeakerCard,
 * };
 *
 * export default defineModule({
 *   id: "acme.cast",
 *   views: [],
 *   contributions: [contribute("core.translation/context@1", "speaker", CAST)],
 * });
 * ```
 *
 * The file holds types only; the build refuses anything that would put code into the package.
 *
 * @packageDocumentation
 */

import type { ChangeOptions, DocumentHandle, JsonPath, ProvidedComponent, SlotComponent } from "@parison/module-sdk";
import type { ComponentType } from "react";

/**
 * The few facts about a string a contribution needs to show something next to it.
 *
 * @remarks
 * Deliberately small: a contributor refers to the string by its id, which never changes, and keeps whatever it knows
 * about the string in documents of its own. The table itself is not passed, so the Translation module can change how
 * it stores strings without breaking a contributor.
 */
export interface EntryView {
  /** The string's id, stable for as long as the string exists. */
  readonly id: string;
  /** The key the game looks the string up by, such as `dialogue.shout_fire`. */
  readonly key: string;
  /** Who says the line as typed, or `null` when the string names no speaker. */
  readonly speaker: string | null;
  /**
   * The id of the document that says the line, such as a character, or `null` when nobody picked one.
   *
   * @remarks
   * The string keeps {@link EntryView.speaker} beside it as the name to show wherever no module names that document.
   */
  readonly speakerRef: string | null;
  /**
   * The module document the string belongs to, such as the character whose name it is, or `null` for a translator's
   * own string. A block can read the owner's problems or open its editor by it.
   *
   * @remarks
   * Optional so views made before it existed stay valid; the Translation module always sets it.
   */
  readonly owner?: EntryOwnerView | null;
}

/**
 * The module document a string belongs to, as {@link EntryView.owner} carries it.
 */
export interface EntryOwnerView {
  /** The id of the document, such as a character. */
  readonly document: string;
  /** Which text of the document the string holds, such as `name`; a word of the owning module. */
  readonly slot: string;
  /** The id of the owning module, such as `core.npc`. */
  readonly module: string;
}

/**
 * What the component of a context block receives.
 */
export interface EntryContextProps {
  /** The string in focus. */
  readonly entry: EntryView;
  /**
   * The language the person works in on this string, as a BCP 47 tag: the language translated into, or the source
   * language when they write the source.
   */
  readonly language: string;
}

/**
 * A block a module shows in the context of the string in focus, beside the nearby strings and the other languages,
 * such as a character's portrait for a speaker, where a line is used in a map, or a screenshot.
 *
 * @remarks
 * The component is loaded when the first string is shown and renders inside the contributor's scope: SDK hooks it
 * calls, such as the message hooks, act as the contributing module. It is shown under a caption with the
 * contributor's name, and contained: if it throws, its place shows a short note and the editor goes on working. A
 * block with nothing to say about a string renders `null`.
 */
export interface EntryContextBlock {
  /** Loads the component that renders the block; called once, the component is kept. */
  readonly load: () => Promise<ComponentType<EntryContextProps>>;
}

/**
 * What the cell component of a contributed column receives.
 *
 * @typeParam D - what the column's {@link EntryColumnImplementation.useData} returns
 */
export interface EntryCellProps<D> {
  /** The string of the row. */
  readonly entry: EntryView;
  /** The column's data, the same for every cell of the column. */
  readonly data: D;
}

/**
 * The code of a contributed column, loaded when the grid first shows it.
 *
 * @remarks
 * The hooks are called once per column while the grid shows it, in one component inside the contributor's scope, so
 * SDK hooks act as the contributing module there: its strings, its own documents. Each cell renders `Cell` in the same
 * scope, contained: a cell that throws shows `—`, and the column's header says the column could not be shown, with a
 * way to try again. If `useData` or `useTitle` throws, every cell of the column shows `—`.
 *
 * The data type is the column's own: the grid hands every cell exactly what `useData` returned, so a column of any
 * data type fits the slot as it is, and the column's `load` needs no cast.
 *
 * @example
 * ```tsx
 * export const npcColumn: EntryColumnImplementation<ReadonlyMap<string, Npc>> = {
 *   useData: () => {
 *     const casts = useModuleDocuments(CAST);
 *     return useMemo(() => indexBySpeaker(casts.documents), [casts.documents]);
 *   },
 *   Cell: ({ entry, data }) => {
 *     const npc = entry.speaker === null ? undefined : data.get(entry.speaker);
 *     return npc === undefined ? null : <NpcBadge npc={npc} />;
 *   },
 * };
 * ```
 *
 * @typeParam D - the data every cell of the column shares
 */
export interface EntryColumnImplementation<D> {
  /**
   * Names the column in its header from code, in the interface language, for a title that depends on the data;
   * called in the contributor's scope, so the contributor's own message hooks work. Takes the place of
   * {@link EntryColumn.title} once the column is loaded.
   *
   * @defaultValue the column's {@link EntryColumn.title}
   * @returns the title, such as "Character"
   */
  readonly useTitle?: () => string;
  /**
   * Gathers what the cells need, once per column.
   *
   * @returns the column's data; keep its identity while nothing changed, so the cells do not render again
   */
  readonly useData: () => D;
  /** Renders one cell; `null` leaves the cell empty. */
  readonly Cell: SlotComponent<EntryCellProps<D>>;
}

/**
 * A column a module adds to the grid of a translation table, after the languages, such as the character who speaks
 * each line.
 *
 * @remarks
 * Cells show; they do not edit the table. A contributor keeps what it knows about a string in documents of its own
 * and finds it by {@link EntryView.id}. People can hide the column in the grid's column menu like a language.
 *
 * @example
 * ```ts
 * contribute("core.translation/columns@1", "npc", {
 *   title: "column.title",
 *   width: "narrow",
 *   load: async () => (await import("./translation/NpcColumn.tsx")).npcColumn,
 * });
 * ```
 */
export interface EntryColumn {
  /**
   * The column's title: a key in the contributing module's own strings, such as `column.title`, shown in the
   * interface language from the first moment, before the column's code is loaded. A column that names itself from
   * code gives {@link EntryColumnImplementation.useTitle} instead.
   *
   * @defaultValue the contributing module's name, until `useTitle` answers
   */
  readonly title?: string;
  /**
   * How much room the column takes: `narrow` for an icon or a short word, `normal` for a phrase.
   *
   * @defaultValue `normal`
   */
  readonly width?: "narrow" | "normal";
  /** Loads the column's code; called once, the result is kept. */
  readonly load: () => Promise<EntryColumnImplementation<unknown>>;
}

/**
 * One document a module offers as the speaker of a line, such as a character.
 */
export interface SpeakerChoice {
  /** The id of the document; the string stores it as its speaker reference ({@link EntryView.speakerRef}). */
  readonly id: string;
  /** The name people know the document by now, in the interface language when the module has it there. */
  readonly name: string;
  /**
   * A few words that tell two documents of the same name apart, such as a role, already translated.
   *
   * @defaultValue nothing
   */
  readonly detail?: string;
}

/**
 * The loaded code of a speaker source.
 */
export interface SpeakerFieldImplementation {
  /**
   * Returns the documents the module offers as speakers; a React hook that runs inside the contributing module's
   * scope, so it may read the module's documents with the SDK. The speaker field lists them by name, and the grid
   * shows a string's speaker by the name given here, so a rename shows at once.
   *
   * @returns the choices, the same array while they do not change; an empty array while they load
   */
  readonly useSpeakers: () => readonly SpeakerChoice[];
}

/**
 * A source of speakers: documents a module offers to pick as the speaker of a line, such as the characters of a
 * project, under the slot `core.translation/speaker-field@1`.
 *
 * @remarks
 * When at least one module fills the slot, the speaker field of the string panel becomes a list to pick from, with
 * room to type a name as before. Picking a document stores its id as the string's speaker reference and its current
 * name as the typed speaker beside it, which is what exporters and every place without the module show. The code is
 * loaded when the editor opens; if it fails or throws, the field keeps working with typed names.
 *
 * @example
 * ```ts
 * contribute("core.translation/speaker-field@1", "characters", {
 *   title: "speakers.title",
 *   load: async () => (await import("./speakers.ts")).SPEAKERS,
 * });
 * ```
 */
export interface SpeakerField {
  /**
   * What the choices are, as a key in the contributing module's own strings, such as `speakers.title`.
   *
   * @defaultValue the contributing module's name
   */
  readonly title?: string;
  /** Loads the source's code; called once, the result is kept. */
  readonly load: () => Promise<SpeakerFieldImplementation>;
}

/**
 * Where the translation of a string into one language stands, as the grid shows it: not translated, translated against
 * an older source text, likely wrong, a draft, waiting for a review, or done.
 *
 * @remarks
 * A later minor version of the service may add states; treat one you do not know like `missing`.
 */
export type StringStatus = "missing" | "outdated" | "problem" | "draft" | "review" | "done";

/**
 * One string of a translation table as the service `core.translation/strings@1` shows it to another module.
 */
export interface StringInfo {
  /** The id of the table the string is in. */
  readonly table: string;
  /** The table's name as people see it. */
  readonly tableName: string;
  /** The string's id within its table, the same as {@link EntryView.id}. */
  readonly entry: string;
  /** The key the game looks the string up by. */
  readonly key: string;
  /** The language texts are written in first, as a BCP 47 tag. */
  readonly sourceLocale: string;
  /** The source text, or `null` while nobody has written it. */
  readonly source: string | null;
  /** How far each other language of the table is, by language tag, in the table's order of languages. */
  readonly status: Readonly<Record<string, StringStatus>>;
}

/**
 * The strings of the project's translation tables, for other modules: the service `core.translation/strings@1`,
 * version 1.1.
 *
 * @remarks
 * The service answers from the tables the person signed in may see; a table in a folder hidden from them does not
 * exist for it. Several tables are ordered by name, then by id. It reads the tables when asked, sharing the reads with
 * the rest of the page, so ask again after `subscribe` tells you something changed.
 *
 * @example
 * ```tsx
 * const strings = useService("core.translation/strings@1", "^1.0");
 * useEffect(() => {
 *   if (strings === null) return;
 *   let live = true;
 *   const read = (): void => void strings.find(key).then((found) => live && setLine(found[0]?.source ?? null));
 *   read();
 *   const stop = strings.subscribe(read);
 *   return () => { live = false; stop(); };
 * }, [strings, key]);
 * ```
 */
export interface TranslationStrings {
  /**
   * Finds every string with a key.
   *
   * @param key - the key, such as `quest.greeting`
   * @returns the strings of every visible table that has the key
   */
  readonly find: (key: string) => Promise<readonly StringInfo[]>;
  /**
   * Finds one string by the ids of its table and entry.
   *
   * @param table - the table's id
   * @param entry - the string's id within the table
   * @returns the string, or `null` when the table does not exist, is hidden, or has no such string
   */
  readonly string: (table: string, entry: string) => Promise<StringInfo | null>;
  /**
   * Finds the texts of a document, such as the lines of a scene, for a list, a preview or a search.
   *
   * @remarks
   * A view that lets a person type them shows `core.translation/owned-field@1` instead, which also knows what was
   * typed and not stored yet. A text whose line is not in the stored document is found too, since a new line may not
   * be saved yet. Since version 1.1.
   *
   * @param document - the document's id
   * @returns the strings by slot, such as `step.4f.text`; a slot nobody has written yet, or whose table is hidden,
   *   is missing
   */
  readonly ofDocument: (document: string) => Promise<Readonly<Record<string, StringInfo>>>;
  /**
   * Listens for changes of the project's documents.
   *
   * @param listener - called after a document was added, changed or removed
   * @returns a function that stops listening
   */
  readonly subscribe: (listener: () => void) => () => void;
}

// ----- core.translation/owned-texts@1 and core.translation/owned-field@1 -----

/**
 * A row of a translation table: where a text and its translations are kept. The `copy` of an `OwnedText.Slot` on the
 * server.
 */
export interface OwnedRowRef {
  /** The id of the table, the same as {@link StringInfo.table}. */
  readonly table: string;
  /** The row's id within the table, the same as {@link StringInfo.entry}. */
  readonly entry: string;
}

/**
 * One text a person typed, as a module's write action takes it.
 */
export interface OwnedTextEdit {
  /** The slot of the document the text belongs to, such as `step.4f.text`; the `slot` of its field. */
  readonly name: string;
  /** The text. */
  readonly text: string;
  /** The text the person saw when they began to type. The server refuses to write over any other one. */
  readonly shown: string;
  /**
   * The row the text was pasted from. Hand it to `OwnedText.Slot` as its `copy`: the server then copies that row's
   * translations along, as long as the row still has the same text. Absent for a typed text.
   */
  readonly copyOf?: OwnedRowRef;
}

/**
 * What {@link OwnedTextsSource.write} is called with: the natural input of a module's write action.
 */
export interface OwnedTextsWrite {
  /**
   * The id of the document the texts belong to. Store them there and nowhere else: a text typed before the view moved
   * on to another document is still sent.
   */
  readonly document: string;
  /** The texts, each slot at most once. */
  readonly texts: readonly OwnedTextEdit[];
}

/**
 * What the server has after a write, as `OwnedText.write` answers it: the `OwnedTextResult` of
 * `parison-module-translation-api`, which the module's action returns as it is.
 */
export interface OwnedTextsStored {
  /** The rows of the written slots; an empty text of a slot without a row has none. */
  readonly strings: readonly {
    /** The slot, the `name` of the edit. */
    readonly slot: string;
    /** The text the row has now. */
    readonly text: string;
  }[];
}

/**
 * The document whose lines have fields, and how a typed text reaches the server.
 */
export interface OwnedTextsSource {
  /** The open document; the handle of `useDocument` as it is. */
  readonly document: Pick<DocumentHandle<never>, "canEdit" | "dirty" | "history"> & {
    /** The content. */
    readonly content: unknown;
    /**
     * Changes the content; called to bring a deleted line back.
     *
     * @param update - computes the next content
     * @param options - the label for the undo history
     * @returns what became of the change
     */
    change(update: (current: unknown) => unknown, options?: ChangeOptions): unknown;
  };
  /**
   * Writes texts with the module's own action, which hands them to `OwnedText.write` on the server and returns its
   * result. The `run` function of `useAction` fits as it is.
   *
   * @remarks
   * The answer is the proof that the server has the texts, so it has to come from the server: a function that returns
   * nothing, or one that catches the action's error and goes on, does not compile. Let the error through; the field
   * shows its sentence, keeps the text and tries again. An answer without a written text, or with another one, counts
   * as no answer: the field says so and keeps the text, and the browser's console names the slot.
   *
   * @param typed - the document and the texts
   * @returns a promise of what the server has, which rejects when the action fails
   */
  readonly write: (typed: OwnedTextsWrite) => Promise<OwnedTextsStored>;
}

/**
 * What a text of the document is now, as its field shows it. The same object is returned until it changes.
 */
export interface OwnedTextView {
  /** The text: what the person typed, or the row's text; empty when nobody has written it. */
  readonly text: string;
  /**
   * Where it stands: `stored` when the server has it, `waiting` while it is on its way, `failed` when it could not be
   * sent and is tried again, `asked` when someone else changed it meanwhile and the person decides in its field.
   */
  readonly stage: "stored" | "waiting" | "failed" | "asked";
  /** The other person's text while the stage is `asked`, otherwise `null`. */
  readonly other: string | null;
  /** The server's sentence when it refused the text, empty when its answer did not confirm it, otherwise `null`. */
  readonly refusal: string | null;
}

/**
 * The first text of a line that was just added to the document, such as a pasted one or one typed into a new row.
 */
export interface OwnedNewText {
  /** The slot, as for the field. */
  readonly slot: string;
  /** The text. */
  readonly text: string;
  /** The place of the line in the document's content, as for the field. */
  readonly place: JsonPath;
  /** The line's name, already translated, as for the field; said when someone else deletes the line. */
  readonly label: string;
  /**
   * The row the text was copied from, from {@link OwnedTexts.rowOf} where it was copied, so that its translations come
   * along; `null` or absent for a new text, or one that came from another project.
   */
  readonly copyOf?: OwnedRowRef | null;
}

/**
 * The texts of the open document, for the parts of a view that show or add texts without a field: a list of lines,
 * a preview, copy and paste. What is typed and not stored yet counts as the text everywhere.
 *
 * @remarks
 * Handed to the view by `onTexts` of `core.translation/owned-texts@1`.
 *
 * @example
 * ```ts
 * // Copy: the visible text, and its row while the row has that text.
 * const copied = { text: texts.read(slot)?.text ?? "", copyOf: texts.rowOf(slot) };
 * // Paste: add the line with a new id, then hand its first text over.
 * document.change(addLine(id), { label: t("paste") });
 * texts.begin([{ slot: `step.${id}.text`, place: ["steps", { id }], label: t("line"), ...copied }]);
 * ```
 */
export interface OwnedTexts {
  /**
   * Returns the text of a slot as its field shows it.
   *
   * @param slot - the slot
   * @returns the text, or `null` while the rows were not read yet, which is no empty text
   */
  readonly read: (slot: string) => OwnedTextView | null;
  /**
   * Returns the row of a slot, for a copy whose translations come along.
   *
   * @param slot - the slot
   * @returns the row, or `null` when the slot has none or the person typed another text that is not stored yet
   */
  readonly rowOf: (slot: string) => OwnedRowRef | null;
  /**
   * Listens for changes of any text, of the rows and of whether they were read.
   *
   * @param listener - called after a change
   * @returns a function that stops listening
   */
  readonly subscribe: (listener: () => void) => () => void;
  /**
   * Takes the first texts of lines that were just added and sends them at once. They are kept in the browser until the
   * server has them, like typed ones. They are no entry of the undo history: undoing the addition takes the line away,
   * which sets its text aside on the server.
   *
   * @param texts - the texts, each slot at most once
   */
  readonly begin: (texts: readonly OwnedNewText[]) => void;
  /**
   * Sends every text again that is not stored yet, such as one the server refused, for a "Try again" outside a field
   * or once the person may edit again. A text someone else changed meanwhile still waits for the person.
   */
  readonly retry: () => void;
}

/**
 * The properties of `core.translation/owned-texts@1`, which connects a view with the fields of its texts.
 *
 * @remarks
 * Rendered once per editor, at the top of the element that scrolls the lines. It takes no space until someone else
 * deletes a line the person is writing in; it then shows their text there, with "Bring it back" and "Let it go".
 *
 * The view renders it as long as fields are open, because it is what sends the texts and reads the stored ones. Wrap
 * the source in `useMemo`.
 *
 * @example
 * ```tsx
 * // The action's input has the components "document" and "texts", and its output is the OwnedTextResult.
 * const WRITE_TEXTS = actionRef<OwnedTextsWrite, OwnedTextsStored>("acme.scenes.write_texts", 1);
 *
 * const document = useDocument(SCENE);
 * const { run } = useAction(WRITE_TEXTS);
 * const texts = useMemo<OwnedTextsSource>(() => ({ document, write: run }), [document, run]);
 *
 * <ProvidedOutlet slot="core.translation/owned-texts@1" props={{ texts }} />
 * ```
 */
export interface OwnedTextsProps {
  /** The document and the write function. They are one object so that a failed write reaches the fields. */
  readonly texts: OwnedTextsSource;
  /**
   * Receives the texts of the document once they can be used, and `null` when the component goes away. Pass a stable
   * function, such as the setter of `useState`.
   *
   * @defaultValue none
   */
  readonly onTexts?: (texts: OwnedTexts | null) => void;
}

/**
 * The properties of `core.translation/owned-field@1`, the field a person types the text of a line in.
 *
 * @remarks
 * The text is a row of the project's translation table that belongs to the document, so translators find it there and
 * the line itself only keeps its id. The field shows the row's text, keeps what is typed in the browser until the
 * server has it, says where it stands, and names the languages that still miss it while the cursor is in it. Typing is
 * undone in one order with the document's own changes.
 *
 * Needs `core.translation/owned-texts@1` in the same view; without it the field shows nothing and takes no typing.
 *
 * @example
 * ```tsx
 * <ProvidedOutlet
 *   slot="core.translation/owned-field@1"
 *   props={{ slot: `step.${line.id}.text`, place: ["steps", { id: line.id }], label: t("line") }}
 *   absent={<p>{t("needsTranslation")}</p>}
 * />
 * ```
 */
export interface OwnedFieldProps {
  /** The slot of the document the text belongs to, as the module's Java side declares it, such as `step.4f.text`. */
  readonly slot: string;
  /** The place of the line in the document's content; its elements are named by their `id`. */
  readonly place: JsonPath;
  /** The field's name, already translated, such as "Line". */
  readonly label: string;
  /**
   * What the empty field says, already translated.
   *
   * @defaultValue nothing
   */
  readonly placeholder?: string;
  /**
   * Whether the name is only read by screen readers, for a list in which every line looks the same.
   *
   * @defaultValue `false`
   */
  readonly hideLabel?: boolean;
}

declare module "@parison/module-sdk" {
  interface SlotTypes {
    /** Connects a view with the fields of its texts. */
    "core.translation/owned-texts@1": ProvidedComponent<OwnedTextsProps>;
    /** The field a person types the text of a line in. */
    "core.translation/owned-field@1": ProvidedComponent<OwnedFieldProps>;
    /** Blocks shown in the context of the string in focus. */
    "core.translation/context@1": EntryContextBlock;
    /** Columns shown in the grid after the languages. */
    "core.translation/columns@1": EntryColumn;
    /** Documents offered as the speaker of a line. */
    "core.translation/speaker-field@1": SpeakerField;
  }

  interface ServiceTypes {
    /** The strings of the project's tables, version 1.1. */
    "core.translation/strings@1": TranslationStrings;
  }
}
