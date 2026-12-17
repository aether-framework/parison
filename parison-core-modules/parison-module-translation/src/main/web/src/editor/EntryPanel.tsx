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
 * The details panel of the grid: a drawer beside the grid with the context of the string in focus that the grid shows
 * only as hints, its key, note, speaker and maximum length, where people who write the source edit them.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useRef, useState } from "react";
import type { KeyboardEvent, ReactElement } from "react";

import { openDocument, useDraft, useViewState } from "@parison/module-sdk";
import type { ChangeOptions } from "@parison/module-sdk";
import { Button, Combobox, IconButton, Input, Label, Tabs, Textarea, cn } from "@parison/ui";
import type { ComboboxOption } from "@parison/ui";
import { ArrowUpRight, LockKeyhole, X } from "lucide-react";

import { messages } from "../messages.ts";
import {
  MAX_KEY_LENGTH,
  isValidMaxLength,
  isOwned,
  isValidSpeaker,
  keyProblem,
  renameKey,
  setMaxLength,
  setNote,
  setSpeaker,
  setSpeakerRef,
  speakerRefOf,
  textOf,
} from "../table.ts";
import type { EntryOwner, KeyProblem, TranslationEntry, TranslationTable } from "../table.ts";
import { displayLanguage } from "./document.ts";
import { EntryHistory, useStringHistory } from "./history/StringHistory.tsx";
import { speakerName, useOwnerWords, useSpeakers } from "./speakers.tsx";
import type { Speakers } from "./speakers.tsx";
import { useStructuralQuestions } from "./structural.ts";
import { attempt } from "./work/Focus.tsx";
import { READING } from "./work/words.ts";

/**
 * The properties of {@link EntryPanel}.
 */
export interface EntryPanelProps {
  /** The table. */
  readonly table: TranslationTable;
  /** The string in focus, or `null` when no string is. */
  readonly entry: TranslationEntry | null;
  /** Whether the string in focus is a new one that has no key yet. */
  readonly draft: boolean;
  /** Whether the person may change the string's details: its key, note, speaker and maximum length. */
  readonly canEdit: boolean;
  /**
   * Why the details are read-only when the table itself is not, such as a rule that lets the person change only some
   * languages; the general sentence is shown without it.
   *
   * @defaultValue the general sentence
   */
  readonly readOnlyReason?: string;
  /** The interface language. */
  readonly uiLanguage: string;
  /** The working language, whose text is shown under the source. */
  readonly working: string;
  /**
   * Changes a string's details, as one step of the undo history; what was typed for a string someone else removed
   * meanwhile is kept.
   *
   * @param seen - the string as the panel shows it
   * @param text - what the person typed or chose
   * @param update - the change of the table
   * @param options - the label of the step
   */
  readonly change: (seen: TranslationEntry, text: string, update: (table: TranslationTable) => TranslationTable, options: ChangeOptions) => void;
  /**
   * Tells whether someone else removed a string the panel showed.
   *
   * @param id - the string's id
   * @returns whether it is gone
   */
  readonly isGone: (id: string) => boolean;
  /**
   * Tells the person that what they typed cannot be kept: their string was removed, and the text breaks a rule.
   *
   * @param seen - the string as the panel showed it
   * @param text - the text
   */
  readonly onNotKept: (seen: TranslationEntry, text: string) => void;
  /** Closes the panel; the focus returns to the grid. */
  readonly onClose: () => void;
  /**
   * Deletes the string, with the grid's undo toast.
   *
   * @param id - the string's id
   */
  readonly onRemove: (id: string) => void;
}

/**
 * Says what is wrong with a key.
 *
 * @param t - the module's translate function
 * @param problem - the problem, or `null`
 * @returns the sentence, or `null` for a valid key
 */
function keyMessage(t: ReturnType<typeof messages.useT>, problem: KeyProblem | null): string | null {
  switch (problem) {
    case null:
      return null;
    case "empty":
      return t("edit.keyEmpty");
    case "tooLong":
      return t("edit.keyTooLong", { max: MAX_KEY_LENGTH });
    case "invalidCharacters":
      return t("edit.keyInvalid");
    case "duplicate":
      return t("edit.keyDuplicate");
  }
}

/**
 * Tells whether a string is set aside only because its document no longer has the line, so the document can be opened.
 *
 * @param owner - the string's owner
 * @returns `true` if so
 */
function onlyLineGone(owner: EntryOwner): boolean {
  return owner.aside.length === 1 && owner.aside[0] === "slot-gone";
}

