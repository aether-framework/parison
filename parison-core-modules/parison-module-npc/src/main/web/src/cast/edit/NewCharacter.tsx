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
 * Making a character or an archetype from the cast: a name, the archetype it is built on and where it lives, in one
 * short dialog, after which the character studio opens on it.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet, actionRef, openDocument, useAction, useService } from "@parison/module-sdk";
import { Button, Dialog, Input, Label, Select } from "@parison/ui";
import type { SelectOption } from "@parison/ui";
import { Plus } from "lucide-react";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import { CHARACTER_TEXT, useTextEdits } from "../../editor/profile/textStore.ts";
import { primaryHome } from "../../editor/basics/model/basics.ts";
import { resolve } from "../../editor/inherit/model/inheritance.ts";
import type { LocationJson } from "../../schedule/model/schedule.ts";
import type { ArchetypeEntry, ProjectArchetypes } from "../../service/characters.ts";

import { castEditorMessages } from "./messages.ts";

/** The input of the `character_create` action. */
export interface CreateInput {
  /** The name, as typed. */
  readonly name: string;
  /** `true` to make an archetype; absent for a character. */
  readonly archetype?: boolean;
  /** The id of the archetype to build it on; absent for none. */
  readonly inherits?: string;
  /** The map of its home; absent for no home of its own. */
  readonly homeMap?: string;
  /** The object of its home on that map; absent for no home of its own. */
  readonly homeObject?: string;
}

/** The output of the `character_create` action. */
export interface CreateOutput {
  /** The new document's id. */
  readonly id: string;
  /** Its export key. */
  readonly key: string;
}

/** Makes a character or an archetype with its name, archetype and home. */
export const CHARACTER_CREATE = actionRef<CreateInput, CreateOutput>("core.npc.character_create", 1);

/** The value of the archetype picker for "no archetype". */
const NONE = "";

/** The properties of {@link NewCharacter}. */
export interface NewCharacterProps {
  /** What to make. */
  readonly kind: "character" | "archetype";
  /** The project's archetypes. */
  readonly archetypes: ProjectArchetypes;
  /** Whether the person may create documents; without it the button is not shown. */
  readonly canCreate: boolean;
}

/**
 * Builds the input of the action from the dialog's state.
 *
 * @param kind - what to make
 * @param name - the typed name
 * @param inherits - the chosen archetype, or {@link NONE}
 * @param home - the chosen home, or `null`
 * @returns the input
 */
export function createInput(kind: "character" | "archetype", name: string, inherits: string, home: LocationJson | null): CreateInput {
  return {
    name: name.trim(),
    ...(kind === "archetype" ? { archetype: true } : {}),
    ...(inherits === NONE ? {} : { inherits }),
    ...(home === null ? {} : { homeMap: home.map.document, homeObject: home.object }),
  };
}

/**
 * The button that makes a character or an archetype, and its dialog.
 *
 * @param props - the properties
 * @returns the button and the dialog, or nothing when the person may not create
 */
