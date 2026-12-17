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
 * The directions a rig's characters face and the animations they move in.
 *
 * @packageDocumentation
 */

import { useKeptEntries } from "@parison/module-sdk";
import type { KeptEntry } from "@parison/module-sdk";
import { Button, Checkbox, IconButton, KeptEntryItem } from "@parison/ui";
import { X } from "lucide-react";
import { useId } from "react";
import type { ReactElement } from "react";

import type { RigJson } from "../../appearance/compose/compose.ts";
import { rigMessages } from "../messages.ts";
import type { RigLoss } from "../model/guard.ts";
import {
  addAnimation,
  addDirection,
  animationEnd,
  hasStandard,
  MAX_DURATION,
  MAX_FRAMES,
  removeAnimation,
  removeDirection,
  renameDirection,
  setAnimation,
  startStandard,
  toggleAnimationDirection,
} from "../model/rig.ts";
import type { AnimationJson } from "../model/rig.ts";
import { changeOfEntry } from "../useRigChange.ts";

import { AddRow, KeyNote, nameCommit, NameField, NumberField, numberCommit, ProblemNotes } from "./fields.tsx";
import type { RigSectionProps } from "./props.ts";

/**
 * Edits the directions and the animations.
 *
 * @param props - the properties
 * @returns the section
 */
export function MotionSection(props: RigSectionProps): ReactElement {
  const { handle, rig, change, readOnly, problemsAt } = props;
  const t = rigMessages.useT();
  const directions = useKeptEntries(handle, { path: ["directions"], idKey: "key", read: (r) => r.directions });
  const animations = useKeptEntries(handle, { path: ["animations"], idKey: "key", read: (r) => r.animations });
  const toDirections = (): void => document.getElementById("rig-directions-title")?.focus();
  const toAnimations = (): void => document.getElementById("rig-animations-title")?.focus();
  const standard = (): void => {
    void change(
      (r) =>
        startStandard(r, {
          directions: { down: t("standard.down"), left: t("standard.left"), right: t("standard.right"), up: t("standard.up") },
          animations: { idle: t("standard.idle"), walk: t("standard.walk") },
        }),
      { label: t("motion.standard") },
    );
  };
  return (
    <div className="flex flex-col gap-8">
      <h2 className="text-heading text-foreground">{t("motion.question")}</h2>
      {readOnly || hasStandard(rig) ? null : (
        <div className="flex max-w-prose flex-col items-start gap-2">
          <Button variant={rig.directions.length === 0 ? "default" : "secondary"} onClick={standard}>
            {t("motion.standard")}
          </Button>
          <p className="text-caption text-text-secondary">{t("motion.standardHint")}</p>
        </div>
      )}
      <section aria-labelledby="rig-directions-title" className="flex flex-col gap-3">
        <h3 id="rig-directions-title" tabIndex={-1} className="text-ui font-semibold text-foreground outline-none">
          {t("motion.directions")}
        </h3>
        <p className="text-caption max-w-prose text-text-secondary">{t("motion.directionsHint")}</p>
        <ProblemNotes problems={problemsAt("directions")} />
        {directions.length === 0 ? (
          <p className="text-ui text-text-secondary">{t("motion.noDirections")}</p>
        ) : (
          <ul className="flex flex-col divide-y divide-border" aria-labelledby="rig-directions-title">
            {directions.map(({ entry: direction, ...row }) => (
              <KeptEntryItem key={row.key} row={row} canEdit={handle.canEdit} onGone={toDirections} className="py-2" fieldsClassName="flex items-center gap-3">
                <NameField
                  label={t("name")}
                  value={direction.name}
                  readOnly={readOnly}
                  describedBy={`rig-direction-${direction.key}-key`}
                  className="max-w-56"
                  draftKey={`direction:${direction.key}:name`}
                  onCommit={nameCommit(changeOfEntry(row, change), t("motion.directions"), (r, name) => renameDirection(r, direction.key, name))}
                />
                <KeyNote id={`rig-direction-${direction.key}-key`} value={direction.key} />
                {readOnly ? null : (
                  <IconButton
                    className="ml-auto"
                    label={t("motion.removeDirection", { name: direction.name })}
                    icon={<X />}
                    onClick={() => {
                      if (row.removed === null) {
                        void change((r) => removeDirection(r, direction.key), { label: t("motion.removeDirection", { name: direction.name }), intended: new Set([`direction:${direction.key}` as const]) });
                        return;
                      }
                      row.removed.letGo();
                      toDirections();
                    }}
                  />
                )}
              </KeptEntryItem>
            ))}
          </ul>
        )}
        {readOnly ? null : <AddRow draftKey="newDirection" label={t("motion.newDirection")} action={t("motion.addDirection")} onAdd={(name) => change((r) => addDirection(r, name), { label: t("motion.addDirection") })} />}
      </section>
      <section aria-labelledby="rig-animations-title" className="flex flex-col gap-3">
        <h3 id="rig-animations-title" tabIndex={-1} className="text-ui font-semibold text-foreground outline-none">
          {t("motion.animations")}
        </h3>
        {animations.length === 0 ? (
          <p className="text-ui text-text-secondary">{t("motion.noAnimations")}</p>
        ) : (
          <ul className="flex flex-col divide-y divide-border" aria-labelledby="rig-animations-title">
            {animations.map((row) => (
              <AnimationRow key={row.key} {...props} row={row} onGone={toAnimations} />
            ))}
          </ul>
        )}
        {readOnly ? null : (
          <AddRow
            draftKey="newAnimation"
            label={t("motion.newAnimation")}
            action={t("motion.addAnimation")}
            blocked={rig.directions.length === 0 ? t("motion.needsDirection") : undefined}
            onAdd={(name) => change((r) => addAnimation(r, name), { label: t("motion.addAnimation") })}
          />
        )}
      </section>
    </div>
  );
}