/**
 * The details panel.
 *
 * @remarks
 * It follows the focus in the grid and stays open while people move from string to string. Each field keeps what is
 * typed until it is left or Enter is pressed, and is then saved as one step of the undo history; a value that breaks
 * a rule stays in the field with the reason under it and is not saved. Escape closes the panel and gives the grid the
 * focus back. People who may only read the table see the same details, without fields to change.
 *
 * @param props - the string, the table and what the panel may do
 * @returns the panel
 */
export function EntryPanel(props: EntryPanelProps): ReactElement {
  const t = messages.useT();
  const questions = useStructuralQuestions();
  const { entry, table } = props;
  const name = (tag: string): string => displayLanguage(tag, props.uiLanguage);
  const headingId = useId();
  const [tab, setTab] = useViewState<"details" | "history">("panelTab", "details");
  const [historyFilter, setHistoryFilter] = useViewState("panelHistoryFilter", "all");
  const shown = entry !== null && !props.draft ? entry : null;
  const history = useStringHistory(table, shown?.id ?? "", shown !== null);
  const speakers = useSpeakers();
  const ownerWords = useOwnerWords(shown);

  const onKeyDown = (event: KeyboardEvent<HTMLElement>): void => {
    if (event.key === "Escape" && !event.defaultPrevented) {
      event.preventDefault();
      event.stopPropagation();
      props.onClose();
    }
  };

  let body: ReactElement;
  if (entry === null || props.draft) {
    body = <p className="text-ui text-text-secondary">{props.draft ? t("panel.draft") : t("panel.none")}</p>;
  } else {
    const source = textOf(entry, table.sourceLocale);
    const working = props.working === table.sourceLocale ? undefined : textOf(entry, props.working);
    const id = entry.id;
    // Where a line is said comes with its speaker and its limit from the document it belongs to; a change here would
    // go with the document's next save.
    const context = ownerWords !== null && typeof entry["context"] === "string" ? entry["context"] : null;
    const canEditLine = props.canEdit && context === null;
    const removal = { isGone: () => props.isGone(id), onNotKept: (text: string) => props.onNotKept(entry, text) };
    body = (
      <div className="flex flex-col gap-5">
        <section className="flex flex-col gap-2">
          <p className="flex flex-col gap-0.5">
            <span className="text-caption text-text-secondary">{t("edit.source", { language: name(table.sourceLocale) })}</span>
            <span lang={table.sourceLocale} dir="auto" className={cn("whitespace-pre-wrap text-foreground", READING)}>
              {source ?? t("grid.noSource")}
            </span>
          </p>
          {working === undefined ? null : (
            <p className="flex flex-col gap-0.5">
              <span className="text-caption text-text-secondary">{name(props.working)}</span>
              <span lang={props.working} dir="auto" className={cn("whitespace-pre-wrap text-foreground", READING)}>
                {working}
              </span>
            </p>
          )}
        </section>
        {props.canEdit ? null : <p className="text-caption text-text-secondary">{props.readOnlyReason ?? t("panel.readOnly")}</p>}
        {ownerWords === null ? null : (
          <p data-owner="" className="flex items-start gap-2 text-caption text-text-secondary">
            <LockKeyhole aria-hidden className="mt-0.5 size-3.5 shrink-0" />
            <span className="flex flex-col items-start gap-1">
              <span>{ownerWords.sentence}</span>
              {ownerWords.owner.retired && !onlyLineGone(ownerWords.owner) ? null : (
                // The owner's editor is where the string's document lives; the key and removal are changed there.
                <Button variant="link" size="sm" className="h-auto gap-1 p-0" onClick={() => openDocument(ownerWords.owner.document)}>
                  {ownerWords.name === null ? t("owned.openUnknown") : t("owned.open", { owner: ownerWords.name })}
                  <ArrowUpRight aria-hidden className="size-3.5" />
                </Button>
              )}
            </span>
          </p>
        )}
        {context === null ? null : (
          <p className="flex flex-col gap-0.5">
            <span className="text-caption text-text-secondary">{t("owned.context")}</span>
            <span dir="auto" className="whitespace-pre-wrap text-ui text-foreground">
              {context}
            </span>
          </p>
        )}
        <Field
          key={`key ${id}`}
          {...removal}
          label={t("panel.key")}
          hint={t("panel.keyHint")}
          value={entry.key}
          mono
          // A string of a module document keeps its key: the game and the module find it by that key.
          readOnly={!props.canEdit || isOwned(entry)}
          check={(value) => (value === entry.key ? null : keyMessage(t, keyProblem(table, value, id)))}
          // The game finds its texts by key: anybody who does not write the source is asked first.
          ask={(value) => questions.renameKey(entry.key, value)}
          save={(value) => props.change(entry, value, (current) => attempt(current, (each) => renameKey(each, id, value)), { label: t("change.rename") })}
        />
        <Field
          key={`note ${id}`}
          {...removal}
          label={t("panel.note")}
          placeholder={t("panel.notePlaceholder")}
          value={entry.note ?? ""}
          multiline
          readOnly={!props.canEdit}
          save={(value) => props.change(entry, value, (current) => attempt(current, (each) => setNote(each, id, value)), { label: t("change.note") })}
        />
        {speakers.offered && canEditLine ? (
          <SpeakerPicker
            key={`speaker ${id}`}
            entry={entry}
            speakers={speakers}
            onChoose={(choice) =>
              props.change(
                entry,
                choice.kind === "none" ? "" : choice.name,
                (current) =>
                  attempt(current, (each) =>
                    choice.kind === "ref"
                      ? setSpeakerRef(each, id, { document: choice.id, name: choice.name })
                      : setSpeaker(each, id, choice.kind === "name" ? choice.name : ""),
                  ),
                { label: t("change.speaker") },
              )
            }
          />
        ) : (
          <Field
            key={`speaker ${id}`}
            {...removal}
            label={t("panel.speaker")}
            placeholder={t("panel.speakerPlaceholder")}
            value={speakerName(speakers, entry) ?? ""}
            {...(context === null ? {} : { hint: t("owned.fromDocument") })}
            readOnly={!canEditLine}
            check={(value) => (value === "" || isValidSpeaker(value) ? null : t("panel.speakerInvalid"))}
            save={(value) =>
              // The name shown is the speaker document's current one; keeping it as it is keeps the document.
              value === (speakerName(speakers, entry) ?? "")
                ? undefined
                : props.change(entry, value, (current) => attempt(current, (each) => setSpeaker(each, id, value)), { label: t("change.speaker") })
            }
          />
        )}
        <Field
          key={`max ${id}`}
          {...removal}
          label={t("panel.maxLength")}
          hint={context === null ? t("panel.maxLengthHint") : t("owned.fromDocument")}
          value={entry.maxLength === undefined ? "" : String(entry.maxLength)}
          numeric
          readOnly={!canEditLine}
          check={(value) => (value.trim() === "" || (/^\d+$/.test(value.trim()) && isValidMaxLength(Number(value.trim()))) ? null : t("panel.maxLengthInvalid"))}
          save={(value) =>
            props.change(
              entry,
              value,
              (current) => attempt(current, (each) => setMaxLength(each, id, value.trim() === "" ? undefined : Number(value.trim()))),
              { label: t("change.maxLength") },
            )
          }
        />
        {props.canEdit && !isOwned(entry) ? (
          <div>
            <Button type="button" variant="destructive-inline" size="sm" onClick={() => props.onRemove(id)}>
              {t("panel.remove")}
            </Button>
          </div>
        ) : null}
      </div>
    );
  }

  return (
    <aside
      aria-labelledby={headingId}
      onKeyDown={onKeyDown}
      className={cn(
        "flex min-h-0 w-full shrink-0 flex-col border-s border-border bg-glass-solid",
        "@max-[48rem]/editor:absolute @max-[48rem]/editor:inset-y-0 @max-[48rem]/editor:end-0 @max-[48rem]/editor:z-40",
        "@max-[48rem]/editor:shadow-[0_24px_48px_-28px_rgb(0_0_0/0.5)] @min-[48rem]/editor:w-[22.5rem]",
      )}
    >
      <header className="flex shrink-0 items-center gap-2 border-b border-border px-4 py-2">
        <h2 id={headingId} tabIndex={-1} className="min-w-0 flex-1 truncate text-heading text-foreground outline-none">
          {t("panel.title")}
          {entry === null || props.draft ? null : <span className="sr-only">: {entry.key}</span>}
        </h2>
        <IconButton label={t("panel.close")} icon={<X />} onClick={props.onClose} />
      </header>
      {shown === null ? (
        <div className="min-h-0 flex-1 overflow-y-auto px-4 py-4">{body}</div>
      ) : (
        <Tabs.Root value={tab} onValueChange={(next) => setTab(next === "history" ? "history" : "details")} className="flex min-h-0 flex-1 flex-col">
          <Tabs.List aria-label={t("panel.title")} className="shrink-0 px-3">
            <Tabs.Trigger value="details">{t("history.tabDetails")}</Tabs.Trigger>
            <Tabs.Trigger value="history">
              {history.view.status === "ready" && history.events.length > 0
                ? t("history.tabHistory", { count: history.view.hasMore ? `${history.events.length}+` : history.events.length })
                : t("history.titleEntry")}
            </Tabs.Trigger>
          </Tabs.List>
          <Tabs.Content value="details" className="min-h-0 flex-1 overflow-y-auto px-4 py-4">
            {body}
          </Tabs.Content>
          <Tabs.Content value="history" className="flex min-h-0 flex-1 flex-col">
            <EntryHistory
              table={table}
              entry={shown}
              history={history}
              filter={historyFilter}
              onFilter={setHistoryFilter}
              canEdit={props.canEdit}
              uiLanguage={props.uiLanguage}
            />
          </Tabs.Content>
        </Tabs.Root>
      )}
    </aside>
  );
}

