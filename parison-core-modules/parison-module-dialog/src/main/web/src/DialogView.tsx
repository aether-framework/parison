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
 * The view of a conversation: the editor for those who may change it, the script for those who only read.
 *
 * @packageDocumentation
 */

import { useDocument } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import type { ReactElement } from "react";

import { Editor, Views } from "./outline/Editor.tsx";
import { KeptNames } from "./outline/KeptNames.tsx";
import { PlaceContext } from "./outline/tools.ts";
import { useDialogPlace } from "./outline/useDialogPlace.ts";
import { DIALOG_DOCUMENT } from "./script/document.ts";
import type { DialogContent } from "./script/document.ts";
import { ScriptView } from "./script/ScriptView.tsx";
import { TypedTexts } from "./texts/TypedTexts.tsx";
import { withTyped } from "./start/choices.ts";
import { useChoices } from "./start/useChoices.ts";
import type { HeldChoices } from "./start/useChoices.ts";
import "./module.css";

/** The properties of {@link Reader}. */
interface ReaderProps extends HeldChoices {
  /** The conversation's document, which the person may only read. */
  readonly document: DocumentHandle<DialogContent>;
}

/**
 * The conversation to read, with the names the person typed while they could still write: the script, and the graph
 * and the play-through, which only read.
 *
 * @param props - the document and who the person chose before the conversation began
 * @returns the script with its views
 */
function Reader({ document, choices, choose }: ReaderProps): ReactElement {
  const { place, view, setView, telling } = useDialogPlace(document);
  const drop = (name: string): void => choose((before) => ({ ...before, typed: before.typed.trim() === name ? "" : before.typed, extras: before.extras.filter((each) => each !== name) }));
  return (
    <div className="flex h-full min-h-0 flex-col">
      <div className="shrink-0 px-6 pt-4 empty:hidden">
        <KeptNames start={withTyped(choices).extras} onDiscardStart={drop} />
      </div>
      <div className="min-h-0 flex-1 overflow-auto px-6 pt-6 pb-6">
        <PlaceContext value={place}>
          <Views place={place} tab={view.tab} onTab={(tab) => setView({ tab })} language={telling.language}>
            <div className="-mx-6 -mt-6">
              <TypedTexts document={document}>
                <ScriptView />
              </TypedTexts>
            </div>
          </Views>
        </PlaceContext>
      </div>
    </div>
  );
}

/**
 * Shows a conversation.
 *
 * @returns the view
 */
export function DialogView(): ReactElement {
  const document = useDocument(DIALOG_DOCUMENT);
  const held = useChoices();
  return document.canEdit ? <Editor document={document} held={held} /> : <Reader document={document} {...held} />;
}