export function NewCharacter({ kind, archetypes, canCreate }: NewCharacterProps): ReactElement | null {
  const t = castEditorMessages.useT();
  const id = useId();
  const create = useAction(CHARACTER_CREATE);
  const text = useAction(CHARACTER_TEXT);
  const texts = useTextEdits();
  const translation = useService("core.translation/strings@1", "^1.0") !== null;
  const [open, setOpen] = useState(false);
  const [name, setName] = useState("");
  const [inherits, setInherits] = useState(NONE);
  const [home, setHome] = useState<LocationJson | null>(null);
  const [problem, setProblem] = useState<string | null>(null);
  const [pending, setPending] = useState(false);
  if (!canCreate) return null;
  const parent: ArchetypeEntry | undefined = archetypes.list.find((entry) => entry.id === inherits);
  const parentHomes = parent === undefined ? undefined : resolve(parent.id, parent.content, archetypes.lookup).values.homes;
  const inheritedHome = parentHomes !== undefined;
  // The picker opens where the archetype lives, when it lives somewhere.
  const parentHomeMap = primaryHome(parentHomes).at?.map.document;
  const options: SelectOption[] = [
    { value: NONE, label: t("create.builtOnNone") },
    ...archetypes.list.map((entry) => ({ value: entry.id, label: entry.name || entry.content.key })),
  ];
  const reset = (): void => {
    setName("");
    setInherits(NONE);
    setHome(null);
    setProblem(null);
  };
  const submit = async (): Promise<void> => {
    if (pending) return;
    const typed = name.trim();
    if (typed === "") {
      setProblem(t("create.nameMissing"));
      return;
    }
    setPending(true);
    setProblem(null);
    try {
      const created = await create.run(createInput(kind, typed, inherits, home));
      if (!translation) {
        // Without translations no name can be stored. The document's own name shows the typed one, unless the archetype
        // has a name or cannot be read: then the typed name waits in the name field, and nobody takes the other for it.
        const above = parent === undefined ? null : resolve(parent.id, parent.content, archetypes.lookup);
        if (inherits !== NONE && (above === null || above.broken !== null || above.values.name !== undefined)) {
          texts.keepRefused(created.id, "name", typed, new Error(t("create.nameWaits")));
        }
      } else {
        try {
          await text.run({ character: created.id, slot: "name", text: typed, base: "" });
        } catch (error: unknown) {
          // The character is there, so the dialog is done; its name field opens with the typed name and the reason.
          texts.keepRefused(created.id, "name", typed, error);
        }
      }
      setOpen(false);
      reset();
      openDocument(created.id);
    } catch (error: unknown) {
      setProblem(t("create.failed", { name: typed, reason: error instanceof Error ? error.message : String(error) }));
    } finally {
      setPending(false);
    }
  };
  const archetype = kind === "archetype";
  return (
    <>
      <Button type="button" variant={archetype ? "secondary" : "primary"} onClick={() => setOpen(true)}>
        <Plus aria-hidden className="size-4" />
        {t(archetype ? "create.archetype" : "create.character")}
      </Button>
      <Dialog
        open={open}
        onOpenChange={(next) => {
          if (pending) return;
          setOpen(next);
          if (!next) reset();
        }}
        title={t(archetype ? "create.archetypeTitle" : "create.characterTitle")}
        description={t(archetype ? "create.archetypeBody" : "create.characterBody")}
        onSubmit={() => void submit()}
        footer={
          <>
            <Button type="button" variant="tertiary" disabled={pending} onClick={() => setOpen(false)}>
              {t("create.cancel")}
            </Button>
            <Button type="submit" variant="primary" disabled={pending}>
              {pending ? t("create.submitting") : t("create.submit")}
            </Button>
          </>
        }
      >
        <div className="flex flex-col gap-5">
          <div className="flex flex-col gap-1.5">
            <Label htmlFor={`${id}-name`}>{t("create.name")}</Label>
            <Input
              id={`${id}-name`}
              value={name}
              autoComplete="off"
              placeholder={t(archetype ? "create.archetypePlaceholder" : "create.namePlaceholder")}
              aria-invalid={problem !== null && name.trim() === ""}
              aria-describedby={problem === null ? undefined : `${id}-problem`}
              onChange={(event) => {
                setName(event.target.value);
                if (problem !== null) setProblem(null);
              }}
            />
          </div>
          {archetypes.list.length === 0 ? null : (
            <div className="flex flex-col gap-1.5">
              <Label htmlFor={`${id}-archetype`}>{t("create.builtOn")}</Label>
              <Select id={`${id}-archetype`} value={inherits} options={options} onValueChange={setInherits} disabled={pending} />
            </div>
          )}
          {archetype ? null : (
            <div className="flex flex-col gap-1.5">
              <ProvidedOutlet
                slot="core.map/location-field@1"
                props={{ value: home, onChange: (at) => setHome(at), label: t("create.home"), disabled: pending, ...(parentHomeMap === undefined ? {} : { nearMaps: [parentHomeMap] }) }}
                absent={<p className="text-caption text-text-secondary">{t("create.homeAbsent")}</p>}
              />
              <p className="text-caption text-text-secondary">
                {inheritedHome && home === null && parent !== undefined ? t("create.homeInherited", { name: parent.name || parent.content.key }) : t("create.homeHint")}
              </p>
            </div>
          )}
          {problem === null ? null : (
            <p id={`${id}-problem`} role="alert" className="text-ui text-state-problem-text">
              {problem}
            </p>
          )}
        </div>
      </Dialog>
    </>
  );
}