/**
 * One field of the panel, saved when it is left or with Enter; a field that asks first puts the stored value back
 * when the person declines. Typing not saved yet is saved too when the page goes away, before a save and when the
 * field goes away, unless it fails the check or needs the question: then it stays, counted as unsaved. When someone else
 * removed the string meanwhile, the field goes with it: its text is kept with the string, or the person reads it once more.
 *
 * @param props - the label, the value, how it is checked and saved, what happens when its string is gone, and how it looks
 * @returns the field
 */
function Field(props: {
  readonly label: string;
  readonly value: string;
  readonly hint?: string;
  readonly placeholder?: string;
  readonly multiline?: boolean;
  readonly mono?: boolean;
  readonly numeric?: boolean;
  readonly readOnly: boolean;
  readonly check?: (value: string) => string | null;
  readonly ask?: (value: string) => Promise<boolean>;
  readonly save: (value: string) => void;
  readonly isGone: () => boolean;
  readonly onNotKept: (value: string) => void;
}): ReactElement {
  const id = useId();
  const hintId = useId();
  const [draft, setDraft] = useState(props.value);
  const [problem, setProblem] = useState<string | null>(null);
  // Whether the field holds typing of the person's that is not saved yet.
  const [typed, setTyped] = useState(false);
  const editing = useRef(false);
  // While the question is open the field loses the focus to it; that blur saves nothing.
  const asking = useRef(false);

  // Someone else's change shows at once, unless the person is typing in the field.
  useEffect(() => {
    if (!editing.current) {
      setDraft(props.value);
      setProblem(null);
    }
  }, [props.value]);

  const commit = (): void => {
    if (asking.current) {
      return;
    }
    editing.current = false;
    setTyped(false);
    if (draft === props.value) {
      setProblem(null);
      return;
    }
    const message = props.check?.(draft) ?? null;
    setProblem(message);
    if (message === null) {
      const value = props.mono ? draft : draft.trim() === "" ? "" : draft;
      if (props.ask === undefined) {
        props.save(value);
      } else {
        // A change the person decides against after the question goes back to what is stored.
        asking.current = true;
        void props.ask(value).then((go) => {
          asking.current = false;
          if (go) {
            props.save(value);
          } else {
            setDraft(props.value);
          }
        });
      }
    }
  };

  // Typing is the person's until it is saved: never shown as saved, saved when the page goes away or the field goes.
  // A text that fails the check, or one that needs the person's answer to a question first, stays in the field.
  useDraft(
    `entry:${id}`,
    !typed || draft === props.value
      ? null
      : {
          flush: () => {
            if (asking.current) return false;
            const message = props.check?.(draft) ?? null;
            if (message !== null || props.ask !== undefined) {
              // Looked at a moment later, once the page shows what the string's removal left: whether the string comes
              // back is asked of the person then, and that question answers the one about a new key too.
              queueMicrotask(() => {
                if (!props.isGone()) return;
                if (message === null) props.save(draft);
                else props.onNotKept(draft);
              });
            }
            if (message !== null) {
              setProblem(message);
              return false;
            }
            if (props.ask !== undefined) return false;
            commit();
            return true;
          },
        },
  );

  const shared = {
    id,
    value: draft,
    readOnly: props.readOnly,
    placeholder: props.readOnly ? undefined : props.placeholder,
    "aria-invalid": problem === null ? undefined : true,
    "aria-describedby": problem !== null || props.hint !== undefined ? hintId : undefined,
    onFocus: () => {
      editing.current = true;
    },
    onBlur: commit,
  };
  return (
    <div className="flex flex-col gap-1.5">
      <Label htmlFor={id} className="text-ui">{props.label}</Label>
      {props.multiline ? (
        <Textarea
          {...shared}
          rows={3}
          onChange={(event) => {
            setDraft(event.target.value);
            setTyped(true);
          }}
          onKeyDown={(event) => {
            if (event.key === "Enter" && (event.ctrlKey || event.metaKey)) {
              event.preventDefault();
              commit();
            }
          }}
          className="text-ui"
        />
      ) : (
        <Input
          {...shared}
          inputMode={props.numeric ? "numeric" : undefined}
          spellCheck={!props.mono}
          onChange={(event) => {
            setDraft(event.target.value);
            setTyped(true);
            setProblem(null);
          }}
          onKeyDown={(event) => {
            if (event.key === "Enter" && !event.nativeEvent.isComposing) {
              event.preventDefault();
              commit();
            }
          }}
          className={cn("text-ui", props.mono && "font-mono text-caption")}
        />
      )}
      {problem !== null || props.hint !== undefined ? (
        <p id={hintId} role={problem === null ? undefined : "alert"} className={cn("text-caption", problem === null ? "text-text-secondary" : "text-destructive")}>
          {problem ?? props.hint}
        </p>
      ) : null}
    </div>
  );
}

