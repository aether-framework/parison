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
 * The bar of object options over the map while an object tool is chosen: undo and redo, the layer objects go to, the
 * snap, and for the selection its position, size and turn as fields, its order, and duplicate, delete, copy, cut and
 * paste.
 *
 * @remarks
 * The bar is one row of a fixed height. Where it is too narrow for everything (a laptop, a longer language, the kind
 * choice of an insert tool), it folds by priority into its "More" menu: first the turn, order and clipboard buttons,
 * then the size and turn fields the inspector repeats, then the snap. Delete and Clear selection stay at the end of
 * the row whatever its width; what still does not fit scrolls sideways. The fields are the single-pointer and keyboard
 * way to move, resize and turn (WCAG 2.5.7): a value is taken on Enter or when the field is left, Escape puts the
 * field back. Every button names its key.
 *
 * @packageDocumentation
 */

import { useDraft, useLanguage } from "@parison/module-sdk";
import { DropdownMenu, IconButton, Select } from "@parison/ui";
import { ArrowDown, ArrowDownToLine, ArrowUp, ArrowUpToLine, ClipboardPaste, Copy, CopyPlus, Ellipsis, LockOpen, Redo2, RotateCcw, RotateCw, Scissors, Spline, Trash2, Undo2, X } from "lucide-react";
import { useEffect, useId, useLayoutEffect, useRef, useState } from "react";
import type { ReactElement, ReactNode, RefObject } from "react";

import { messages } from "../../messages.ts";
import { useMapView } from "../../view/context.ts";
import { layerName } from "../../view/inspector/describe.ts";
import { lockOf } from "../headEdits.ts";
import { localized } from "../../model/schema.ts";
import { isBuiltInObjectTool } from "./session.ts";
import { useEditingState } from "../useEditing.ts";
import { ObjectSelection } from "./selection.ts";
import { resizable } from "./shapes.ts";
import { SNAP_MODES, tidy } from "./shapes.ts";
import type { ObjectChanges } from "./shapes.ts";

/** The value of the kind choice that places plain objects. */
const PLAIN = "plain";

/**
 * How far the bar folds into its menu: 0 nothing; 1 the turn, order and clipboard buttons; 2 also the size and turn
 * fields; 3 also the snap.
 */
type Fold = 0 | 1 | 2 | 3;

/** The deepest fold. */
const MAX_FOLD: Fold = 3;

/**
 * Folds the bar's row by priority while its content is wider than its room, and unfolds it when the row grows past
 * the width it folded at.
 *
 * New content keeps the fold and folds further if it needs to; it never unfolds first. Unfolding on every change of
 * content would take the More menu's button away for a render, after a copy, a cut or a paste chosen from that very
 * menu, and the focus the menu gave back to the button would fall to the page.
 *
 * @param content - what the row holds, as a key; a new key is measured again
 * @returns the row's ref and the fold
 */
function useFold(content: string): { readonly row: RefObject<HTMLDivElement | null>; readonly fold: Fold } {
  const row = useRef<HTMLDivElement | null>(null);
  const [fold, setFold] = useState<Fold>(0);
  const [width, setWidth] = useState(0);
  // The width the row had when it folded each step, so it unfolds only when it has more room than then.
  const foldedAt = useRef<number[]>([]);
  // Measured before the browser paints, so a fold never shows the row overflowing first: React's way to lay out by
  // a measure is a state set in a layout effect, which renders again before the paint.
  useLayoutEffect(() => {
    const element = row.current;
    if (element === null) {
      return;
    }
    if (fold === 0) {
      foldedAt.current = [];
    }
    if (fold < MAX_FOLD && element.scrollWidth > element.clientWidth + 1) {
      foldedAt.current[fold] = element.clientWidth;
      setFold((fold + 1) as Fold);
    }
  }, [content, fold, width]);
  useEffect(() => {
    const element = row.current;
    if (element === null || typeof ResizeObserver === "undefined") {
      return undefined;
    }
    const observer = new ResizeObserver(() => {
      const first = foldedAt.current[0];
      if (first !== undefined && element.clientWidth > first) {
        foldedAt.current = [];
        setFold(0);
      }
      setWidth(element.clientWidth);
    });
    observer.observe(element);
    return () => observer.disconnect();
  }, []);
  return { row, fold };
}

