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
 * A text field that stores what was typed when it is left or Enter is pressed. Until the person types it follows the
 * stored value, so a change someone else stores shows; once the person types, the typed text stays until it is stored
 * or the person drops it, and is stored too when the page goes away, before a save and when the field unmounts.
 *
 * @remarks
 * Text that cannot be stored stays in the field with the reason beneath it, and waits with the document while the
 * field is gone: text that is no value, text typed over a value that changed meanwhile, and any text while the field
 * is locked. A changed value is never written over without the person's word; the field asks.
 *
 * @packageDocumentation
 */

import { useDraft, useDraftPlaces, useLeftDraft } from "@parison/module-sdk";
import { Button, cn, Input } from "@parison/ui";
import { TriangleAlert } from "lucide-react";
import { useEffect, useEffectEvent, useId, useState } from "react";
import type { ReactElement, ReactNode } from "react";

import { sectionMessages } from "./messages.ts";

/** The properties of {@link CommitInput}. */
export interface CommitInputProps {
  /** The stored value. */
  readonly value: string;
  /**
   * Stores a typed value. Answering `false`, at once or as a promise, says it was not taken: the field keeps the
   * typed text.
   *
   * @param value - the value
   * @param base - the stored value as it was when the person began to type
   * @returns anything; `false`, at once or as a promise, when the value was not taken; a promise that fails counts as `false`
   */
  readonly onCommit: (value: string, base: string) => unknown;
  /**
   * Says why a text cannot be stored; the field shows the sentence and stores nothing.
   *
   * @param text - the typed text
   * @returns the reason, or `null` when the text can be stored
   */
  readonly check?: (text: string) => string | null;
  /**
   * Who decides when the stored value changed while the person typed: the `field` asks beneath itself and stores
   * nothing until the person answers; the `owner` gets the typed value with its base and settles it.
   *
   * @defaultValue "field"
   */
  readonly settles?: "field" | "owner";
  /**
   * The field's place, unique within the document. Text that is not stored waits there while the field is gone, such
   * as in another section, and the field starts with it when it comes back.
   */
  readonly draftKey: string;
  /** The field's id, for a visible label. */
  readonly id?: string;
  /** The field's label when it has no visible one. */
  readonly label?: string;
  /** The id of the text that describes it. */
  readonly describedBy?: string;
  /** Whether it takes a whole number. */
  readonly numeric?: boolean;
  /** Whether it may only be looked at; a typed text stays in it, unstored. */
  readonly readOnly?: boolean;
  /**
   * What the value belongs to, when the same value means something else elsewhere, such as the season of a day. Text
   * typed while the value belonged to something else is asked about like text typed over a changed value.
   *
   * @defaultValue nothing the value depends on
   */
  readonly within?: CommitWithin;
  /**
   * Told what the field holds unstored whenever that changes, for an owner that outlives the field and still needs
   * the text when the value goes away.
   *
   * @param text - the typed text, or `null` when everything is stored
   */
  readonly onTyping?: (text: string | null) => void;
  /** The text shown while it is empty. */
  readonly placeholder?: string;
  /** Extra classes of the input. */
  readonly className?: string;
}

/** What the value of a {@link CommitInput} belongs to. */
export interface CommitWithin {
  /** Names it, such as a season's key. */
  readonly key: string;
  /** Whether the person chose it here themselves: what they typed before then belongs to it without a question. */
  readonly chosen: boolean;
  /** The value together with what it belongs to, in words, for the question. */
  readonly stored: string;
}

/** What a person typed into a {@link CommitInput}, as it waits at the field's place. */
export interface Typed {
  /** The text. */
  readonly text: string;
  /** The stored value as it was when the person began to type, or when they last chose their own over it. */
  readonly base: string;
  /** What the value belonged to at that moment, when it belongs to something. */
  readonly within?: string;
}

/**
 * A text field that stores its value when it is left or Enter is pressed; it follows the stored value until the person
 * types. Escape drops what was typed.
 *
 * @param props - the value, how to store it, and its label
 * @returns the field
 */
