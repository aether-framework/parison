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
 * A character's basics: the role it plays, the archetype it is built on and where it lives; and the guide that asks
 * for the home while a character has none.
 *
 * Every change goes through the editor's safety net: a value inherited from the archetype is only shown until the
 * person customizes it, and anything that would go asks first.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet, stableId } from "@parison/module-sdk";
import { IconButton, Label, Select } from "@parison/ui";
import type { SelectOption } from "@parison/ui";
import { X } from "lucide-react";
import { useId } from "react";
import type { ReactElement } from "react";

import type { LocationJson } from "../../schedule/model/schedule.ts";
import { useGuardedChange } from "../inherit/ui/guarded.ts";
import { SlotLine } from "../inherit/ui/Inherited.tsx";
import type { SectionProps } from "../inherit/ui/section.ts";
import { useWholeSlot } from "../inherit/ui/WholeSlot.tsx";
import { archetypeChoices, primaryHome, withArchetype, withHome } from "./model/basics.ts";
import { basicsMessages } from "./messages.ts";

/** The choice of no role or no archetype. */
const NONE = "";

/**
 * Shows and edits the role, the archetype and, for a character, the everyday home.
 *
 * @param props - the section's document, archetypes and access
 * @returns the section
 */
export function Basics(props: SectionProps): ReactElement {
  const t = basicsMessages.useT();
  const id = useId();
  const guarded = useGuardedChange();
  const role = useWholeSlot(props, "role", t("undo.role"), () => t("basics.describeRole"));
  const roles = props.cast.roles ?? [];
  const roleKey = typeof role.value === "string" ? role.value : NONE;
  const roleOptions: SelectOption[] = [
    { value: NONE, label: t("basics.noRole") },
    ...roles.map((entry) => ({ value: entry.key, label: entry.name || entry.key })),
    ...(roleKey !== NONE && !roles.some((entry) => entry.key === roleKey) ? [{ value: roleKey, label: roleKey }] : []),
  ];
  const content = props.handle.content;
  const current = content.inherits?.archetype.document ?? NONE;
  const choices = archetypeChoices(props.id, content, props.archetypes.list, props.archetypes.lookup);
  const archetypeOptions: SelectOption[] = [
    { value: NONE, label: t("basics.builtOnNone") },
    ...choices.map((entry) => ({ value: entry.id, label: entry.name })),
    ...(current !== NONE && !choices.some((entry) => entry.id === current) ? [{ value: current, label: props.archetypes.list.find((entry) => entry.id === current)?.name ?? current }] : []),
  ];
  const build = (next: string): void => {
    if (next === current) return;
    void guarded(props.handle, (stored) => withArchetype(stored, next === NONE ? null : next), { label: t("undo.archetype"), describe: () => t("basics.describeValue") });
  };
  return (
    <section aria-labelledby={`${id}-title`} className="flex max-w-xl flex-col gap-5">
      <h2 id={`${id}-title`} className="text-heading text-foreground">
        {t("basics.title", { name: props.name })}
      </h2>
      <div className="flex flex-col gap-1.5">
        <Label htmlFor={`${id}-role`}>{t("basics.role")}</Label>
        <Select id={`${id}-role`} value={roleKey} options={roleOptions} onValueChange={(next) => void role.replace(next === NONE ? null : next)} disabled={role.readOnly} />
        <SlotLine {...role.line} />
        {roles.length === 0 ? <p className="text-caption text-text-secondary">{t("basics.noRoles")}</p> : null}
      </div>
      {/* An archetype that cannot be read holds the other fields back, not this one: building on another is a way out. */}
      {props.archetypes.list.length === 0 && current === NONE ? null : (
        <div className="flex flex-col gap-1.5">
          <Label htmlFor={`${id}-archetype`}>{t("basics.builtOn")}</Label>
          <Select
            id={`${id}-archetype`}
            value={current}
            options={archetypeOptions}
            onValueChange={build}
            disabled={!props.handle.canEdit || (props.readOnly && props.archetypes.loading)}
          />
          <p className="text-caption text-text-secondary">{t("basics.builtOnHint", { name: props.name })}</p>
        </div>
      )}
      {props.archetype ? null : <HomeField {...props} />}
    </section>
  );
}

/**
 * Edits the everyday home: the one home that always applies. Homes with conditions stay as they are.
 *
 * @param props - the section's document, archetypes and access
 * @returns the field
 */
function HomeField(props: SectionProps): ReactElement {
  const t = basicsMessages.useT();
  const homes = useWholeSlot(props, "homes", t("undo.home"), () => t("basics.describeHome"));
  const primary = primaryHome(homes.value);
  const store = (at: LocationJson | null): void => {
    const id = stableId();
    void homes.change((current) => withHome(current, at, () => id));
  };
  return (
    <div className="flex flex-col gap-1.5">
      <ProvidedOutlet
        slot="core.map/location-field@1"
        props={{ value: primary.at, onChange: (at: LocationJson | null) => store(at), label: t("basics.home"), disabled: homes.readOnly }}
        absent={
          // The field clears itself; without it, this is the one way to take a stored home back.
          <div className="flex items-center gap-2">
            <p className="min-w-0 flex-1 text-caption text-text-secondary">{t("basics.homeAbsent")}</p>
            {primary.at === null || homes.readOnly ? null : <IconButton size="compact" variant="tertiary" label={t("basics.homeClear")} icon={<X aria-hidden />} onClick={() => store(null)} />}
          </div>
        }
      />
      <SlotLine {...homes.line} />
      <p className="text-caption text-text-secondary">{t("basics.homeHint", { name: props.name })}</p>
      {primary.others === 0 ? null : <p className="text-caption text-text-secondary">{t("basics.homeOthers", { count: primary.others })}</p>}
    </div>
  );
}

/**
 * Asks where a character lives while no home reaches it, with the place picker right there. It shows nothing for an
 * archetype, for a person who may not edit, or once any home is set.
 *
 * @param props - the section's document, archetypes and access
 * @returns the guide, or nothing
 */
export function HomeGuide(props: SectionProps): ReactElement | null {
  const t = basicsMessages.useT();
  const id = useId();
  const homes = useWholeSlot(props, "homes", t("undo.home"), () => t("basics.describeHome"));
  const list: readonly unknown[] = Array.isArray(homes.value) ? homes.value : [];
  if (props.archetype || props.readOnly || list.length > 0 || homes.state.kind !== "none") return null;
  return (
    <section aria-labelledby={`${id}-question`} className="mx-6 mb-2 flex flex-col gap-2 rounded-md border border-border bg-card px-4 py-3">
      <h2 id={`${id}-question`} className="text-ui font-medium text-foreground">
        {t("guide.question", { name: props.name })}
      </h2>
      <p className="text-ui text-text-secondary">{t("guide.body", { name: props.name })}</p>
      <div className="max-w-sm">
        <ProvidedOutlet
          slot="core.map/location-field@1"
          props={{ value: null, onChange: (at: LocationJson | null) => void (at === null ? undefined : homes.change((current) => withHome(current, at, stableId))), label: t("basics.home"), disabled: false }}
          absent={<p className="text-caption text-text-secondary">{t("basics.homeAbsent")}</p>}
        />
      </div>
    </section>
  );
}
