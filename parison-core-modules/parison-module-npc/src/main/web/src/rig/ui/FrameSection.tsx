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
 * The frame of a rig: how big one frame is, how many a sheet row holds, and where in it the character stands.
 *
 * @packageDocumentation
 */

import { Button, stateColor } from "@parison/ui";
import type { ReactElement } from "react";

import { sheetSize } from "../../appearance/compose/compose.ts";
import { rigMessages } from "../messages.ts";
import { bottomCenter, MAX_COLUMNS, MAX_FRAME_SIZE, setColumns, setFoot, setFrameSize } from "../model/rig.ts";

import { NumberField, numberCommit, ProblemNotes } from "./fields.tsx";
import type { RigSectionProps } from "./props.ts";

/**
 * Edits the frame size, the columns and the foot.
 *
 * @param props - the properties
 * @returns the section
 */
export function FrameSection({ rig, change, readOnly, problemsAt }: RigSectionProps): ReactElement {
  const t = rigMessages.useT();
  const needed = sheetSize(rig);
  const label = t("tabs.frame");
  const home = bottomCenter(rig.frameWidth, rig.frameHeight);
  const atHome = rig.foot.x === home.x && rig.foot.y === home.y && rig.foot.width === home.width && rig.foot.height === home.height;
  return (
    <div className="flex flex-col gap-8">
      <section aria-labelledby="rig-frame-title" className="flex flex-col gap-4">
        <h2 id="rig-frame-title" className="text-heading text-foreground">
          {t("frame.question")}
        </h2>
        <div className="flex flex-wrap items-start gap-4">
          <NumberField label={t("frame.width")} value={rig.frameWidth} min={1} max={MAX_FRAME_SIZE} invalid={t("frame.invalidSize")} readOnly={readOnly} draftKey="frame:width" onCommit={numberCommit(change, label, (r, value) => setFrameSize(r, value, r.frameHeight))} />
          <NumberField label={t("frame.height")} value={rig.frameHeight} min={1} max={MAX_FRAME_SIZE} invalid={t("frame.invalidSize")} readOnly={readOnly} draftKey="frame:height" onCommit={numberCommit(change, label, (r, value) => setFrameSize(r, r.frameWidth, value))} />
          <NumberField
            label={t("frame.columns")}
            value={rig.columns}
            min={1}
            max={MAX_COLUMNS}
            invalid={t("frame.invalidColumns")}
            hint={t("frame.columnsHint")}
            readOnly={readOnly}
            draftKey="frame:columns"
            onCommit={numberCommit(change, label, (r, value) => setColumns(r, value))}
          />
        </div>
        <ProblemNotes problems={problemsAt("frame")} />
        {rig.animations.length === 0 ? null : <p className="text-ui text-text-secondary">{t("frame.sheet", { width: needed.width, height: needed.height })}</p>}
      </section>
      <section aria-labelledby="rig-foot-title" className="flex flex-col gap-4">
        <h2 id="rig-foot-title" className="text-heading text-foreground">
          {t("foot.question")}
        </h2>
        <p className="text-ui max-w-prose text-text-secondary">{t("foot.hint")}</p>
        <div className="flex flex-wrap items-start gap-6">
          <FootDiagram width={rig.frameWidth} height={rig.frameHeight} foot={rig.foot} />
          <div className="flex flex-col gap-4">
            <div className="flex flex-wrap items-start gap-4">
              <NumberField label={t("foot.x")} value={rig.foot.x} min={0} max={MAX_FRAME_SIZE} invalid={t("foot.invalidPlace")} readOnly={readOnly} draftKey="foot:x" onCommit={numberCommit(change, label, (r, value) => setFoot(r, { x: value }))} />
              <NumberField label={t("foot.y")} value={rig.foot.y} min={0} max={MAX_FRAME_SIZE} invalid={t("foot.invalidPlace")} readOnly={readOnly} draftKey="foot:y" onCommit={numberCommit(change, label, (r, value) => setFoot(r, { y: value }))} />
              <NumberField label={t("foot.width")} value={rig.foot.width} min={1} max={MAX_FRAME_SIZE} invalid={t("foot.invalidSize")} readOnly={readOnly} draftKey="foot:width" onCommit={numberCommit(change, label, (r, value) => setFoot(r, { width: value }))} />
              <NumberField label={t("foot.height")} value={rig.foot.height} min={1} max={MAX_FRAME_SIZE} invalid={t("foot.invalidSize")} readOnly={readOnly} draftKey="foot:height" onCommit={numberCommit(change, label, (r, value) => setFoot(r, { height: value }))} />
            </div>
            <div aria-live="polite">
              <ProblemNotes problems={problemsAt("foot")} />
            </div>
            {readOnly || atHome ? null : (
              <div>
                <Button variant="secondary" onClick={() => void change((r) => setFoot(r, bottomCenter(r.frameWidth, r.frameHeight)), { label })}>
                  {t("foot.reset")}
                </Button>
              </div>
            )}
          </div>
        </div>
      </section>
    </div>
  );
}

/** The properties of {@link FootDiagram}. */
interface FootDiagramProps {
  /** The frame's width. */
  readonly width: number;
  /** The frame's height. */
  readonly height: number;
  /** The foot. */
  readonly foot: { readonly x: number; readonly y: number; readonly width: number; readonly height: number };
}

/**
 * Draws the frame with the foot in it, so a person sees where the numbers put it. The numbers beside it say the same,
 * so the drawing is hidden from assistive technology.
 *
 * @param props - the properties
 * @returns the drawing
 */
function FootDiagram({ width, height, foot }: FootDiagramProps): ReactElement {
  const longest = Math.max(width, height, foot.x + foot.width, foot.y + foot.height);
  const scale = 112 / longest;
  const outside = foot.x + foot.width > width || foot.y + foot.height > height;
  return (
    <svg aria-hidden="true" width={120} height={120} viewBox="-4 -4 120 120" className="shrink-0 text-text-secondary">
      <rect x={0} y={0} width={width * scale} height={height * scale} fill="none" stroke="currentColor" strokeDasharray="3 3" />
      <rect
        x={foot.x * scale}
        y={foot.y * scale}
        width={Math.max(foot.width * scale, 3)}
        height={Math.max(foot.height * scale, 3)}
        fill={outside ? stateColor("problem") : "currentColor"}
        className={outside ? undefined : "text-foreground"}
      />
    </svg>
  );
}
