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
 * What holds for the whole scene.
 *
 * @packageDocumentation
 */

import { Checkbox, IconButton, Label } from "@parison/ui";
import { X } from "lucide-react";
import { useEffect, useId, useRef } from "react";
import type { ReactElement } from "react";

import { changeSetting } from "../edit/scene.ts";
import { SceneExport } from "../export/SceneExport.tsx";
import type { SettingsPlaceProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { ProjectSettingsSection } from "./ProjectSettings.tsx";

/**
 * Shows the settings of the scene.
 *
 * @param props - the scene
 * @returns the panel
 */
export function SettingsPlace(props: SettingsPlaceProps): ReactElement {
  const { scene, canEdit, edit, close } = props;
  const t = messages.useT();
  const id = useId();
  const skippable = (scene as typeof scene & { readonly skippable?: unknown }).skippable !== false;
  const panel = useRef<HTMLElement>(null);
  useEffect(() => {
    panel.current?.focus();
  }, []);
  return (
    <section
      ref={panel}
      tabIndex={-1}
      aria-labelledby={`${id}-heading`}
      onKeyDown={(event) => {
        if (event.key === "Escape") close();
      }}
      className="flex max-h-[50%] shrink-0 flex-col gap-3 overflow-y-auto overscroll-contain border-y border-border px-6 py-4 outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring"
    >
      <div className="flex items-center gap-2">
        <h2 id={`${id}-heading`} className="text-heading min-w-0 flex-1 text-foreground">
          {t("settings.label")}
        </h2>
        <IconButton size="compact" label={t("settings.close")} icon={<X aria-hidden />} onClick={close} />
      </div>
      <div className="flex items-start gap-2">
        <Checkbox id={`${id}-skip`} checked={skippable} disabled={!canEdit} onCheckedChange={(on) => void edit(changeSetting("skippable", on === true ? undefined : false))} />
        <div className="flex flex-col gap-0.5">
          <Label htmlFor={`${id}-skip`}>{t("settings.skippable")}</Label>
          <p className="text-caption text-text-secondary">{t("settings.skippableHint")}</p>
        </div>
      </div>
      {scene.key.trim() === "" ? null : (
        <p className="text-ui flex flex-wrap gap-x-2 text-foreground">
          <span className="text-text-secondary">{t("settings.key")}</span>
          <code className="font-mono break-all select-all">{scene.key}</code>
        </p>
      )}
      <ProjectSettingsSection />
      <SceneExport {...props} />
    </section>
  );
}
