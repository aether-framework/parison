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
 * The field that edits one cell of the grid in place: a translation with its source pinned above it and the length
 * and placeholders below it, a source text, or the key of a new string.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useLayoutEffect, useRef, useState } from "react";
import type { KeyboardEvent, ReactElement } from "react";

import { useDraft, useToast } from "@parison/module-sdk";
import { Input, StateIcon, Textarea, cn } from "@parison/ui";

import { codePointLength, placeholders } from "../checks.ts";
import { messages } from "../messages.ts";
import { READING } from "./work/words.ts";

/**
 * Where the focus goes after an edit is committed: down a row, sideways, or nowhere.
 */
export type CommitMove = "down" | "right" | "left" | "none";

/**
 * The source a translation is written against, pinned above the field so it is read where it is translated.
 */
export interface PinnedSource {
  /** The source text, or `undefined` when the string has none yet. */
  readonly text: string | undefined;
  /** The source language's tag, for the `lang` of the text. */
  readonly locale: string;
  /** The source language's name in the interface language. */
  readonly name: string;
}

/**
 * The properties of {@link CellEditor}.
 */
export interface CellEditorProps {
  /** The text the field starts with. */
  readonly initial: string;
  /**
   * The text as stored now, which may move while the person types when someone else saves; absent for a key.
   *
   * @remarks
   * A field the person has not changed follows it: nothing of theirs is at stake, so they go on from what is stored.
   * When it moves away under a text the person changed, the field says so under the text. Enter keeps the person's
   * text, Escape takes the stored one, and leaving the field by Tab or by the pointer decides nothing: the text is
   * handed to {@link CellEditorProps.onHold}.
   */
  readonly current?: string;
  /**
   * The open conflict of the cell, when the person's unsaved text met another person's save of it; `initial` is then
   * the person's text and `current` the other one.
   *
   * @remarks
   * The field says that the text changed meanwhile from the start. Enter stores what the field holds, which decides the
   * conflict for it; Escape takes the other text and drops the person's; leaving the field, by Tab as well, decides
   * nothing: the conflict waits with what the field held, handed to {@link CellEditorProps.onHold}.
   */
  readonly conflict?: { readonly take: () => void };
  /** The accessible name of the field. */
  readonly label: string;
  /** Whether the text may span lines; a key may not. */
  readonly multiline: boolean;
  /** Whether the text is a key, set monospaced. */
  readonly mono?: boolean;
  /** The language of the text, for line breaking, hyphenation and the input method; absent for a key. */
  readonly lang?: string;
  /** What the empty field shows. */
  readonly placeholder?: string;
  /** The source of a translation, shown above the field with its placeholders below; absent for a source text or a key. */
  readonly source?: PinnedSource;
  /** The string's maximum length in code points, for the length meter. */
  readonly maxLength?: number;
  /**
   * Checks the text before it is committed.
   *
   * @defaultValue every text is accepted
   * @param text - the text
   * @returns what is wrong, already translated, or `null` when the text can be committed
   */
  readonly validate?: (text: string) => string | null;
  /**
   * Called with the text when the edit is committed.
   *
   * @param text - the text
   * @param move - where the focus goes next; `none` when the field lost the focus
   * @returns `false` when the text could be put nowhere, as while the table cannot be changed: the field then stays
   *   open with the text and says so; anything else ends the edit
   */
  readonly onCommit: (text: string, move: CommitMove) => boolean;
  /**
   * Called when the person leaves a field whose text met another person's save, by Tab or by the pointer: keeps the
   * text as the person's version without deciding between the two.
   *
   * @defaultValue nothing keeps the text: leaving says in a notice what was not stored and offers to store it
   * @param text - the text
   * @param move - where the focus goes next; `none` when the field lost the focus
   * @returns `true` when the text is kept and the edit is over
   */
  readonly onHold?: (text: string, move: CommitMove) => boolean;
  /**
   * Called when the field goes away under a text the person changed and no key or pointer of theirs ended the edit,
   * as when another person removes the string or the view is replaced.
   *
   * @defaultValue the text is dropped
   * @param text - the text
   */
  readonly onAbandon?: (text: string) => void;
  /**
   * Called when the edit is canceled: with Escape, or by leaving the field with a text that does not pass the check.
   *
   * @param byKey - `true` for Escape, `false` when the field lost the focus
   */
  readonly onCancel: (byKey: boolean) => void;
  /**
   * Whether committing creates something, such as the key of a new string: then only the person's Enter, Tab or
   * leaving the field commits. The page going away, a save or the field going away never creates it; the typing only
   * keeps the document from reading as saved.
   *
   * @defaultValue `false`
   */
  readonly creates?: boolean;
}

