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
 * The field for somebody in the cast, or somebody who joins it.
 *
 * @packageDocumentation
 */

import type { FieldEditorProps } from "@parison/module-sdk";
import { Combobox, IconButton } from "@parison/ui";
import { X } from "lucide-react";
import type { ReactElement } from "react";

import { messages } from "../../messages.ts";
import { useWho } from "../../start/useWho.ts";
import { useFormScene } from "./form.ts";
import { Hint } from "./Hint.tsx";

/**
 * Picks who a step is about: somebody of the cast, a character of the project, or a new name.
 *
 * @param props - the field
 * @returns the field
 */
export function WhoField({ value, onChange, onClear, id, describedBy, invalid, readOnly }: FieldEditorProps): ReactElement {
  const t = messages.useT();
  const { scene, nameOf, first } = useFormScene();
  const who = useWho(scene, nameOf);
  const now = typeof value === "string" ? value : null;
  const gone = now !== null && !who.options.some((option) => option.value === now);
  const options = gone ? [{ value: now, label: t("form.notInCast"), disabled: true }, ...who.options] : who.options;
  return (
    <div className="flex flex-col gap-1">
      <div className="flex items-center gap-1">
        <Combobox
          id={id}
          value={now}
          options={options}
          acceptTyped={who.typed}
          placeholder={t("form.who")}
          emptyText={t("form.typeName")}
          disabled={readOnly}
          aria-invalid={invalid || gone || undefined}
          {...(describedBy === undefined ? {} : { "aria-describedby": describedBy })}
          className="min-w-0 flex-1"
          onValueChange={(picked) => {
            if (picked === now) return;
            const taken = who.take(picked);
            first(taken.edits);
            onChange(taken.id);
          }}
        />
        {now === null || readOnly ? null : <IconButton size="compact" label={t("form.clearWho")} icon={<X aria-hidden />} onClick={onClear} />}
      </div>
      {gone ? <Hint problem>{t("form.notInCastHint")}</Hint> : null}
      {who.characters === "failed" ? <Hint problem>{t("form.charactersFailed")}</Hint> : null}
    </div>
  );
}
