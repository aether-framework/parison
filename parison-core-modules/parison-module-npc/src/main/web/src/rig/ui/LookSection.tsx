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
 * The look slots of a rig: the layers a look is made of, what each hides, and the parts with their sprite sheets.
 *
 * @packageDocumentation
 */

import { AssetError, stableId, useAsset, useAssetActions, useAssetBitmap, useKeptEntries, useProjectWork, useReferenceUses } from "@parison/module-sdk";
import type { AssetRef, KeptEntry, RemovedEntry } from "@parison/module-sdk";
import { Button, Checkbox, IconButton, KeptEntryItem } from "@parison/ui";
import { ArrowDown, ArrowUp, FolderOpen, ImagePlus, Upload, X } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";
import type { DragEvent, ReactElement } from "react";

import type { PartJson, RigJson } from "../../appearance/compose/compose.ts";
import { rigMessages } from "../messages.ts";
import { sheetProblem } from "../model/problems.ts";
import type { RigProblem } from "../model/problems.ts";
import { addPart, addSlot, hiddenBy, moveSlot, removePart, removeSlot, renamePart, renameSlot, setColumns, setHides, setPartSheet, setSlotRequired, slotRule } from "../model/rig.ts";
import type { SlotJson } from "../model/rig.ts";
import { changeOfEntry } from "../useRigChange.ts";

import { AddRow, KeyNote, nameCommit, NameField, ProblemNotes, shown } from "./fields.tsx";
import type { RigSectionProps } from "./props.ts";

/**
 * Edits the slots and their parts.
 *
 * @param props - the properties
 * @returns the section
 */
export function LookSection(props: RigSectionProps): ReactElement {
  const { handle, change, readOnly, problemsAt } = props;
  const t = rigMessages.useT();
  const slots = useKeptEntries(handle, { path: ["slots"], idKey: "key", read: (r) => r.slots });
  const parts = useKeptEntries(handle, { path: ["parts"], read: (r) => r.parts });
  const toHeading = (): void => document.getElementById("rig-look-title")?.focus();
  return (
    <section aria-labelledby="rig-look-title" className="flex flex-col gap-4">
      <h2 id="rig-look-title" tabIndex={-1} className="text-heading text-foreground outline-none">
        {t("look.question")}
      </h2>
      <p className="text-ui max-w-prose text-text-secondary">{t("look.hint")}</p>
      <ProblemNotes problems={problemsAt("rules")} />
      {slots.length === 0 ? (
        <p className="text-ui max-w-prose text-text-secondary">{t("look.noSlots")}</p>
      ) : (
        <ol className="flex flex-col divide-y divide-border" aria-labelledby="rig-look-title">
          {slots.map((row) => (
            <SlotBlock key={row.key} {...props} row={row} parts={parts.filter((part) => part.entry.slot === row.entry.key)} onGone={toHeading} />
          ))}
        </ol>
      )}
      {readOnly ? null : <AddRow draftKey="newSlot" label={t("look.newSlot")} action={t("look.addSlot")} onAdd={(name) => change((r) => addSlot(r, name, t("look.defaultBody")), { label: t("look.addSlot") })} />}
    </section>
  );
}

/** The properties of {@link SlotBlock}. */
interface SlotBlockProps extends RigSectionProps {
  /** The slot, also one someone else deleted while something in it was typed in. */
  readonly row: KeptEntry<RigJson, SlotJson>;
  /** Its parts, kept ones among them. */
  readonly parts: readonly KeptEntry<RigJson, PartJson>[];
  /** Called when the person left the slot deleted. */
  readonly onGone: () => void;
}

/**
 * Answers for a deleted slot and for the parts in it that went with it, so that one question covers them.
 *
 * @param slot - the open question of the slot, if any
 * @param parts - the slot's parts
 * @returns the question to ask
 */
function withParts(slot: RemovedEntry | null, parts: readonly KeptEntry<RigJson, PartJson>[]): RemovedEntry | null {
  if (slot === null) return null;
  const all = [slot, ...parts.flatMap((part) => (part.removed === null ? [] : [part.removed]))];
  return { by: slot.by, returned: slot.returned, keep: () => all.forEach((each) => each.keep()), letGo: () => all.forEach((each) => each.letGo()) };
}

