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
 * Asks what happens to somebody's steps before they go.
 *
 * @packageDocumentation
 */

import { Button, Dialog, Label, Select } from "@parison/ui";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import { isObject } from "../scene/document.ts";
import { removeMember, usesOf } from "./cast.ts";
import type { Leaving } from "./cast.ts";
import type { MemberFieldsProps } from "./MemberFields.tsx";

/** The properties of {@link RemoveMember}. */
export interface RemoveMemberProps extends MemberFieldsProps {
  /** Their name. */
  readonly name: string;
  /** Called when the dialog closes. */
  readonly close: () => void;
}

/**
 * Asks how somebody leaves the scene.
 *
 * @param props - who
 * @returns the dialog
 */
export function RemoveMember({ scene, kinds, edit, nameOf, member, name, close, onGone }: RemoveMemberProps): ReactElement {
  const t = messages.useT();
  const id = useId();
  const uses = usesOf(scene, member, kinds);
  const others = scene.cast.filter((each) => isObject(each) && typeof each.id === "string" && each.id !== member);
  const [how, setHow] = useState("open");
  const used = uses.steps.length > 0 || uses.starts || uses.beside.length > 0;
  const ways = [
    { value: "open", label: t("cast.leaveOpen") },
    ...others.map((each) => ({ value: `to:${each.id}`, label: t("cast.takesOver", { name: nameOf(each.id).text }) })),
    ...(uses.own.length === 0 ? [] : [{ value: "delete", label: t("cast.deleteSteps", { count: uses.own.length }) }]),
  ];
  // Somebody who was to take over may have gone meanwhile.
  const now = ways.some((way) => way.value === how) ? how : "open";
  return (
    <Dialog
      open
      onOpenChange={(open) => {
        if (!open) close();
      }}
      title={t("cast.removeTitle", { name })}
      description={used ? t("cast.used", { name, count: uses.steps.length }) : t("cast.unused", { name })}
      footer={
        <>
          <Button type="button" variant="secondary" onClick={close}>
            {t("cast.keep")}
          </Button>
          <Button
            type="button"
            variant="destructive"
            onClick={() => {
              const leaving: Leaving = now === "delete" ? { steps: "delete" } : now.startsWith("to:") ? { steps: "to", to: now.slice(3) } : { steps: "open" };
              close();
              if (edit(removeMember(member, leaving, kinds)) === null) onGone();
            }}
          >
            {t("cast.doRemove")}
          </Button>
        </>
      }
    >
      {used ? (
        <div className="flex flex-col gap-1">
          <Label htmlFor={id}>{t("cast.theirSteps")}</Label>
          <Select id={id} value={now} options={ways} onValueChange={setHow} />
        </div>
      ) : null}
    </Dialog>
  );
}
