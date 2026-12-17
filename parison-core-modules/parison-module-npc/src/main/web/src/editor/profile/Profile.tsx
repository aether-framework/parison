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
 * The profile of a character: its name and its description, typed in place.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

import { messages } from "../../messages.ts";
import type { StoredText } from "../../service/texts.ts";

import { InlineText } from "./InlineText.tsx";
import type { TextEdits } from "./model/textEdits.ts";

/** The properties of {@link Profile}. */
export interface ProfileProps {
  /** The text store. */
  readonly store: TextEdits;
  /** The id of the character or archetype. */
  readonly owner: string;
  /** The name as Translation holds it. */
  readonly name: StoredText;
  /** The description as Translation holds it. */
  readonly description: StoredText;
  /** The archetype each text comes from, by slot, when it is inherited. */
  readonly inheritedFrom: { readonly name?: string; readonly description?: string };
  /** The export key. */
  readonly exportKey: string;
  /** Whether Translation is part of the project. */
  readonly translation: boolean;
  /** Whether the person may only read. */
  readonly readOnly: boolean;
}

/**
 * Shows and edits a character's name and description.
 *
 * @param props - the properties
 * @returns the profile
 */
export function Profile({ store, owner, name, description, inheritedFrom, exportKey, translation, readOnly }: ProfileProps): ReactElement {
  const t = messages.useT();
  const hint = (from: string | undefined): string | undefined => (from === undefined ? undefined : t("profile.fromArchetype", { name: from }));
  return (
    <div className="flex max-w-2xl flex-col gap-6">
      {translation ? null : <p className="text-ui text-text-secondary">{t("profile.noTranslation")}</p>}
      <InlineText
        store={store}
        owner={owner}
        slot="name"
        stored={name}
        label={t("profile.name")}
        placeholder={t("profile.namePlaceholder")}
        hint={hint(inheritedFrom.name)}
        readOnly={readOnly || !translation}
        className="text-heading"
      />
      <InlineText
        store={store}
        owner={owner}
        slot="description"
        stored={description}
        label={t("profile.description")}
        placeholder={t("profile.descriptionPlaceholder")}
        hint={hint(inheritedFrom.description)}
        readOnly={readOnly || !translation}
      />
      <p className="text-caption text-text-secondary">
        {t("editor.exportedAs", { key: "" })}
        <span className="font-mono">{exportKey}</span>
      </p>
    </div>
  );
}