/**
 * Edits one slot: its name, place, whether every look fills it, what it hides, and its parts.
 *
 * @param props - the properties
 * @returns the block
 */
function SlotBlock(props: SlotBlockProps): ReactElement {
  const { rigId, handle, rig, readOnly, problemsAt, row, parts, onGone } = props;
  const t = rigMessages.useT();
  const slot = row.entry;
  const removed = withParts(row.removed, parts);
  const gone = removed !== null;
  const change = changeOfEntry(row, props.change);
  const index = rig.slots.findIndex((each) => each.key === slot.key);
  const id = useId();
  const [picked, setPicked] = useState<AssetRef | null>(null);
  const key = slot.key;
  const label = slot.name;
  const hidden = hiddenBy(rig, key);
  const managed = slotRule(rig, key);
  const others = rig.rules.filter((each) => each.slot === key && each !== managed).length;
  const hide = (other: string, on: boolean): void => {
    const next = on ? [...hidden, other] : hidden.filter((each) => each !== other);
    const names = next.map((each) => rig.slots.find((s) => s.key === each)?.name ?? each).join(", ");
    const intended = managed !== undefined && next.length === 0 ? new Set([`rule:${managed.id}` as const]) : undefined;
    void change((r) => setHides(r, key, next, stableId(), t("look.hideRule", { slot: slot.name, hidden: names })), { label, intended });
  };
  return (
    <KeptEntryItem row={{ ...row, removed }} canEdit={handle.canEdit} onGone={onGone} className="py-4" fieldsClassName="flex flex-col gap-3">
      <div className="flex items-center gap-2">
        <NameField label={t("name")} value={slot.name} readOnly={readOnly} describedBy={`${id}-key`} className="max-w-56" draftKey={`slot:${key}:name`} onCommit={nameCommit(change, label, (r, name) => renameSlot(r, key, name))} />
        <KeyNote id={`${id}-key`} value={key} />
        {readOnly ? null : (
          <div className="ml-auto flex items-center gap-1">
            <IconButton label={t("look.moveUp", { name: slot.name })} icon={<ArrowUp />} disabled={gone || index === 0} onClick={() => void change((r) => moveSlot(r, key, -1), { label })} />
            <IconButton label={t("look.moveDown", { name: slot.name })} icon={<ArrowDown />} disabled={gone || index === rig.slots.length - 1} onClick={() => void change((r) => moveSlot(r, key, 1), { label })} />
            <IconButton
              label={t("look.removeSlot", { name: slot.name })}
              icon={<X />}
              onClick={() => {
                if (removed === null) {
                  void change((r) => removeSlot(r, key), { label: t("look.removeSlot", { name: slot.name }), intended: new Set([`slot:${key}` as const]) });
                  return;
                }
                removed.letGo();
                onGone();
              }}
            />
          </div>
        )}
      </div>
      <label className="text-ui flex items-center gap-2">
        <Checkbox checked={slot.required} disabled={readOnly} onCheckedChange={(required) => void change((r) => setSlotRequired(r, key, required), { label })} />
        {t("look.required")}
      </label>
      <ProblemNotes problems={problemsAt(`slot:${key}`)} />
      {gone || rig.slots.length < 2 ? null : (
        <fieldset className="flex flex-col gap-1.5">
          <legend className="text-sm font-medium">{t("look.hides")}</legend>
          <div className="flex flex-wrap gap-x-4 gap-y-2">
            {rig.slots
              .filter((other) => other.key !== key)
              .map((other) => (
                <label key={other.key} className="text-ui flex items-center gap-2">
                  <Checkbox checked={hidden.includes(other.key)} disabled={readOnly} onCheckedChange={(on) => hide(other.key, on)} />
                  {other.name}
                </label>
              ))}
          </div>
          {others === 0 ? null : <p className="text-caption text-text-secondary">{t("look.otherRules", { count: others })}</p>}
        </fieldset>
      )}
      <div className="flex flex-col gap-2">
        <h3 id={`${id}-parts`} tabIndex={-1} className="text-sm font-medium outline-none">
          {t("look.parts")}
        </h3>
        {parts.length === 0 ? (
          <p className="text-ui text-text-secondary">{t("look.noParts")}</p>
        ) : (
          <ul className="flex flex-col gap-2" aria-labelledby={`${id}-parts`}>
            {parts.map((part) => (
              <PartRow key={part.key} {...props} row={part} asksItself={!gone} onGone={() => document.getElementById(`${id}-parts`)?.focus()} />
            ))}
          </ul>
        )}
        {readOnly || gone ? null : (
          <AddSheets
            rigId={rigId}
            slot={slot}
            onPicked={setPicked}
            onUploaded={(sheets) =>
              void change((r) => sheets.reduce((next, each) => addPart(next, key, { id: stableId(), name: each.name ?? slot.name, sheet: each.sheet }), r), { label: t("look.addPart") })
            }
          />
        )}
        {picked === null || gone ? null : (
          <AddPicked
            sheet={picked}
            onReady={(name) => {
              setPicked(null);
              void change((r) => addPart(r, key, { id: stableId(), name: name ?? slot.name, sheet: picked }), { label: t("look.addPart") });
            }}
          />
        )}
      </div>
    </KeptEntryItem>
  );
}