/**
 * Tells whether a key event belongs to an input method's composition, such as typing Japanese: its Enter picks a
 * conversion and must not commit the edit.
 *
 * @param event - the event
 * @returns `true` while composing
 */
function composing(event: KeyboardEvent<HTMLElement>): boolean {
  return event.nativeEvent.isComposing || event.keyCode === 229;
}

/**
 * Edits the text of a cell.
 *
 * @remarks
 * Enter commits and moves down; Tab and Shift+Tab commit and move sideways; Shift+Enter or Alt+Enter starts a new line
 * in a multiline text; Escape cancels. Leaving the field commits it, or cancels it when the check fails. The field
 * takes the focus when it appears, with the caret at the end. Keys pressed while an input method composes are left
 * to it. A check that fails shows its message under the field and keeps the edit open.
 *
 * When another person's save meets the text, only the two keys the note under the field names decide: Enter keeps the
 * person's text, Escape takes the other. Tab and leaving the field move on and decide nothing; the person's text is
 * kept as their version of the cell. A field the person has not changed is never part of this: it shows what is
 * stored, also when that changes while the field is open. A field that goes away under a changed text, because its
 * string was removed or the view was replaced, commits it as leaving would, and hands it on rather than dropping it
 * where that cannot be. The page going away and a save commit the text the same way; a text that fails the check or
 * met another person's save stays in the field, and the document does not read as saved meanwhile.
 *
 * A translation is edited the way focus mode edits it: the source sits above the field, and below it the length
 * against the string's maximum and the source's placeholders, each marked as used or offered for insertion with a
 * click or Ctrl/⌘+Alt+1 to 9.
 *
 * @param props - the start text, the label, the source, the check and the callbacks
 * @returns the field
 */