export function CommitInput(props: CommitInputProps): ReactElement {
  const t = sectionMessages.useT();
  const noteId = useId();
  const left = useLeftDraft(props.draftKey);
  const [typed, setTyped] = useState<Typed | null>(() => (left === undefined ? null : (JSON.parse(left) as Typed)));
  const [refused, setRefused] = useState(left !== undefined);
  // What was handed over and is not answered yet, such as while the person is asked first.
  const [asked, setAsked] = useState<{ readonly own: Typed; readonly answer: Promise<unknown> } | null>(null);
  const { within } = props;
  if (typed !== null && within?.chosen === true && typed.within !== within.key) setTyped({ ...typed, within: within.key });
  const holding = typed !== null && typed.text !== props.value;
  const moved = holding && within !== undefined && typed.within !== within.key;
  const changed = holding && props.settles !== "owner" && (typed.base !== props.value || moved);
  const reason = holding && refused && !changed ? (props.check?.(typed.text) ?? null) : null;
  const drop = (): void => {
    setTyped(null);
    setRefused(false);
  };
  const store = (own: Typed): boolean | Promise<unknown> => {
    const { text, base } = own;
    if (props.readOnly === true) return false;
    if ((props.check?.(text) ?? null) !== null) {
      setRefused(true);
      return false;
    }
    const answer = props.onCommit(text, base);
    if (answer === false) return false;
    drop();
    if (!(answer instanceof Promise)) return true;
    setAsked({ own, answer });
    const settle = (taken: unknown): void => {
      setAsked((now) => (now?.answer === answer ? null : now));
      // Declined or failed after all: the text comes back, unless the person typed something newer meanwhile.
      if (taken === false) setTyped((now) => now ?? own);
    };
    void answer.then(settle, () => settle(false));
    return answer;
  };
  const commit = (): boolean | Promise<unknown> => {
    if (!holding) {
      drop();
      return true;
    }
    return !changed && store(typed);
  };
  // Typing is the person's until it is stored: never shown as saved, stored when the page goes away, before a save
  // and when the field unmounts. What is not taken stays in the field, or with the document, counted as unsaved; so
  // does what is declined only after the field has gone.
  const waiting = asked === null ? null : { flush: () => asked.answer, text: JSON.stringify(asked.own) };
  useDraft(props.draftKey, holding ? { flush: commit, text: JSON.stringify(typed) } : waiting);
  const unstored = holding ? typed.text : null;
  const tell = useEffectEvent((text: string | null) => props.onTyping?.(text));
  useEffect(() => tell(unstored), [unstored]);
  const noted = changed || reason !== null;
  const described = [props.describedBy, noted ? noteId : undefined].filter((each) => each !== undefined && each !== "").join(" ");
  return (
    <div className="flex min-w-0 flex-col gap-1">
      <Input
        id={props.id}
        value={typed?.text ?? props.value}
        aria-label={props.label}
        aria-describedby={described === "" ? undefined : described}
        aria-invalid={noted ? true : undefined}
        inputMode={props.numeric === true ? "numeric" : undefined}
        readOnly={props.readOnly}
        placeholder={props.placeholder}
        className={cn("max-w-full", props.className ?? (props.numeric === true ? "w-20" : "w-48"))}
        onChange={(event) => setTyped({ text: event.target.value, base: typed?.base ?? props.value, within: typed === null ? within?.key : typed.within })}
        onBlur={commit}
        onKeyDown={(event) => {
          if (event.key === "Enter" && !event.nativeEvent.isComposing) commit();
          if (event.key === "Escape" && typed !== null && !event.nativeEvent.isComposing) {
            // Escape belongs to this edit alone: what is around the field keeps its own.
            event.preventDefault();
            event.stopPropagation();
            drop();
          }
        }}
      />
      {reason === null ? null : <Refusal id={noteId}>{reason}</Refusal>}
      {changed ? (
        <ChangedMeanwhile
          id={noteId}
          onStore={
            props.readOnly === true
              ? null
              : () => {
                  // The person saw the value that is stored now and chose their own over it.
                  const own: Typed = { text: typed.text, base: props.value, within: within?.key };
                  setTyped(own);
                  store(own);
                }
          }
          onDiscard={drop}
        >
          {props.value === "" ? t("inherit.emptiedMeanwhile") : t("inherit.changedMeanwhile", { value: moved ? within.stored : props.value })}
        </ChangedMeanwhile>
      ) : null}
    </div>
  );
}