/** The properties of {@link AddSheets}. */
interface AddSheetsProps {
  /** The rig's document, whose folder uploads go to. */
  readonly rigId: string;
  /** The slot the sheets become parts of. */
  readonly slot: SlotJson;
  /**
   * Called with a sheet the person chose from the project.
   *
   * @param sheet - the sheet
   */
  readonly onPicked: (sheet: AssetRef) => void;
  /**
   * Called with the sheets the person uploaded, each with the name a part takes from its file.
   *
   * @param sheets - the sheets, in the order given
   */
  readonly onUploaded: (sheets: readonly { readonly sheet: AssetRef; readonly name: string | null }[]) => void;
}

/**
 * Names a part after its file: the name without its extension, or `null` when nothing is left.
 *
 * @param file - the file's name
 * @returns the part's name, or `null`
 */
function partNameOf(file: string): string | null {
  const name = file.replace(/\.[^.]+$/u, "").trim();
  return name === "" ? null : name;
}

/**
 * Lets the person add pictures to a slot: drop sprite sheets or upload them into the rig's folder, or choose one
 * from the project, and says where uploads go before and after.
 *
 * @remarks
 * A drop here is taken before the shell's pane, so the sheets become parts instead of only files.
 *
 * @param props - the properties
 * @returns the area
 */
