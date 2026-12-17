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
 * What is known of somebody in the cast: who it is, how they look, where they are at the start and afterward.
 *
 * @packageDocumentation
 */

import { Button, Combobox, Label, Select } from "@parison/ui";
import { useId, useRef, useState } from "react";
import type { ReactElement } from "react";

import { Hint } from "../details/editors/Hint.tsx";
import { LookOf } from "../details/editors/memory.tsx";
import { SpotEditor } from "../details/editors/SpotEditor.tsx";
import type { PlaceProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { isObject } from "../scene/document.ts";
import type { CastMemberJson } from "../scene/document.ts";
import { changeMember, characterOf, memberOf } from "./cast.ts";
import { RemoveMember } from "./RemoveMember.tsx";
import { sceneMap } from "./useMaps.ts";
import { useWho } from "./useWho.ts";

/** The properties of {@link MemberFields}. */
export interface MemberFieldsProps extends PlaceProps {
  /** Who, by the id in the cast. */
  readonly member: string;
  /** Called when the person took them out. */
  readonly onGone: () => void;
}

/** Where somebody is when the scene starts, as the choice has it. */
type From = "unset" | "schedule" | "wherever" | "spot";

/**
 * Edits somebody in the cast.
 *
 * @param props - who
 * @returns the fields
 */
export function MemberFields(props: MemberFieldsProps): ReactElement | null {
  const { scene, canEdit, edit, nameOf, member: id, onGone } = props;
  const t = messages.useT();
  const field = useId();
  const [asksSpot, setAsksSpot] = useState(false);
  const [leaves, setLeaves] = useState(false);
  const remove = useRef<HTMLButtonElement>(null);
  const who = useWho(scene, nameOf);
  const member = memberOf(scene, id) as (CastMemberJson & { readonly from?: unknown; readonly look?: unknown; readonly after?: unknown }) | undefined;
  if (member === undefined) return null;
  const { text: name, broken } = nameOf(id);
  const put = (property: "who" | "from" | "look" | "after", value: unknown): void => void edit(changeMember(id, property, value));
  const { from } = member;
  const stored: From = !isObject(from) ? "unset" : from.schedule === true ? "schedule" : from.wherever === true ? "wherever" : "spot";
  const at = asksSpot ? "spot" : stored;
  const others = who.options.filter((option) => !scene.cast.some((each) => isObject(each) && each.id === option.value));
  return (
    <div data-member={id} className="flex min-w-0 flex-col gap-4 border-t border-border pt-3">
      <div className="flex flex-col gap-1">
        <Label htmlFor={`${field}-who`}>{t("cast.is")}</Label>
        <Combobox
          id={`${field}-who`}
          value={id}
          options={[{ value: id, label: name }, ...others.map((option) => (option.description === undefined ? option : { ...option, description: t("cast.swaps") }))]}
          acceptTyped={who.typed}
          emptyText={t("form.typeName")}
          disabled={!canEdit}
          aria-invalid={broken || undefined}
          className="w-full max-w-80"
          onValueChange={(picked) => {
            if (picked === id) return;
            put("who", whoOf(picked));
          }}
        />
        {broken ? <Hint problem>{t("cast.broken")}</Hint> : <p className="text-caption text-text-secondary">{t("cast.everywhere")}</p>}
      </div>
      {characterOf(member) === null ? null : <LookOf member={member} look={member.look} name={name} label={t("cast.look")} readOnly={!canEdit} onChange={(look) => put("look", look ?? undefined)} />}
      <div className="flex flex-col gap-2">
        <div className="flex flex-col gap-1">
          <Label htmlFor={`${field}-from`}>{t("cast.from")}</Label>
          <Select
            className="h-9 w-full max-w-80"
            id={`${field}-from`}
            disabled={!canEdit}
            value={at}
            options={(["unset", "schedule", "wherever", "spot"] as const).map((each) => ({ value: each, label: t(`cast.from_${each}`) }))}
            onValueChange={(picked) => {
              setAsksSpot(picked === "spot");
              if (picked === stored || picked === "spot") return;
              put("from", picked === "unset" ? undefined : { [picked]: true });
            }}
          />
        </div>
        {at !== "spot" ? null : (
          <SpotEditor
            id={`${field}-spot`}
            label={t("cast.from")}
            value={stored === "spot" ? from : undefined}
            map={sceneMap(scene)}
            scene={scene}
            nameOf={nameOf}
            except={id}
            readOnly={!canEdit}
            onChange={(spot) => {
              setAsksSpot(false);
              put("from", spot);
            }}
            onClear={() => put("from", undefined)}
          />
        )}
      </div>
      <div className="flex flex-col gap-1">
        <Label htmlFor={`${field}-after`}>{t("cast.after")}</Label>
        <Select
          className="h-9 w-full max-w-80"
          id={`${field}-after`}
          disabled={!canEdit}
          value={member.after === "back" || member.after === "stays" ? member.after : "unset"}
          options={(["unset", "back", "stays"] as const).map((each) => ({ value: each, label: t(`cast.after_${each}`) }))}
          onValueChange={(picked) => put("after", picked === "unset" ? undefined : picked)}
        />
      </div>
      {canEdit ? (
        <Button ref={remove} type="button" variant="destructive-inline" size="sm" className="-ms-3 self-start" onClick={() => setLeaves(true)}>
          {t("cast.remove", { name })}
        </Button>
      ) : null}
      {leaves ? <RemoveMember {...props} name={name} close={() => setLeaves(false)} onGone={onGone} /> : null}
    </div>
  );
}

/**
 * Returns who a choice stands for, as the cast stores it.
 *
 * @param value - the choice, from {@link useWho}
 * @returns the person
 */
function whoOf(value: string): Readonly<Record<string, unknown>> {
  if (value.startsWith("character:")) return { character: { document: value.slice("character:".length) } };
  return value.startsWith("new:") ? { extra: value.slice("new:".length) } : { player: true };
}
