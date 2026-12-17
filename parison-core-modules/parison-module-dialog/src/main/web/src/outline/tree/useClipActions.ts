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
 * Copies parts of the outline and pastes them, for the keys and for the menu of a row alike.
 *
 * @packageDocumentation
 */

import { stableId, useEditorContext, useToast } from "@parison/module-sdk";

import type { Spot } from "../../edit/edit.ts";
import { freshParts } from "../../edit/paste.ts";
import { messages } from "../../messages.ts";
import { useShownTexts } from "../../texts/shown.ts";
import { clipOf, pastedTexts, readClip, strandedIn } from "../clip.ts";
import type { Clip } from "../clip.ts";
import { usePlace } from "../tools.ts";

/**
 * The last parts copied on this page, in any conversation. The menu pastes them where the browser does not hand out
 * the clipboard, as on touch screens; the keys use the clipboard itself and fill this too.
 */
export const lastCopied: { clip: Clip | null } = { clip: null };

/** What can be done with copied parts. */
export interface ClipActions {
  /**
   * Copies a part with what lies inside it and its words, unless words of it cannot come along; then a message says
   * why.
   *
   * @param id - the id of the part
   * @returns the copy; `null` when nothing was copied
   */
  readonly copy: (id: string) => Clip | null;
  /**
   * Pastes copied parts with ids of their own; their words begin with the copied ones.
   *
   * @param clip - the copied parts
   * @param spot - where they go
   * @returns whether they were pasted
   */
  readonly paste: (clip: Clip, spot: Spot) => boolean;
  /**
   * Copies a part from its menu, onto the clipboard's plain text too where the browser allows it, and says so.
   *
   * @param id - the id of the part
   */
  readonly copyFromMenu: (id: string) => void;
  /**
   * Pastes from the menu what was copied last on this page, or else the clipboard's parts where the browser hands them
   * out; with nothing copied a message says how to copy.
   *
   * @param spot - where they go
   */
  readonly pasteFromMenu: (spot: Spot) => void;
}

/**
 * Returns the words of copied parts as plain text, one text a line.
 *
 * @param clip - the copied parts
 * @returns the words
 */
export function wordsOf(clip: Clip): string {
  return Object.values(clip.texts)
    .map((text) => text.text)
    .filter((text) => text !== "")
    .join("\n");
}

/**
 * Gives the outline's copy and paste. A part holding words that cannot come along, such as those of a part another
 * module added, is neither copied nor pasted, and a message says why.
 *
 * @returns the actions
 */
export function useClipActions(): ClipActions {
  const t = messages.useT();
  const place = usePlace();
  const shown = useShownTexts();
  const project = useEditorContext().project.id;
  const toast = useToast();
  /**
   * Refuses parts whose words cannot come along, and says so.
   *
   * @param clip - the copied parts
   * @returns whether they are refused
   */
  const stranded = (clip: Clip): boolean => {
    const left = strandedIn(clip.nodes, place.kindOf);
    if (left !== undefined) toast({ message: t("texts.stranded", { what: place.partName(left) }) });
    return left !== undefined;
  };
  const copy = (id: string): Clip | null => {
    const clip = clipOf(place.dialog.nodes, id, project, (slot) => {
      const text = shown?.read(slot)?.text;
      const from = shown?.rowOf(slot) ?? null;
      return text === undefined && from === null ? null : { text: text ?? "", row: from };
    });
    if (clip === null || stranded(clip)) return null;
    lastCopied.clip = clip;
    return clip;
  };
  const paste = (clip: Clip, spot: Spot): boolean => {
    if (stranded(clip)) return false;
    const fresh = freshParts(clip, stableId);
    if (!place.tools.paste(fresh, spot)) return false;
    const texts = pastedTexts(clip, fresh, project);
    shown?.begin(texts.map((text) => ({ ...text, label: t(text.place.length > 2 ? "texts.pastedAnswer" : "texts.pastedLine") })));
    return true;
  };
  return {
    copy,
    paste,
    copyFromMenu: (id) => {
      const clip = copy(id);
      if (clip === null) return;
      const node = place.dialog.nodes.find((each) => each.id === id);
      toast({ message: t("act.copied", { what: node === undefined ? "" : place.partName(node) }) });
      navigator.clipboard?.writeText(wordsOf(clip)).catch(() => undefined);
    },
    pasteFromMenu: (spot) => {
      const held = lastCopied.clip;
      if (held !== null) {
        paste(held, spot);
        return;
      }
      const nothing = (): void => toast({ message: t("act.nothingCopied") });
      const reading = navigator.clipboard?.readText();
      if (reading === undefined) {
        nothing();
        return;
      }
      reading.then(
        (text) => {
          const clip = readClip(text);
          if (clip === null) nothing();
          else paste(clip, spot);
        },
        nothing,
      );
    },
  };
}