function AddSheets({ rigId, slot, onPicked, onUploaded }: AddSheetsProps): ReactElement {
  const t = rigMessages.useT();
  const id = useId();
  const input = useRef<HTMLInputElement>(null);
  const { pickAsset, uploadAssets } = useAssetActions();
  const work = useProjectWork();
  const here = work.documents.find((each) => each.id === rigId);
  const folder = here?.folder ?? null;
  const where = here?.location === undefined || here.location === "" ? t("look.top") : here.location;
  const known = here !== undefined || work.status !== "loading";
  const [over, setOver] = useState(false);
  const [uploaded, setUploaded] = useState<{ readonly count: number; readonly name: string; readonly where: string } | null>(null);
  const upload = async (files: readonly File[]): Promise<void> => {
    const images = files.filter((file) => file.type === "" || file.type.startsWith("image/"));
    if (images.length === 0 || !known) return;
    let refs: readonly AssetRef[];
    try {
      refs = await uploadAssets(images, { folder });
    } catch (reason) {
      // The shell already told the person what was refused; nothing was added.
      if (reason instanceof AssetError) return;
      throw reason;
    }
    setUploaded({ count: refs.length, name: images[0]?.name ?? "", where });
    onUploaded(refs.map((sheet, index) => ({ sheet, name: partNameOf(images[index]?.name ?? "") })));
  };
  const carries = (event: DragEvent): boolean => event.dataTransfer.types.includes("Files");
  const choose = async (): Promise<void> => {
    const ref = await pickAsset({ kind: "image", title: t("look.pick", { slot: slot.name }), folder });
    if (ref !== null) onPicked(ref);
  };
  return (
    <div
      role="group"
      aria-label={t("look.addSheets", { slot: slot.name })}
      aria-describedby={`${id}-where`}
      className={`flex flex-col gap-2 rounded-lg border border-dashed p-3 transition-colors ${over ? "border-primary bg-glass-hover" : "border-border"}`}
      onDragOver={(event) => {
        if (!carries(event) || !known) return;
        event.preventDefault();
        event.dataTransfer.dropEffect = "copy";
        setOver(true);
      }}
      onDragLeave={(event) => {
        if (!event.currentTarget.contains(event.relatedTarget as Node | null)) setOver(false);
      }}
      onDrop={(event) => {
        if (!carries(event) || !known) return;
        event.preventDefault();
        setOver(false);
        void upload([...event.dataTransfer.files]);
      }}
    >
      <p className="text-ui text-text-secondary">{over ? t("look.dropping", { where }) : t("look.drop")}</p>
      <div className="flex flex-wrap gap-2">
        <Button variant="secondary" disabled={!known} onClick={() => input.current?.click()}>
          <Upload aria-hidden />
          {t("look.upload")}
        </Button>
        <Button variant="tertiary" onClick={() => void choose()}>
          <FolderOpen aria-hidden />
          {t("look.choose")}
        </Button>
        <input
          ref={input}
          type="file"
          accept="image/*"
          multiple
          hidden
          aria-label={t("look.upload")}
          onChange={(event) => {
            const files = [...(event.currentTarget.files ?? [])];
            event.currentTarget.value = "";
            void upload(files);
          }}
        />
      </div>
      <p id={`${id}-where`} className="text-caption text-text-secondary">
        {t("look.goesTo", { where })}
      </p>
      {uploaded === null ? null : (
        <p role="status" className="text-caption">
          {t("look.uploaded", { count: uploaded.count, name: uploaded.name, where: uploaded.where })}
        </p>
      )}
    </div>
  );
}

/** The properties of {@link AddPicked}. */
interface AddPickedProps {
  /** The sheet the person picked. */
  readonly sheet: AssetRef;
  /**
   * Called once the sheet's name is known.
   *
   * @param name - the sheet's name without its extension, or `null` when the sheet cannot be read
   */
  readonly onReady: (name: string | null) => void;
}

/**
 * Waits for a picked sheet's name, so a new part is named after its sheet in one step.
 *
 * @param props - the properties
 * @returns nothing visible
 */
function AddPicked({ sheet, onReady }: AddPickedProps): null {
  const asset = useAsset(sheet);
  const done = useRef(false);
  useEffect(() => {
    if (done.current || asset.status === "loading") return;
    done.current = true;
    const name = asset.status === "available" ? asset.asset.name.replace(/\.[^.]+$/u, "").trim() : "";
    onReady(name === "" ? null : name);
  }, [asset, onReady]);
  return null;
}

/** The properties of {@link PartRow}. */
interface PartRowProps extends RigSectionProps {
  /** The part, also one someone else deleted while its name was typed. */
  readonly row: KeptEntry<RigJson, PartJson>;
  /** Whether a deleted part asks its own question; one that went with its slot is covered by the slot's. */
  readonly asksItself: boolean;
  /** Called when the person left the part deleted. */
  readonly onGone: () => void;
}

/**
 * Shows one part with its first frame, its name, its sheet and who wears it.
 *
 * @param props - the properties
 * @returns the row
 */
