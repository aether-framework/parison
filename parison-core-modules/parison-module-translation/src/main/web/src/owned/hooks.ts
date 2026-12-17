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
 * The hooks the field and the question about deleted lines share.
 *
 * @packageDocumentation
 */

import { useEditorContext, useHostClock, usePerson } from "@parison/module-sdk";
import { useCallback, useLayoutEffect, useRef, useState, useSyncExternalStore } from "react";

import type { TypedText } from "./outbox.ts";
import { sessionOf } from "./session.ts";
import type { OwnedTextsSession } from "./session.ts";

/**
 * Returns the shared state of the open document's fields.
 *
 * @returns the shared state
 */
export function useOwnedSession(): OwnedTextsSession {
  const person = usePerson();
  const clock = useHostClock();
  const { project, document } = useEditorContext();
  return sessionOf(person, clock, project.id, document.id);
}

/**
 * Follows the text of one slot. A change of any other slot does not render the caller.
 *
 * @param session - the shared state
 * @param slot - the slot
 * @returns the text and where it stands
 */
export function useTypedText(session: OwnedTextsSession, slot: string): TypedText {
  const subscribe = useCallback((listener: () => void) => session.outbox.subscribe(slot, listener), [session, slot]);
  return useSyncExternalStore(subscribe, () => session.outbox.view(slot));
}

/**
 * Characters being composed in a field, as with a Japanese keyboard.
 */
export interface Composition {
  /** The text with the unfinished characters, or `null` while nothing is composed; the field shows it. */
  readonly draft: string | null;
  /**
   * Notes that a composition began.
   *
   * @param text - the field's text
   */
  readonly start: (text: string) => void;
  /**
   * Takes a change of the field.
   *
   * @param text - the field's text
   * @returns `true` when it belongs to a composition and is not typed yet
   */
  readonly change: (text: string) => boolean;
  /**
   * Ends the composition and types its text; does nothing when there is none.
   */
  readonly end: () => void;
}

/**
 * Keeps unfinished characters in the field. They count as typed once the composition ends, also when it ends because
 * the field goes away; until then nothing is sent and no other text appears under the cursor.
 *
 * @param session - the shared state
 * @param slot - the slot
 * @param type - takes the finished text
 * @returns the composition of the field
 */
export function useComposition(session: OwnedTextsSession, slot: string, type: (text: string) => void): Composition {
  const [draft, setDraft] = useState<string | null>(null);
  const text = useRef<string | null>(null);
  const latest = useRef(type);
  useLayoutEffect(() => {
    latest.current = type;
  });
  const end = useCallback(() => {
    const composed = text.current;
    if (composed !== null) {
      text.current = null;
      setDraft(null);
      latest.current(composed);
      session.outbox.release(slot);
    }
  }, [session, slot]);
  useLayoutEffect(() => {
    const unregister = session.onLeaving(end);
    return () => {
      unregister();
      end();
    };
  }, [session, end]);
  return {
    draft,
    start: (shown) => {
      text.current = shown;
      setDraft(shown);
      session.outbox.hold(slot);
      session.outbox.compose(slot, shown);
    },
    change: (changed) => {
      if (text.current === null) {
        return false;
      }
      text.current = changed;
      setDraft(changed);
      session.outbox.compose(slot, changed);
      return true;
    },
    end,
  };
}
