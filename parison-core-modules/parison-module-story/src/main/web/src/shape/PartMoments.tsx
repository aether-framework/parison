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
 * The moments of one part of the story, and a field to write the next one into it.
 *
 * @packageDocumentation
 */

import { openDocument } from "@parison/module-sdk";
import type { ModuleDocumentView } from "@parison/module-sdk";
import { Button, StateIcon, Textarea } from "@parison/ui";
import { CornerDownLeft, Plus } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { PointJson } from "../api.ts";
import { TEXT_LIMIT } from "../model/limits.ts";
import { gotStuck } from "../points/keptMoments.ts";
import { asPoint, sentencesOf } from "../points/newMoments.ts";
import type { Moments } from "../points/useMoments.ts";
import type { NewMoments } from "../points/useNewMoments.ts";

import { shapeMessages } from "./messages.ts";
import { placeInPart } from "./parts.ts";

/** The moments as the parts of the shape use them. */
export type PartMoments = Pick<Moments, "status" | "complete" | "retry" | "points" | "writing">;

/** The properties of {@link MomentLinks}. */
export interface MomentLinksProps {
  /** The id of the part's slot. */
  readonly slotId: string;
  /** The story's moments. */
  readonly moments: PartMoments;
  /** Shows the list of every moment, where one that was not saved can be taken care of. */
  readonly onList: () => void;
}

/**
 * Lists the moments of a part, each a way to it, also the ones that are still on their way to the server.
 *
 * @param props - the properties
 * @returns the moments; nothing if every moment was read and the part has none
 */
export function MomentLinks({ slotId, moments, onList }: MomentLinksProps): ReactElement | null {
  const t = shapeMessages.useT();
  const id = useId();
  if (moments.status === "loading") return <p role="status" className="text-ui text-text-secondary">{t("moments.reading")}</p>;
  const points = moments.points.filter((point) => point.content.slotId === slotId);
  const coming = moments.writing.queue.filter((entry) => entry.slotId === slotId);
  if (points.length + coming.length === 0) return null;
  return (
    <div className="flex flex-col gap-1">
      <p id={`${id}-title`} className="text-ui text-text-secondary">{t("moments.title")}</p>
      <ol aria-labelledby={`${id}-title`} className="flex flex-col items-start">
        {points.map((point) => <li key={point.id} className="max-w-full"><MomentLink point={point} /></li>)}
        {coming.map((entry) => (
          <li key={entry.id} className="flex max-w-full flex-col items-start gap-1 py-1">
            <span className="text-ui wrap-anywhere text-foreground">{entry.title}</span>
            {gotStuck(entry) ? (
              <>
                <span className="text-ui flex items-start gap-1.5 text-foreground">
                  <StateIcon state="problem" className="mt-0.5 shrink-0" />
                  {t("moments.stuck", { reason: entry.reason })}
                </span>
                <Button variant="secondary" size="sm" onClick={onList}>{t("moments.toList")}</Button>
              </>
            ) : <span className="text-caption text-text-secondary">{t("moments.coming")}</span>}
          </li>
        ))}
      </ol>
    </div>
  );
}

/**
 * Leads to a moment.
 *
 * @param props - the properties
 * @returns the link
 */
function MomentLink({ point }: { readonly point: ModuleDocumentView<PointJson> }): ReactElement {
  const t = shapeMessages.useT();
  return (
    <Button variant="link" size="sm" className="h-auto min-h-7 text-left whitespace-normal wrap-anywhere" onClick={() => openDocument(point.id)}>
      {point.content.title.trim() === "" ? t("moments.unnamed") : point.content.title}
    </Button>
  );
}

/** The properties of {@link MomentAdder}. */
export interface MomentAdderProps {
  /** The id of the part's slot. */
  readonly slotId: string;
  /** The name of the part. */
  readonly name: string;
  /** The ids of every slot of the shape, in order. */
  readonly parts: readonly string[];
  /** The story's moments. */
  readonly moments: PartMoments;
  /** Whether the field is open in this part. */
  readonly open: boolean;
  /** Opens or closes the field. */
  readonly onOpen: (open: boolean) => void;
}

/**
 * Writes moments into a part, one after the other with Enter. What is typed is the same sentence as in the list of
 * moments, so closing the field, another part or another page loses nothing of it.
 *
 * @param props - the properties
 * @returns the button, or the field
 */