/** The properties of {@link Refusal}. */
export interface RefusalProps {
  /** The sentence's id, for the field it describes. */
  readonly id: string;
  /** The sentence. */
  readonly children: ReactNode;
}

/**
 * Says beneath a field why what it holds is not stored.
 *
 * @param props - the id and the sentence
 * @returns the sentence
 */
export function Refusal({ id, children }: RefusalProps): ReactElement {
  return (
    <p id={id} role="alert" className="text-caption flex max-w-72 items-start gap-1.5 text-destructive">
      <TriangleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0" />
      <span>{children}</span>
    </p>
  );
}

/** The properties of {@link ChangedMeanwhile}. */
export interface ChangedMeanwhileProps extends RefusalProps {
  /** Stores the person's own value over the stored one, or `null` while nothing can be stored. */
  readonly onStore: (() => void) | null;
  /**
   * What the answer that stores it says.
   *
   * @defaultValue "Store mine", in the person's language
   */
  readonly storeLabel?: string;
  /** Drops what the person typed. */
  readonly onDiscard: () => void;
}

/**
 * Asks the person which value stays when the stored one changed while theirs was typed: says what is stored now, and
 * offers to store theirs or drop it.
 *
 * @param props - the sentence and the two answers
 * @returns the question
 */
export function ChangedMeanwhile({ id, children, onStore, storeLabel, onDiscard }: ChangedMeanwhileProps): ReactElement {
  const t = sectionMessages.useT();
  return (
    <div className="flex max-w-72 flex-col gap-1">
      <Refusal id={id}>{children}</Refusal>
      <div className="flex flex-wrap gap-1">
        {onStore === null ? null : (
          <Button variant="secondary" size="sm" onClick={onStore}>
            {storeLabel ?? t("inherit.storeMine")}
          </Button>
        )}
        <Button variant="tertiary" size="sm" onClick={onDiscard}>
          {t("inherit.discardMine")}
        </Button>
      </div>
    </div>
  );
}

/** The properties of {@link LeftTyping}. */
export interface LeftTypingProps {
  /** The place of the {@link CommitInput} that is gone. */
  readonly place: string;
  /**
   * Tells whether nothing is left to ask, such as when the person removed the entry themselves.
   *
   * @param text - the typed text, trimmed
   * @returns `true` when the text goes without a question
   */
  readonly settled: (text: string) => boolean;
  /**
   * Stores the typed text elsewhere, or `null` while that cannot be done.
   *
   * @param text - the typed text, trimmed
   * @returns whether it was taken
   */
  readonly onStore: ((text: string) => boolean) | null;
  /** Told when the person answered, before the question goes. */
  readonly onAnswered: () => void;
  /**
   * Says what went away and what the person had typed.
   *
   * @param typed - what was typed, and over which value
   * @returns the sentence
   */
  readonly children: (typed: Typed) => string;
}

/**
 * Says that the entry a {@link CommitInput} belonged to went away while the person typed into it, and asks whether
 * theirs is stored or dropped. Shown by the list of the entries for each place `useLeftPlaces` still names.
 *
 * @param props - where the text waits, the sentence and the two answers
 * @returns the question, or nothing when there is none
 */
export function LeftTyping({ place, settled, onStore, onAnswered, children }: LeftTypingProps): ReactElement | null {
  const id = useId();
  const left = useLeftDraft(place);
  const typed = left === undefined ? null : (JSON.parse(left) as Typed);
  const text = typed?.text.trim() ?? "";
  const [answered, setAnswered] = useState(false);
  const done = answered || text === "" || settled(text);
  useDraftPlaces(place, done ? [] : null);
  if (done || typed === null) return null;
  const answer = (): void => {
    setAnswered(true);
    onAnswered();
  };
  return (
    <ChangedMeanwhile
      id={id}
      onStore={
        onStore === null
          ? null
          : () => {
              if (onStore(text)) answer();
            }
      }
      onDiscard={answer}
    >
      {children(typed)}
    </ChangedMeanwhile>
  );
}