/**
 * Wraps what the bar may fold, so the row's measure can tell it apart.
 *
 * @param props - the content
 * @returns the content in an element of its own
 */
function Foldable(props: { readonly children: ReactNode }): ReactElement {
  return (
    <span data-fold="" className="inline-flex shrink-0 items-center gap-1">
      {props.children}
    </span>
  );
}

/**
 * A thin rule between the bar's groups.
 *
 * @returns the rule
 */
function Rule(): ReactElement {
  return <span aria-hidden className="mx-1 h-4 w-px shrink-0 bg-border" />;
}

/**
 * A number field of the bar: a short visible label and a narrow input that takes its value on Enter or blur.
 *
 * @param props - the label, the full name for assistive technology, the value, the step, and what a new value does;
 *   `onCommit` answers `false` when it refuses the value, such as a width of 0, which then stays in the field
 * @returns the field
 */
function NumberField(props: { readonly label: string; readonly name: string; readonly value: number; readonly step: number; readonly onCommit: (value: number) => unknown }): ReactElement {
  const id = useId();
  const shown = String(tidy(props.value));
  // The text being typed belongs to the value it started from; a new value from anywhere replaces it.
  const [typed, setTyped] = useState({ base: shown, text: shown });
  const draft = typed.base === shown ? typed.text : shown;
  const setDraft = (text: string): void => setTyped({ base: shown, text });
  const commit = (): void => {
    const value = Number(draft.replace(",", "."));
    if (draft.trim() === "" || !Number.isFinite(value)) {
      setDraft(shown);
      return;
    }
    if (tidy(value) !== tidy(props.value)) {
      props.onCommit(value);
    }
  };
  // Typing is the person's until it is stored: never shown as saved, stored when the page goes away or the bar goes.
  // Text that is no number stays in the field then, unstored and counted as unsaved, rather than being thrown away.
  const typedValue = Number(draft.replace(",", "."));
  const typedNumber = draft.trim() !== "" && Number.isFinite(typedValue);
  useDraft(
    `objectBar:${id}`,
    draft === shown || (typedNumber && tidy(typedValue) === tidy(props.value))
      ? null
      : {
          flush: () => typedNumber && props.onCommit(typedValue) !== false,
        },
  );
  return (
    <span className="inline-flex shrink-0 items-center gap-1">
      <label htmlFor={id} className="text-caption text-text-secondary" title={props.name}>
        {props.label}
      </label>
      <input
        id={id}
        type="text"
        inputMode="decimal"
        aria-label={props.name}
        value={draft}
        onChange={(event) => setDraft(event.target.value)}
        onBlur={commit}
        onKeyDown={(event) => {
          if (event.key === "Enter") {
            event.preventDefault();
            commit();
          } else if (event.key === "Escape") {
            event.preventDefault();
            setDraft(shown);
          } else if (event.key === "ArrowUp" || event.key === "ArrowDown") {
            event.preventDefault();
            const base = Number(draft.replace(",", "."));
            const next = tidy((Number.isFinite(base) ? base : props.value) + (event.key === "ArrowUp" ? props.step : -props.step));
            setDraft(String(next));
            props.onCommit(next);
          }
        }}
        className="figures h-7 w-16 rounded-[7px] border border-border bg-background px-1.5 text-caption text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
      />
    </span>
  );
}

/**
 * The bar of object options.
 *
 * @returns the bar, or nothing while no object tool is chosen
 */