/** What the person picked in the speaker field. */
type SpeakerPick =
  | { readonly kind: "ref"; readonly id: string; readonly name: string }
  | { readonly kind: "name"; readonly name: string }
  | { readonly kind: "none" };

/** The value of the choice "no speaker". */
const NO_SPEAKER = "none";

/** The prefix of the value of a speaker document; its id follows. */
const REF_PREFIX = "ref:";

/** The prefix of the value of a typed name; the name follows. */
const NAME_PREFIX = "name:";

/**
 * The speaker field when modules offer speakers: a list of them by name to pick from, which also takes a typed name.
 *
 * @remarks
 * Picking a document stores its reference with its current name; typing a name stores the name alone. The string's
 * own speaker is always among the choices, so the field shows it even when its document is no longer offered.
 *
 * @param props - the string, the speakers, and what a pick does
 * @returns the field
 */
function SpeakerPicker(props: {
  readonly entry: TranslationEntry;
  readonly speakers: Speakers;
  readonly onChoose: (pick: SpeakerPick) => void;
}): ReactElement {
  const t = messages.useT();
  const id = useId();
  const { entry, speakers } = props;
  const ref = speakerRefOf(entry);
  const typed = entry.speaker ?? null;
  const options: ComboboxOption[] = speakers.choices.map((choice) => ({
    value: `${REF_PREFIX}${choice.id}`,
    label: choice.name,
    description: choice.detail === null ? choice.module : `${choice.detail} · ${choice.module}`,
  }));
  if (ref !== null && !speakers.byId.has(ref)) {
    options.unshift({ value: `${REF_PREFIX}${ref}`, label: speakerName(speakers, entry) ?? t("owned.speakerMissing"), description: t("owned.speakerMissing") });
  }
  if (ref === null && typed !== null) {
    options.unshift({ value: `${NAME_PREFIX}${typed}`, label: typed, description: t("owned.speakerTyped") });
  }
  options.push({ value: NO_SPEAKER, label: t("owned.speakerNone") });
  const value = ref !== null ? `${REF_PREFIX}${ref}` : typed !== null ? `${NAME_PREFIX}${typed}` : null;

  const choose = (next: string): void => {
    if (next === value) {
      return;
    }
    if (next === NO_SPEAKER) {
      props.onChoose({ kind: "none" });
    } else if (next.startsWith(REF_PREFIX)) {
      const document = next.slice(REF_PREFIX.length);
      props.onChoose({ kind: "ref", id: document, name: speakers.byId.get(document)?.name ?? speakerName(speakers, entry) ?? "" });
    } else if (next.startsWith(NAME_PREFIX)) {
      props.onChoose({ kind: "name", name: next.slice(NAME_PREFIX.length) });
    }
  };

  return (
    <div className="flex flex-col gap-1.5">
      <Label htmlFor={id} className="text-ui">{t("panel.speaker")}</Label>
      <Combobox
        id={id}
        value={value}
        options={options}
        onValueChange={choose}
        acceptTyped={(text) => {
          const name = text.trim();
          return name !== "" && isValidSpeaker(name) ? `${NAME_PREFIX}${name}` : null;
        }}
        placeholder={t("panel.speakerPlaceholder")}
      />
    </div>
  );
}