/** The properties of {@link AnimationRow}. */
interface AnimationRowProps extends RigSectionProps {
  /** The animation, also one someone else deleted while it was typed in. */
  readonly row: KeptEntry<RigJson, AnimationJson>;
  /** Called when the person left the animation deleted. */
  readonly onGone: () => void;
}

/**
 * Edits one animation: its name, frames, timing, loop and directions.
 *
 * @param props - the properties
 * @returns the row
 */
function AnimationRow({ handle, rig, change: changeRig, readOnly, problemsAt, row, onGone }: AnimationRowProps): ReactElement {
  const t = rigMessages.useT();
  const { entry: animation, removed } = row;
  const change = changeOfEntry(row, changeRig);
  const id = useId();
  const key = animation.key;
  const label = animation.name;
  const even = animation.durations.every((each) => each === animation.durations[0]);
  const facings = animation.directions.map((each) => `facing:${key}@${each}` as const);
  const remove = (): void => {
    if (removed !== null) {
      removed.letGo();
      onGone();
      return;
    }
    void change((r) => removeAnimation(r, key), { label: t("motion.removeAnimation", { name: animation.name }), intended: new Set<RigLoss>(facings) });
  };
  return (
    <KeptEntryItem row={row} canEdit={handle.canEdit} onGone={onGone} className="py-4" fieldsClassName="flex flex-col gap-3">
      <div className="flex items-center gap-3">
        <NameField label={t("name")} value={animation.name} readOnly={readOnly} describedBy={`${id}-key`} className="max-w-56" draftKey={`animation:${key}:name`} onCommit={nameCommit(change, label, (r, name) => setAnimation(r, key, { name }))} />
        <KeyNote id={`${id}-key`} value={key} />
        {readOnly ? null : <IconButton className="ml-auto" label={t("motion.removeAnimation", { name: animation.name })} icon={<X />} onClick={remove} />}
      </div>
      <div className="flex flex-wrap items-start gap-4">
        <NumberField
          label={t("motion.first")}
          value={animation.first + 1}
          min={1}
          max={MAX_FRAMES}
          invalid={t("motion.invalidFirst")}
          readOnly={readOnly}
          draftKey={`animation:${key}:first`}
          onCommit={numberCommit(change, label, (r, value) => setAnimation(r, key, { first: value - 1 }))}
        />
        <NumberField label={t("motion.frames")} value={animation.frames} min={1} max={MAX_FRAMES} invalid={t("motion.invalidFrames")} readOnly={readOnly} draftKey={`animation:${key}:frames`} onCommit={numberCommit(change, label, (r, value) => setAnimation(r, key, { frames: value }))} />
        <NumberField
          label={t("motion.duration")}
          value={animation.durations[0] ?? 0}
          min={1}
          max={MAX_DURATION}
          invalid={t("motion.invalidDuration")}
          hint={even ? undefined : t("motion.mixed")}
          readOnly={readOnly}
          draftKey={`animation:${key}:duration`}
          onCommit={numberCommit(change, label, (r, value) => setAnimation(r, key, { duration: value }))}
        />
        <label className="text-ui mt-7 flex items-center gap-2">
          <Checkbox checked={animation.loop} disabled={readOnly} onCheckedChange={(loop) => void change((r) => setAnimation(r, key, { loop }), { label })} />
          {t("motion.loop")}
        </label>
      </div>
      <fieldset className="flex flex-col gap-1.5" aria-describedby={`${id}-last`}>
        <legend className="text-sm font-medium">{t("motion.faces")}</legend>
        <div className="flex flex-wrap gap-x-4 gap-y-2">
          {rig.directions.map((direction) => {
            const on = animation.directions.includes(direction.key);
            const last = on && animation.directions.length === 1;
            return (
              <label key={direction.key} className="text-ui flex items-center gap-2">
                <Checkbox
                  checked={on}
                  disabled={readOnly || last}
                  onCheckedChange={() => void change((r) => toggleAnimationDirection(r, key, direction.key), { label, intended: new Set<RigLoss>([`facing:${key}@${direction.key}`]) })}
                />
                {direction.name}
              </label>
            );
          })}
        </div>
        <p id={`${id}-last`} className="text-caption text-text-secondary">
          {animation.directions.length === 1 ? `${t("motion.lastDirection")} ` : ""}
          {t("motion.used", { from: animation.first + 1, to: animationEnd(animation) })}
        </p>
      </fieldset>
      <ProblemNotes problems={problemsAt(`animation:${key}`)} />
    </KeptEntryItem>
  );
}