export function ObjectBar(): ReactElement | null {
  const t = messages.useT();
  const editing = useEditingState();
  const { head, activeLayer, lockLayer, lockPending, content, kinds: allKinds } = useMapView();
  const objects = editing.objects;
  const { history } = editing;
  const selected = objects.selection.size;
  const single = objects.selection.single();
  const object = single === null ? undefined : content.objects(single.layerId).get(single.id);
  const space = objects.space;
  const lock = activeLayer === null ? null : lockOf(head, activeLayer);
  const lockedBy = lock?.lockedBy ?? null;
  const target = objects.target;
  const session = objects.session;
  const set = (changes: ObjectChanges, word: "done.moved" | "done.resized" | "done.turned"): void => session.setFields(changes, word);
  const step = space === null ? 1 : space.step(objects.snap).x;
  const sized = object !== undefined && resizable(object) && object.shape !== "polygon" && object.shape !== "polyline";
  const shaped = object !== undefined && object.gid === 0 && (object.shape === "polygon" || object.shape === "polyline");
  // The insert tools place objects of a kind other modules contribute, where the kind takes the tool's shape.
  const language = useLanguage();
  const kindId = useId();
  const insertShape = editing.tool === "objects" || editing.tool === "tile" || !isBuiltInObjectTool(editing.tool) ? null : editing.tool;
  const kinds = insertShape === null ? [] : allKinds.filter((kind) => (kind.shapes as readonly string[]).includes(insertShape));
  const chosenKind = kinds.find((kind) => kind.id === objects.kind);
  // With objects selected the kind is theirs: a kind chosen then turns them into it, so it is never silently only the
  // kind of objects yet to be placed. A kind fits a selection when every selected object has one of its shapes.
  const selectedObjects = objects.selection
    .refs()
    .map((ref) => content.objects(ref.layerId).get(ref.id))
    .filter((entry) => entry !== undefined);
  const onSelection = selectedObjects.length > 0 && allKinds.length > 0;
  const fitting = onSelection ? allKinds.filter((kind) => selectedObjects.every((entry) => entry.gid === 0 && (kind.shapes as readonly string[]).includes(entry.shape))) : [];
  const types = new Set(selectedObjects.map((entry) => entry.type ?? ""));
  const sharedType = types.size === 1 ? ([...types][0] ?? "") : null;
  const selectionKind = sharedType === null ? undefined : fitting.find((kind) => kind.tmxType === sharedType);
  const kindValue = !onSelection ? (chosenKind?.id ?? PLAIN) : sharedType === "" ? PLAIN : (selectionKind?.id ?? "");
  const kindPlaceholder = sharedType === null ? t("extend.kind.mixed") : t("extend.kind.other", { name: sharedType });
  const kindOptions = onSelection ? fitting : kinds;
  const kindHint = !onSelection ? t("extend.kind.hint") : insertShape === null ? t("extend.kind.hintSelection") : t("extend.kind.hintBoth");
  // A selection no kind fits says so where an insert tool offers kinds; the select tool then shows nothing of kinds.
  const showKind = onSelection ? fitting.length > 0 || kinds.length > 0 : kinds.length > 0;
  const chooseKind = (next: string): void => {
    if (!onSelection) {
      objects.setKind(next === PLAIN ? null : next);
      return;
    }
    const kind = next === PLAIN ? null : (fitting.find((entry) => entry.id === next) ?? null);
    const what = kind === null ? t("extend.kind.plain") : (localized(kind.displayName, language) ?? kind.name);
    session.setTypeOfSelection(kind?.tmxType ?? "", (count) => t("extend.kind.applied", { count, what }));
    // An insert tool places further objects of the kind chosen, when it fits the tool's shape.
    if (insertShape !== null && (kind === null || kinds.includes(kind))) {
      objects.setKind(kind?.id ?? null);
    }
  };
  const { row, fold } = useFold([language, selected > 0, object?.shape ?? "", sized, shaped, kinds.length, onSelection, objects.canPaste, lockedBy !== null, target?.problem ?? ""].join("\u0000"));
  const moreItems: ReactElement[] = [];
  const menuItem = (key: string, label: string, run: () => void, icon: ReactElement): void => {
    moreItems.push(
      <DropdownMenu.Item key={key} onSelect={run}>
        <span aria-hidden className="inline-flex size-4 shrink-0 [&_svg]:size-4">
          {icon}
        </span>
        <span className="min-w-0 truncate">{label}</span>
      </DropdownMenu.Item>,
    );
  };
  if (fold >= 1 && selected > 0) {
    menuItem("turnLeft", t("objectEdit.bar.turnLeft"), () => session.turnSelection(-90), <RotateCcw />);
    menuItem("turnRight", t("objectEdit.bar.turnRight"), () => session.turnSelection(90), <RotateCw />);
    moreItems.push(<DropdownMenu.Separator key="s1" />);
    menuItem("raise", t("objectEdit.bar.raise"), () => objects.reorder("raise"), <ArrowUp />);
    menuItem("lower", t("objectEdit.bar.lower"), () => objects.reorder("lower"), <ArrowDown />);
    menuItem("top", t("objectEdit.bar.top"), () => objects.reorder("top"), <ArrowUpToLine />);
    menuItem("bottom", t("objectEdit.bar.bottom"), () => objects.reorder("bottom"), <ArrowDownToLine />);
    moreItems.push(<DropdownMenu.Separator key="s2" />);
    menuItem("duplicate", t("objectEdit.bar.duplicate"), () => session.duplicate(), <CopyPlus />);
    menuItem("copy", t("objectEdit.bar.copy"), () => session.copy(), <Copy />);
    menuItem("cut", t("objectEdit.bar.cut"), () => session.cut(), <Scissors />);
  }
  if (fold >= 1 && objects.canPaste) {
    menuItem("paste", t("objectEdit.bar.paste"), () => session.paste(null), <ClipboardPaste />);
  }
  const snapMenu = fold >= 3 ? (
    <DropdownMenu.Group key="snap">
      {moreItems.length === 0 ? null : <DropdownMenu.Separator />}
      <DropdownMenu.Label>{t("objectEdit.bar.snap")}</DropdownMenu.Label>
      <DropdownMenu.RadioGroup value={objects.snap} onValueChange={(mode) => objects.setSnap(mode as typeof objects.snap)}>
        {SNAP_MODES.map((mode) => (
          <DropdownMenu.RadioItem key={mode} value={mode}>
            {t(`objectEdit.bar.${mode}`)}
          </DropdownMenu.RadioItem>
        ))}
      </DropdownMenu.RadioGroup>
    </DropdownMenu.Group>
  ) : null;

  return (
    <div
      role="toolbar"
      aria-label={t("objectEdit.bar.label")}
      className="flex h-10 shrink-0 flex-nowrap items-center gap-1 border-b border-border/70 bg-card px-2 max-md:me-14"
    >
      <div ref={row} data-object-bar-row="" className="flex h-full min-w-0 flex-1 flex-nowrap items-center gap-1 overflow-x-auto overflow-y-hidden [scrollbar-width:thin]">
        <IconButton
          label={history.canUndo ? t("edit.bar.undoWith", { what: history.undoLabel ?? t("edit.bar.undo") }) : t("edit.bar.nothingToUndo")}
          icon={<Undo2 />}
          tooltip
          disabled={!history.canUndo}
          onClick={() => history.undo()}
        />
        <IconButton
          label={history.canRedo ? t("edit.bar.redoWith", { what: history.redoLabel ?? t("edit.bar.redo") }) : t("edit.bar.nothingToRedo")}
          icon={<Redo2 />}
          tooltip
          disabled={!history.canRedo}
          onClick={() => history.redo()}
        />
        {!showKind ? null : onSelection && fitting.length === 0 ? (
          <>
            <Rule />
            <span className="shrink-0 px-1 text-caption whitespace-nowrap text-text-secondary">{t("extend.kind.noFit")}</span>
          </>
        ) : (
          <>
            <Rule />
            <span className="inline-flex shrink-0 items-center gap-1.5" title={kindHint}>
              <label htmlFor={kindId} className="text-caption text-text-secondary">
                {t("extend.kind.label")}
              </label>
              <span className="w-40">
                <Select
                  id={kindId}
                  className="h-7 w-full"
                  value={kindValue}
                  placeholder={kindPlaceholder}
                  onValueChange={chooseKind}
                  options={[{ value: PLAIN, label: t("extend.kind.plain") }, ...kindOptions.map((kind) => ({ value: kind.id, label: localized(kind.displayName, language) ?? kind.name }))]}
                />
              </span>
            </span>
          </>
        )}
        {selected > 0 && target?.problem === null && lockedBy === null ? null : <Rule />}
        {lockedBy !== null && lockLayer !== null ? (
          <>
            <span className="shrink-0 px-1 text-caption whitespace-nowrap text-foreground" data-problem="">
              {t("edit.bar.locked", { layer: layerName(t, lockedBy) })}
            </span>
            <button
              type="button"
              disabled={lockPending}
              title={t("edit.lock.hint")}
              onClick={() => lockLayer(lockedBy.id, false)}
              className="inline-flex h-7 shrink-0 items-center gap-1.5 rounded-[7px] px-2 text-caption whitespace-nowrap text-accent-text outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-70 [&_svg]:size-3.5"
            >
              <LockOpen aria-hidden />
              {lockPending ? t("edit.lock.saving") : t("edit.bar.unlockEveryone")}
            </button>
          </>
        ) : selected > 0 && target?.problem === null ? null : (
          // With a selection, its fields need the room; the layer is named again when nothing is selected.
          <span className="shrink-0 px-1 text-caption whitespace-nowrap" title={target?.problem ?? t("objectEdit.bar.layerHint")}>
            {target === null ? (
              <span className="text-text-secondary">{t("objectEdit.layer.none")}</span>
            ) : target.problem === null ? (
              <span className="text-foreground">{t(editing.tool === "objects" ? "objectEdit.bar.layerSelecting" : "objectEdit.bar.layer", { layer: target.name })}</span>
            ) : (
              <span className="text-foreground" data-problem="">
                {target.problem}
              </span>
            )}
          </span>
        )}
        {selected > 0 ? (
          <>
            <Rule />
            <span className="figures shrink-0 px-1 text-caption whitespace-nowrap text-foreground">{t("objectEdit.bar.selection", { count: selected })}</span>
            {object !== undefined ? (
              <>
                <NumberField label={t("objectEdit.bar.x")} name={`${t("objectEdit.bar.position")}: ${t("objectEdit.bar.x")}`} value={object.x} step={step} onCommit={(x) => set({ x: tidy(x) }, "done.moved")} />
                <NumberField label={t("objectEdit.bar.y")} name={`${t("objectEdit.bar.position")}: ${t("objectEdit.bar.y")}`} value={object.y} step={step} onCommit={(y) => set({ y: tidy(y) }, "done.moved")} />
                {sized && fold < 2 ? (
                  <Foldable>
                    <NumberField label={t("objectEdit.bar.width")} name={`${t("objectEdit.bar.size")}: ${t("objectEdit.bar.width")}`} value={object.width} step={step} onCommit={(width) => (width > 0 ? set({ width: tidy(width) }, "done.resized") : false)} />
                    <NumberField label={t("objectEdit.bar.height")} name={`${t("objectEdit.bar.size")}: ${t("objectEdit.bar.height")}`} value={object.height} step={step} onCommit={(height) => (height > 0 ? set({ height: tidy(height) }, "done.resized") : false)} />
                  </Foldable>
                ) : null}
                {object.shape !== "point" && fold < 2 ? (
                  <Foldable>
                    <NumberField label={t("objectEdit.bar.rotation")} name={t("objectEdit.bar.rotation")} value={object.rotation} step={15} onCommit={(rotation) => set({ rotation: tidy(rotation) }, "done.turned")} />
                  </Foldable>
                ) : null}
              </>
            ) : null}
            {fold >= 1 ? null : (
              <Foldable>
                <IconButton label={t("objectEdit.bar.turnLeft")} icon={<RotateCcw />} tooltip onClick={() => session.turnSelection(-90)} />
                <IconButton label={t("objectEdit.bar.turnRight")} icon={<RotateCw />} tooltip onClick={() => session.turnSelection(90)} />
              </Foldable>
            )}
            {shaped ? (
              <IconButton
                label={t("objectEdit.bar.points")}
                icon={<Spline />}
                tooltip
                aria-pressed={objects.vertexMode}
                className="aria-pressed:bg-glass-selected aria-pressed:text-foreground"
                onClick={() => objects.setVertexMode(!objects.vertexMode)}
              />
            ) : null}
            {objects.vertexMode && session.chosenVertex !== null ? (
              <IconButton label={t("objectEdit.bar.removePoint")} icon={<X />} tooltip onClick={() => session.removeChosenVertex()} />
            ) : null}
            {fold >= 1 ? null : (
              <Foldable>
                <Rule />
                <IconButton label={t("objectEdit.bar.raise")} icon={<ArrowUp />} tooltip onClick={() => objects.reorder("raise")} />
                <IconButton label={t("objectEdit.bar.lower")} icon={<ArrowDown />} tooltip onClick={() => objects.reorder("lower")} />
                <IconButton label={t("objectEdit.bar.top")} icon={<ArrowUpToLine />} tooltip onClick={() => objects.reorder("top")} />
                <IconButton label={t("objectEdit.bar.bottom")} icon={<ArrowDownToLine />} tooltip onClick={() => objects.reorder("bottom")} />
                <Rule />
                <IconButton label={t("objectEdit.bar.duplicate")} icon={<CopyPlus />} tooltip onClick={() => session.duplicate()} />
                <IconButton label={t("objectEdit.bar.copy")} icon={<Copy />} tooltip onClick={() => session.copy()} />
                <IconButton label={t("objectEdit.bar.cut")} icon={<Scissors />} tooltip onClick={() => session.cut()} />
              </Foldable>
            )}
          </>
        ) : null}
        {objects.canPaste && fold < 1 ? (
          <Foldable>
            <IconButton label={t("objectEdit.bar.paste")} icon={<ClipboardPaste />} tooltip onClick={() => session.paste(null)} />
          </Foldable>
        ) : null}
        {/* The snap comes last: it is set once in a while, and the selection's fields need the room first. */}
        {fold >= 3 ? null : (
          <Foldable>
            <Rule />
            <div role="radiogroup" aria-label={t("objectEdit.bar.snap")} title={t("objectEdit.bar.snapHint")} className="inline-flex shrink-0 items-center gap-0.5">
              <span aria-hidden className="px-1 text-caption text-text-secondary">
                {t("objectEdit.bar.snap")}
              </span>
              {SNAP_MODES.map((mode) => (
                <button
                  key={mode}
                  type="button"
                  role="radio"
                  aria-checked={objects.snap === mode}
                  onClick={() => objects.setSnap(mode)}
                  className="inline-flex h-7 items-center rounded-[7px] px-2 text-caption whitespace-nowrap text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring aria-checked:bg-glass-selected aria-checked:text-foreground"
                >
                  {t(`objectEdit.bar.${mode}`)}
                </button>
              ))}
            </div>
          </Foldable>
          )}
      </div>
      {/* What the row folds waits in the menu; Delete and Clear selection never leave the bar. */}
      {moreItems.length === 0 && snapMenu === null ? null : (
        <DropdownMenu.Root>
          <DropdownMenu.Trigger asChild>
            <IconButton label={t("objectEdit.bar.more")} icon={<Ellipsis />} tooltip />
          </DropdownMenu.Trigger>
          <DropdownMenu.Content align="end" className="min-w-56">
            {moreItems}
            {snapMenu}
          </DropdownMenu.Content>
        </DropdownMenu.Root>
      )}
      {selected > 0 ? (
        <span className="inline-flex shrink-0 items-center gap-1">
          <IconButton label={t("objectEdit.bar.delete")} icon={<Trash2 />} tooltip onClick={() => session.deleteSelection()} />
          <IconButton label={t("objectEdit.bar.clear")} icon={<X />} tooltip onClick={() => objects.select(ObjectSelection.EMPTY)} />
        </span>
      ) : null}
    </div>
  );
}