export function MomentAdder({ slotId, name, parts, moments, open, onOpen }: MomentAdderProps): ReactElement {
  const t = shapeMessages.useT();
  const button = useRef<HTMLButtonElement | null>(null);
  const closed = useRef(false);
  useEffect(() => {
    if (open || !closed.current) return;
    closed.current = false;
    button.current?.focus();
  }, [open]);
  if (open) {
    return (
      <MomentField
        name={name}
        writing={moments.writing}
        onWrite={(sentences) => write(moments, parts, slotId, sentences)}
        onDone={() => {
          closed.current = true;
          onOpen(false);
        }}
      />
    );
  }
  return (
    <Button ref={button} variant="tertiary" size="sm" disabled={moments.status === "loading"} onClick={() => onOpen(true)}>
      <Plus aria-hidden />
      {moments.writing.text.trim() === "" ? t("moments.add") : t("moments.goOn")}
    </Button>
  );
}

/**
 * Puts sentences into a part and leaves the place the list of moments writes at as it was.
 *
 * @param moments - the story's moments
 * @param parts - the ids of every slot of the shape, in order
 * @param slotId - the part
 * @param sentences - what happens
 */
function write({ points, writing }: PartMoments, parts: readonly string[], slotId: string, sentences: readonly string[]): void {
  const before = writing.after;
  writing.setAfter(placeInPart([...points, ...writing.queue.map(asPoint)], parts, slotId));
  writing.write(sentences);
  writing.setAfter(before);
}

/** The properties of {@link MomentField}. */
interface MomentFieldProps {
  /** The name of the part. */
  readonly name: string;
  /** What the person is writing. */
  readonly writing: NewMoments;
  /** Writes sentences down. */
  readonly onWrite: (sentences: readonly string[]) => void;
  /** Closes the field. */
  readonly onDone: () => void;
}

/**
 * Asks what happens in a part.
 *
 * @param props - the properties
 * @returns the field
 */
function MomentField({ name, writing, onWrite, onDone }: MomentFieldProps): ReactElement {
  const t = shapeMessages.useT();
  const id = useId();
  const field = useRef<HTMLTextAreaElement | null>(null);
  const composing = useRef(false);
  const [tooLong, setTooLong] = useState(false);
  useEffect(() => field.current?.focus(), []);
  /** Writes down what is in the field. */
  const submit = (): void => {
    const sentences = sentencesOf(writing.text);
    if (sentences.length === 0) return;
    if (sentences.some((sentence) => sentence.length > TEXT_LIMIT)) {
      setTooLong(true);
      return;
    }
    // Kept first, so that a page that dies in between has the sentences once too often rather than nowhere.
    onWrite(sentences);
    writing.setText("");
    field.current?.focus();
  };
  return (
    <div className="flex flex-col gap-2">
      <p id={`${id}-label`} className="text-ui font-medium text-foreground">{t("moments.question", { name })}</p>
      <Textarea
        ref={field}
        rows={1}
        value={writing.text}
        aria-labelledby={`${id}-label`}
        aria-describedby={`${id}-enter ${id}-status`}
        aria-invalid={tooLong ? true : undefined}
        className="text-reading max-h-40 min-h-11 resize-none py-2.5"
        onChange={(event) => {
          writing.setText(event.target.value);
          setTooLong(false);
        }}
        onCompositionStart={() => { composing.current = true; }}
        onCompositionEnd={() => { composing.current = false; }}
        onKeyDown={(event) => {
          // A key that ends the writing of a Japanese word does not end the sentence.
          if (composing.current || event.nativeEvent.isComposing) return;
          if (event.key === "Escape") {
            event.preventDefault();
            event.stopPropagation();
            onDone();
          } else if (event.key === "Enter" && !event.shiftKey) {
            event.preventDefault();
            if (!event.repeat) submit();
          }
        }}
      />
      <div id={`${id}-status`} aria-live="polite" className="empty:hidden">
        {tooLong ? (
          <p className="text-ui flex items-start gap-1.5 text-foreground">
            <StateIcon state="problem" className="mt-0.5 shrink-0" />
            {t("moments.tooLong")}
          </p>
        ) : null}
      </div>
      <div className="flex flex-wrap items-center gap-2">
        <Button variant="secondary" size="sm" disabled={writing.text.trim() === ""} onClick={submit}>
          <CornerDownLeft aria-hidden />
          {t("moments.write")}
        </Button>
        <Button variant="tertiary" size="sm" onClick={onDone}>{t("moments.stop")}</Button>
        <p id={`${id}-enter`} className="text-ui text-text-secondary">{t("moments.enter")}</p>
      </div>
    </div>
  );
}
