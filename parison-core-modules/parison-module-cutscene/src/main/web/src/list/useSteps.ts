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
 * What a person does with the marked steps: move, copy, paste, delete and the like.
 *
 * @packageDocumentation
 */

import { useToast } from "@parison/module-sdk";
import { useCallback, useLayoutEffect, useRef } from "react";

import { copySteps, namesIn, readClip } from "../edit/copy.ts";
import type { SceneClip } from "../edit/copy.ts";
import { stepOf } from "../edit/place.ts";
import { apart, behind, dissolveStep, moveSteps, together } from "../edit/steps.ts";
import type { ListPlaceProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { rowsOf } from "./rows.ts";
import type { StepRow } from "./rows.ts";
import type { StepAction } from "./StepMenu.tsx";
import { nextSpot } from "./walk.ts";

/** What can be done with the marked steps. */
export interface Steps {
  /** Does something with them; writing is left to the list. */
  readonly act: (action: Exclude<StepAction, "write">) => void;
  /**
   * Copies the marked steps as text. Words nobody read yet are read first; where that fails nothing is copied.
   *
   * @param cut - whether the steps go away, once the clipboard has them
   * @param put - puts the text on the clipboard at once; not called when words have to be read first
   * @returns whether steps are marked
   */
  readonly clip: (cut: boolean, put?: (text: string) => void) => boolean;
  /**
   * Pastes below the step marked last.
   *
   * @param text - the text of the clipboard
   * @returns whether there were steps in it
   */
  readonly paste: (text: string) => boolean;
}

/**
 * Returns what can be done with the marked steps. The functions stay the same, so rows that hold them are not drawn
 * again.
 *
 * @param props - the list
 * @returns the functions
 */
export function useSteps(props: ListPlaceProps): Steps {
  const t = messages.useT();
  const toast = useToast();
  const latest = useRef({ props, t });
  useLayoutEffect(() => {
    latest.current = { props, t };
  });
  // Without HTTPS a browser gives no access to the clipboard, so the last copy of this page is kept as well.
  const kept = useRef<string | null>(null);
  // Whether the clipboard could not take the last copy, so that pasting by the keys finds it here.
  const here = useRef(false);

  /** Copies the marked steps with all their words and hands them on: at once when the words are known. */
  const take = useCallback(
    (then: (copied: SceneClip, ids: readonly string[], atOnce: boolean) => void): boolean => {
      const { props: list } = latest.current;
      const ids = list.here.state().steps;
      const copy = (atOnce: boolean): boolean => {
        const { props: now } = latest.current;
        const copied = copySteps(now.id, now.scene, ids, now.texts.clip);
        if (copied !== null) then(copied, ids, atOnce);
        return copied !== null;
      };
      // Somebody else may add lines while the words are read, so the scene of that moment is asked each time.
      const unread = (): readonly string[] => {
        const { props: now } = latest.current;
        return namesIn(now.scene, ids).filter((name) => !now.texts.known(name));
      };
      if (unread().length === 0) return copy(true);
      const gather = async (): Promise<boolean> => {
        for (let names = unread(); names.length > 0; names = unread()) if (!(await latest.current.props.texts.gather(names))) return false;
        return true;
      };
      void gather().then((all) => {
        if (all) copy(false);
        else toast({ message: latest.current.t("list.wordsUnread") });
      });
      return true;
    },
    [toast],
  );

  const clip = useCallback(
    (cut: boolean, put?: (text: string) => void): boolean =>
      take((copied, ids, atOnce) => {
        const text = JSON.stringify(copied);
        const held = (onlyHere: boolean): void => {
          const { props: list, t: say } = latest.current;
          kept.current = text;
          here.current = onlyHere;
          if (cut && list.canEdit) list.remove(ids, "cut");
          else toast({ message: say("list.copied", { count: copied.steps.length }) });
        };
        if (atOnce && put !== undefined) {
          put(text);
          held(false);
          return;
        }
        // The type promises a clipboard, but without HTTPS there is none.
        const clipboard = navigator.clipboard as Clipboard | undefined;
        if (clipboard === undefined) held(true);
        else void clipboard.writeText(text).then(() => held(false), () => toast({ message: latest.current.t("list.clipboardLocked") }));
      }),
    [take, toast],
  );

  const pasteClip = useCallback((copied: SceneClip): void => {
    const { props: list } = latest.current;
    list.paste(copied, behind(list.scene.steps, list.here.state().steps.at(-1) ?? null));
  }, []);

  const paste = useCallback(
    (text: string): boolean => {
      const copied = readClip(text) ?? (here.current && kept.current !== null ? readClip(kept.current) : null);
      if (copied !== null) pasteClip(copied);
      return copied !== null;
    },
    [pasteClip],
  );

  const act = useCallback(
    (action: Exclude<StepAction, "write">): void => {
      const { props: list, t: say } = latest.current;
      const { here, scene, edit } = list;
      const ids = here.state().steps;
      const last = ids.at(-1);
      if (action === "paste") {
        const none = (): void => toast({ message: say("list.nothingToPaste") });
        // The type promises a clipboard, but without HTTPS there is none.
        const clipboard = navigator.clipboard as Clipboard | undefined;
        if (clipboard === undefined) {
          if (kept.current === null || !paste(kept.current)) toast({ message: say("list.clipboardBlocked") });
          return;
        }
        clipboard.readText().then(
          (text) => {
            if (!paste(text)) none();
          },
          () => toast({ message: say("list.clipboardBlocked") }),
        );
        return;
      }
      if (last === undefined) return;
      switch (action) {
        case "details":
          list.openDetails();
          break;
        case "up":
        case "down": {
          const { rows, loose } = rowsOf(list.outline, new Set(), true);
          const spot = nextSpot([...rows, ...loose], ids, action === "down");
          if (spot !== null) edit(moveSteps(ids, spot));
          break;
        }
        case "together":
          edit(together(last));
          break;
        case "apart":
          edit(apart(last));
          break;
        case "cut":
        case "copy":
          clip(action === "cut");
          break;
        case "double":
          take((copied) => {
            const { props: now } = latest.current;
            if (now.canEdit) now.paste(copied, behind(now.scene.steps, last));
          });
          break;
        case "dissolve": {
          const row = rowsOf(list.outline, new Set(), true).rows.find((each): each is StepRow => each.is === "step" && each.step.id === last);
          if (stepOf(scene.steps, last) !== undefined) edit(dissolveStep(last, row?.ways ?? []));
          break;
        }
        case "remove":
          list.remove(ids);
          break;
      }
    },
    [clip, paste, take, toast],
  );

  return { act, clip, paste };
}
