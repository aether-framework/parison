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
 * The notice for values that no longer fit the cast: a role or a portrait's expression the cast no longer has. They
 * stay until the person decides, one by one, to keep or remove them; removing asks once more and can be undone.
 * Team fields that no longer fit are decided in the field form itself.
 *
 * @packageDocumentation
 */

import type { DocumentHandle } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { Info } from "lucide-react";
import { useMemo, useState } from "react";
import type { ReactElement } from "react";

import type { CastJson } from "../../../service/documents.ts";
import { discard, misfits } from "../model/inheritance.ts";
import type { CharacterJson, Misfit } from "../model/inheritance.ts";

import { useGuardedChange } from "./guarded.ts";
import { sectionMessages } from "./messages.ts";

/** The properties of {@link Misfits}. */
export interface MisfitsProps {
  /** The open document. */
  readonly handle: DocumentHandle<CharacterJson>;
  /** The cast. */
  readonly cast: CastJson;
  /** Whether the person may only look. */
  readonly readOnly: boolean;
}

/**
 * Lists the document's own role and portraits that no longer fit the cast, with "Keep" and "Remove" for each.
 *
 * @param props - the document, the cast and access
 * @returns the notice, or `null` when everything fits or the cast is not loaded
 */
export function Misfits({ handle, cast, readOnly }: MisfitsProps): ReactElement | null {
  const t = sectionMessages.useT();
  const guarded = useGuardedChange();
  const [kept, setKept] = useState<ReadonlySet<string>>(new Set());
  const content = handle.content;
  const found = useMemo(() => {
    if (cast.roles === undefined && cast.expressions === undefined) return [];
    const vocabulary = {
      roles: new Set((cast.roles ?? []).map((role) => role.key)),
      expressions: new Set((cast.expressions ?? []).map((expression) => expression.id)),
      fields: new Set<string>(),
    };
    return misfits(content, vocabulary).filter((misfit) => misfit.kind !== "field");
  }, [content, cast.roles, cast.expressions]);
  const open = found.filter((misfit) => !kept.has(misfit.path));
  if (open.length === 0) return null;
  const sentence = (misfit: Misfit): string => (misfit.kind === "role" ? t("misfit.role", { value: misfit.value }) : t("misfit.portrait", { value: misfit.value }));
  return (
    <section aria-labelledby="misfits-title" className="mx-6 mb-3 flex flex-col gap-2 rounded-xl border border-border px-4 py-3">
      <h2 id="misfits-title" className="text-ui flex items-center gap-2 font-medium text-foreground">
        <Info aria-hidden className="size-4" />
        {t("misfit.title")}
      </h2>
      <p className="text-caption text-text-secondary">{t("misfit.body")}</p>
      <ul className="flex flex-col gap-1">
        {open.map((misfit) => (
          <li key={misfit.path} className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <span className="text-ui flex-1 text-foreground">{sentence(misfit)}</span>
            {readOnly ? null : (
              <>
                <Button variant="ghost" size="sm" onClick={() => setKept(new Set([...kept, misfit.path]))}>
                  {t("misfit.keep")}
                </Button>
                <Button variant="destructive-inline" size="sm" onClick={() => void guarded(handle, (current) => discard(current, misfit), { label: t("misfit.remove"), describe: () => sentence(misfit) })}>
                  {t("misfit.remove")}
                </Button>
              </>
            )}
          </li>
        ))}
      </ul>
    </section>
  );
}