function PartRow({ rigId, handle, rig, change: changeRig, readOnly, problemsAt, row, asksItself, onGone }: PartRowProps): ReactElement {
  const t = rigMessages.useT();
  const { entry: part, removed } = row;
  const change = changeOfEntry(row, changeRig);
  const id = useId();
  const { pickAsset } = useAssetActions();
  const asset = useAsset(part.sheet);
  const uses = useReferenceUses("core.npc/part", `${rigId}#${part.id}`);
  const worn = uses.status === "ready" ? uses.documents.length : 0;
  const size = asset.status === "loading" ? undefined : asset.status === "available" && asset.asset.width !== null && asset.asset.height !== null ? { width: asset.asset.width, height: asset.asset.height } : null;
  const sheet = sheetProblem(rig, part, size);
  const problems = [...(sheet === undefined ? [] : [shown(sheet, t)]), ...problemsAt(`part:${part.id}`)];
  const columns = layoutColumns(sheet);
  const label = part.name;
  const another = async (): Promise<void> => {
    const ref = await pickAsset({ kind: "image", title: t("look.changeSheet", { name: part.name }), current: part.sheet });
    if (ref !== null) void change((r) => setPartSheet(r, part.id, ref), { label });
  };
  const remove = (): void => {
    if (removed === null) {
      void change((r) => removePart(r, part.id), { label: t("look.removePart", { name: part.name }), wornBy: worn });
      return;
    }
    removed.letGo();
    onGone();
  };
  return (
    <KeptEntryItem row={asksItself ? row : { ...row, removed: null }} canEdit={handle.canEdit} onGone={onGone} className="rounded-lg border border-border p-2" fieldsClassName="flex flex-col gap-1.5">
      <div className="flex items-center gap-3">
        <FirstFrame sheet={part.sheet} width={rig.frameWidth} height={rig.frameHeight} />
        <div className="flex min-w-0 flex-1 flex-col gap-1">
          <NameField label={t("look.partName")} value={part.name} readOnly={readOnly} describedBy={`${id}-about`} draftKey={`part:${part.id}:name`} onCommit={nameCommit(change, label, (r, name) => renamePart(r, part.id, name))} />
          <p id={`${id}-about`} className="text-caption truncate text-text-secondary">
            {asset.status === "available" ? t("look.sheetOf", { name: asset.asset.name }) : asset.status === "loading" ? t("look.loading") : t("look.sheetGone")}
            {worn === 0 ? null : ` · ${t("look.wornBy", { count: worn })}`}
          </p>
        </div>
        {readOnly ? null : (
          <div className="flex items-center gap-1">
            <IconButton label={t("look.changeSheet", { name: part.name })} icon={<ImagePlus />} onClick={() => void another()} />
            <IconButton label={t("look.removePart", { name: part.name })} icon={<X />} onClick={remove} />
          </div>
        )}
      </div>
      <ProblemNotes problems={problems} />
      {readOnly || removed !== null || columns === undefined ? null : (
        <div>
          <Button variant="secondary" size="sm" onClick={() => void change((r) => setColumns(r, columns), { label: t("frame.columns") })}>
            {t("look.useColumns", { count: columns })}
          </Button>
        </div>
      )}
    </KeptEntryItem>
  );
}

/**
 * Reads the frames per row a sheet is drawn with from its layout problem, for the button that sets them.
 *
 * @param problem - the sheet's problem, if any
 * @returns the frames per row, or `undefined` when the sheet has no layout problem
 */
function layoutColumns(problem: RigProblem | undefined): number | undefined {
  const columns = problem?.code === "sheetLayout" ? problem.params["columns"] : undefined;
  return typeof columns === "number" ? columns : undefined;
}

/** The properties of {@link FirstFrame}. */
interface FirstFrameProps {
  /** The sheet. */
  readonly sheet: AssetRef;
  /** The frame's width. */
  readonly width: number;
  /** The frame's height. */
  readonly height: number;
}

/**
 * Draws the first frame of a sheet, crisp at any scale; the row's text names the part, so it is decorative.
 *
 * @param props - the properties
 * @returns the drawing
 */
function FirstFrame({ sheet, width, height }: FirstFrameProps): ReactElement {
  const bitmap = useAssetBitmap(sheet);
  const canvas = useRef<HTMLCanvasElement>(null);
  useEffect(() => {
    const element = canvas.current;
    const context = element?.getContext("2d") ?? null;
    if (element === null || context === null) return;
    context.clearRect(0, 0, element.width, element.height);
    if (bitmap.status !== "available") return;
    context.imageSmoothingEnabled = false;
    context.drawImage(bitmap.bitmap, 0, 0, Math.min(width, bitmap.bitmap.width), Math.min(height, bitmap.bitmap.height), 0, 0, Math.min(width, bitmap.bitmap.width), Math.min(height, bitmap.bitmap.height));
  }, [bitmap, width, height]);
  return <canvas ref={canvas} aria-hidden="true" width={width} height={height} className="size-12 shrink-0 rounded-md bg-muted object-contain [image-rendering:pixelated]" />;
}
