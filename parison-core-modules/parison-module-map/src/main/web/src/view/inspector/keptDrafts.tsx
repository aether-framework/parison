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
 * Text a person typed that could not be stored, kept in sight until they have dealt with it.
 *
 * @remarks
 * A field that goes away with typed text (another tile chosen, its element removed by another person) cannot keep
 * the text itself. A toast would say it and then take it away again, while the person looks elsewhere. A panel that
 * wraps its fields in {@link KeptDrafts} and shows a {@link KeptDraftList} keeps every such text as a line that stays
 * until the person stores it, copies it or dismisses it. Without a panel around it, a field falls back to a toast.
 * While the list holds a text, the map does not read as saved and the shell asks before the page is reloaded or
 * closed, since the list lives only on this page.
 *
 * @packageDocumentation
 */

import { useDraft, useToast } from "@parison/module-sdk";
import type { ToastKind } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { PencilOff } from "lucide-react";
import { createContext, useCallback, useContext, useEffect, useId, useMemo, useRef, useState } from "react";
import type { ReactElement, ReactNode } from "react";

import { messages } from "../../messages.ts";

/** A typed text that was not stored. */
export interface KeptDraft {
  /** What happened, in a sentence that quotes the text. */
  readonly message: string;
  /** The typed text, for copying. */
  readonly text: string;
  /** A way to store the text after all, where there is one. */
  readonly again?: {
    /** The button's words. */
    readonly label: string;
    /** Stores the text; it reports again when that does not work either. */
    readonly run: () => void;
  };
}

/** A kept text with the number that tells it apart. */
interface Listed extends KeptDraft {
  /** The number. */
  readonly id: number;
}

/** Takes a text to keep; answers `false` when the panel is going away itself and cannot show it. */
const Keep = createContext<((draft: KeptDraft) => boolean) | null>(null);

/** The kept texts and how to take one away. */
const Kept = createContext<{ readonly drafts: readonly Listed[]; readonly dismiss: (id: number) => void }>({ drafts: [], dismiss: () => undefined });

/**
 * Keeps the texts the fields below could not store, for a {@link KeptDraftList} below to show.
 *
 * @param props - the fields and the list
 * @returns the children
 */
export function KeptDrafts(props: { readonly children: ReactNode }): ReactElement {
  const [drafts, setDrafts] = useState<readonly Listed[]>([]);
  const draftId = useId();
  // A text in the list is typing the map does not have: never shown as saved, and asked about before a reload.
  useDraft(`keptDrafts:${draftId}`, drafts.length === 0 ? null : { flush: () => false });
  const next = useRef(1);
  // When the panel itself goes away, its fields go after it: their texts then go to a toast instead.
  const alive = useRef(true);
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);
  const keep = useCallback((draft: KeptDraft): boolean => {
    if (!alive.current) {
      return false;
    }
    const id = next.current++;
    setDrafts((current) => [...current, { ...draft, id }]);
    return true;
  }, []);
  const dismiss = useCallback((id: number): void => setDrafts((current) => current.filter((draft) => draft.id !== id)), []);
  const kept = useMemo(() => ({ drafts, dismiss }), [drafts, dismiss]);
  return (
    <Keep.Provider value={keep}>
      <Kept.Provider value={kept}>{props.children}</Kept.Provider>
    </Keep.Provider>
  );
}

/**
 * Returns the function a field hands a text it could not store: the panel's list keeps it, or a toast says it where
 * no panel does.
 *
 * @returns the function: it takes the text with its sentence, and the kind of toast to fall back to
 */
export function useKeepDraft(): (draft: KeptDraft, kind: ToastKind) => void {
  const keep = useContext(Keep);
  const toast = useToast();
  const t = messages.useT();
  return useCallback(
    (draft, kind) => {
      if (keep?.(draft) === true) {
        return;
      }
      toast({ kind, message: draft.message, action: draft.again ?? { label: t("objectInspector.copyText"), run: () => void globalThis.navigator.clipboard?.writeText(draft.text) } });
    },
    [keep, toast, t],
  );
}

/**
 * Shows the texts that were not stored, each with the ways to deal with it: store it after all where that is
 * possible, copy it, or dismiss the line. A line stays until the person chooses one of them.
 *
 * @returns the list, or nothing while every text was stored
 */
export function KeptDraftList(): ReactElement | null {
  const t = messages.useT();
  const { drafts, dismiss } = useContext(Kept);
  if (drafts.length === 0) {
    return null;
  }
  return (
    <ul className="flex flex-col gap-2" aria-label={t("objectInspector.kept.label")}>
      {drafts.map((draft) => (
        <KeptDraftItem key={draft.id} draft={draft} onDismiss={() => dismiss(draft.id)} />
      ))}
    </ul>
  );
}

/**
 * One text that was not stored, with the ways to deal with it. Shown in a list.
 *
 * @param props - the text, and what dismissing it does
 * @returns the item
 */
export function KeptDraftItem({ draft, onDismiss }: { readonly draft: KeptDraft; readonly onDismiss: () => void }): ReactElement {
  const t = messages.useT();
  return (
    <li role="status" data-kept-draft="" className="flex flex-col gap-1.5 rounded-[10px] border border-border bg-muted px-3 py-2 text-ui">
      <p className="flex items-start gap-2 text-pretty text-foreground">
        <PencilOff aria-hidden className="mt-0.5 size-3.5 shrink-0 text-text-secondary" />
        <span className="min-w-0 break-words">{draft.message}</span>
      </p>
      <div className="flex flex-wrap justify-end gap-1.5">
        <Button variant="tertiary" size="sm" onClick={onDismiss}>
          {t("objectInspector.kept.dismiss")}
        </Button>
        <Button variant="tertiary" size="sm" onClick={() => void globalThis.navigator.clipboard?.writeText(draft.text)}>
          {t("objectInspector.copyText")}
        </Button>
        {draft.again === undefined ? null : (
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              const again = draft.again;
              onDismiss();
              again?.run();
            }}
          >
            {draft.again.label}
          </Button>
        )}
      </div>
    </li>
  );
}