export function CellEditor(props: CellEditorProps): ReactElement {
  const { initial, multiline, validate, onCommit, onCancel, source, maxLength } = props;
  const t = messages.useT();
  const [text, setText] = useState(initial);
  const [problem, setProblem] = useState<string | null>(null);
  // The stored text the field's text is written on top of, to notice another person's save that moves it under the
  // typing.
  const [base, setBase] = useState(props.current);
  const conflict = props.conflict;
  if (conflict === undefined && props.current !== undefined && props.current !== base && text === base) {
    // Nothing was changed here: the field goes on from what is stored now.
    setBase(props.current);
    setText(props.current);
  }
  const changedMeanwhile = props.current !== undefined && (conflict !== undefined || props.current !== base) && text !== props.current;
  // Whether another person's save met a text of the person's, so that only Enter and Escape may decide.
  const undecided = conflict !== undefined || changedMeanwhile;
  // What the unmount needs of the last render.
  const latest = useRef({ text, own: text !== (props.current ?? initial) || conflict !== undefined, onAbandon: props.onAbandon });
  useEffect(() => {
    latest.current = { text, own: text !== (props.current ?? initial) || conflict !== undefined, onAbandon: props.onAbandon };
  });
  const toast = useToast();
  const done = useRef(false);
  // Whether the last commit found no place for the text, so the field must stay open with it.
  const refused = useRef(false);
  const fieldRef = useRef<HTMLTextAreaElement & HTMLInputElement>(null);
  const messageId = useId();
  const metaId = useId();

  useEffect(() => {
    const field = fieldRef.current;
    if (field !== null) {
      field.focus({ preventScroll: true });
      field.setSelectionRange(field.value.length, field.value.length);
    }
  }, []);

  const mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      // The field goes away without a key or the pointer having ended the edit. Looked at a moment later, so that
      // an effect React runs twice in development is not taken for the field going away.
      queueMicrotask(() => {
        const last = latest.current;
        if (!mounted.current && !done.current && last.own) {
          done.current = true;
          last.onAbandon?.(last.text);
        }
      });
    };
  }, []);

  const sourcePlaceholders = source?.text === undefined ? [] : [...new Set(placeholders(source.text))];

  const commit = (move: CommitMove): boolean => {
    refused.current = false;
    const message = validate?.(text) ?? null;
    if (message !== null) {
      setProblem(message);
      return false;
    }
    done.current = true;
    conflict?.take();
    if (onCommit(text, move) === false) {
      // The text could be put nowhere: it stays here, and the field says so.
      done.current = false;
      refused.current = true;
      setProblem(t("edit.cannotStore"));
      return false;
    }
    return true;
  };

  // Typing is the person's until it is committed: never shown as saved, committed when the page goes away, before a
  // save and when the field goes away, as leaving it would. A text that fails the check, one that meets another
  // person's save and one with no place stays in the field instead, counted as unsaved.
  const draftId = useId();
  // Set as the field goes away, before the draft's last flush (layout cleanups run in order): a field that goes away
  // hands its text to the abandon path, which knows whether the string is still there.
  const unmounting = useRef(false);
  useLayoutEffect(() => {
    unmounting.current = false;
    return () => {
      unmounting.current = true;
    };
  }, []);
  useDraft(
    `cell:${draftId}`,
    text === (props.current ?? initial) && conflict === undefined
      ? null
      : {
          flush: () => {
            if (done.current) return true;
            if (undecided || props.creates === true) return false;
            if (unmounting.current && props.onAbandon !== undefined) return false;
            return commit("none");
          },
        },
  );

  /**
   * Leaves the field without deciding between the person's text and the other one.
   *
   * @param move - where the focus goes next
   */
  const leave = (move: CommitMove): void => {
    done.current = true;
    if (props.onHold?.(text, move) === true) {
      return;
    }
    if (text !== props.current && props.current !== undefined) {
      // Nothing could keep the text: say what was not stored, with a way to store it anyway.
      const typed = text;
      toast({ kind: "info", message: t("edit.notStored", { text: typed, place: props.label, current: props.current }), action: { label: t("edit.useMine"), run: () => void onCommit(typed, "none") } });
    }
    onCancel(move !== "none");
  };

  const insert = (placeholder: string): void => {
    const field = fieldRef.current;
    const start = field?.selectionStart ?? text.length;
    const end = field?.selectionEnd ?? text.length;
    setText(`${text.slice(0, start)}${placeholder}${text.slice(end)}`);
    requestAnimationFrame(() => {
      field?.focus({ preventScroll: true });
      field?.setSelectionRange(start + placeholder.length, start + placeholder.length);
    });
  };

  const onKeyDown = (event: KeyboardEvent<HTMLTextAreaElement | HTMLInputElement>): void => {
    if (composing(event)) {
      return;
    }
    const modified = event.ctrlKey || event.metaKey;
    if (modified && event.altKey && /^Digit[1-9]$/.test(event.code)) {
      const placeholder = sourcePlaceholders[Number(event.code.slice(5)) - 1];
      if (placeholder !== undefined) {
        event.preventDefault();
        insert(placeholder);
      }
      return;
    }
    if (event.key === "Escape") {
      event.preventDefault();
      event.stopPropagation();
      done.current = true;
      conflict?.take();
      onCancel(true);
    } else if (event.key === "Enter" && multiline && (event.shiftKey || event.altKey) && !modified) {
      if (event.altKey) {
        event.preventDefault();
        const field = event.currentTarget;
        const start = field.selectionStart ?? text.length;
        const end = field.selectionEnd ?? text.length;
        setText(`${text.slice(0, start)}\n${text.slice(end)}`);
        requestAnimationFrame(() => field.setSelectionRange(start + 1, start + 1));
      }
    } else if (event.key === "Enter") {
      event.preventDefault();
      commit("down");
    } else if (event.key === "Tab" && !modified) {
      event.preventDefault();
      if (undecided) {
        leave(event.shiftKey ? "left" : "right");
      } else {
        commit(event.shiftKey ? "left" : "right");
      }
    }
  };

  const onBlur = (event: { readonly relatedTarget: EventTarget | null; readonly currentTarget: HTMLElement }): void => {
    // A click on a placeholder of this editor keeps the edit open.
    const next = event.relatedTarget;
    if (next instanceof Node && event.currentTarget.closest("[data-cell-editor]")?.contains(next) === true) {
      return;
    }
    if (done.current) {
      return;
    }
    if (undecided) {
      // Leaving is neither of the two choices the note offers: the text waits as the person's version of the cell.
      leave("none");
      return;
    }
    if (!commit("none") && !refused.current) {
      done.current = true;
      onCancel(false);
    }
  };

  const used = new Set(placeholders(text));
  const length = codePointLength(text);
  const over = maxLength !== undefined && length > maxLength;
  const showMeta = source !== undefined;

  const shared = {
    "aria-label": props.label,
    "aria-invalid": problem === null && !over ? undefined : true,
    "aria-describedby": [problem === null ? null : messageId, showMeta ? metaId : null].filter((each) => each !== null).join(" ") || undefined,
    value: text,
    lang: props.lang,
    placeholder: props.placeholder,
    spellCheck: !props.mono,
    autoComplete: "off",
    onKeyDown,
    onBlur,
  };
  const look = cn(
    "block w-full rounded-none border-0 bg-background px-3 py-2 text-ui shadow-none",
    "focus-visible:ring-0 focus-visible:shadow-[inset_0_0_0_2px_var(--ring)] forced-colors:focus-visible:outline-2",
    props.mono ? "font-mono text-caption" : cn("font-sans", READING),
    problem !== null && "focus-visible:shadow-[inset_0_0_0_2px_var(--destructive)]",
  );
  return (
    <div data-cell-editor="" className="relative flex h-full flex-col bg-background">
      {source === undefined ? null : (
        <p className="border-b border-border/70 px-3 py-1.5 text-caption text-text-secondary">
          <span className="sr-only">{t("edit.source", { language: source.name })}: </span>
          <span lang={source.locale} dir="auto" className={cn("block text-foreground/80", READING, "text-ui")}>
            {source.text ?? t("grid.noSource")}
          </span>
        </p>
      )}
      {multiline ? (
        <Textarea
          ref={fieldRef}
          rows={2}
          {...shared}
          onChange={(event) => {
            setText(event.target.value);
            setProblem(null);
          }}
          className={cn(look, "min-h-11 flex-1 resize-none")}
        />
      ) : (
        <Input
          ref={fieldRef}
          {...shared}
          onChange={(event) => {
            setText(event.target.value);
            setProblem(null);
          }}
          className={cn(look, "h-auto")}
        />
      )}
      {showMeta ? (
        <div id={metaId} className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1 border-t border-border/70 px-3 py-1.5 text-caption">
          <span className={cn("figures", over ? "text-state-problem-text" : "text-text-secondary")}>
            {maxLength === undefined
              ? source?.text === undefined
                ? t("edit.length", { count: length })
                : t("edit.lengthSource", { count: length, source: codePointLength(source.text) })
              : t("edit.lengthOf", { count: length, max: maxLength })}
          </span>
          {sourcePlaceholders.length === 0 ? null : (
            <span className="flex min-w-0 flex-wrap items-center gap-1.5">
              <span className="text-text-secondary">{t("edit.placeholders")}</span>
              {sourcePlaceholders.map((placeholder, index) =>
                used.has(placeholder) ? (
                  <span key={placeholder} className="inline-flex items-center gap-1 font-mono text-foreground">
                    <span className="sr-only">{t("edit.placeholderUsed", { placeholder })}</span>
                    <span aria-hidden>{placeholder}</span>
                    <StateIcon state="done" />
                  </span>
                ) : (
                  <button
                    key={placeholder}
                    type="button"
                    tabIndex={-1}
                    aria-keyshortcuts={index < 9 ? `Control+Alt+${index + 1}` : undefined}
                    aria-label={t("edit.insert", { placeholder })}
                    title={t("edit.insert", { placeholder })}
                    onMouseDown={(event) => event.preventDefault()}
                    onClick={() => insert(placeholder)}
                    className={cn(
                      "inline-flex h-6 items-center gap-1 rounded-sm border border-dashed border-state-missing px-1.5 font-mono",
                      "text-state-missing-text outline-none hover:bg-state-missing-wash",
                    )}
                  >
                    <StateIcon state="missing" />
                    {placeholder}
                  </button>
                ),
              )}
            </span>
          )}
        </div>
      ) : null}
      {changedMeanwhile ? (
        <p role="status" className="border-t border-border bg-background px-3 py-1 font-sans text-caption text-text-secondary">
          {t("edit.changedMeanwhile", { text: props.current ?? "" })}
        </p>
      ) : null}
      {problem === null ? null : (
        <p id={messageId} role="alert" className="border-t border-destructive/40 bg-background px-3 py-1 font-sans text-caption text-destructive">
          {problem}
        </p>
      )}
    </div>
  );
}
