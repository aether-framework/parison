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
 * What other modules add to the bar above the map: their view settings beside the view's own, the overlay menu, and
 * the menu of their actions.
 *
 * @remarks
 * Each control appears only when a module contributes to it, so a project without such modules sees the bar it always
 * had. Overlays are listed by group, each with its module's name, and a failed one stays in the list, unchecked and
 * disabled, with the words that say it was switched off.
 *
 * @packageDocumentation
 */

import { Button, DropdownMenu, Select } from "@parison/ui";
import { ChevronDown, CircleAlert, Layers, Zap } from "lucide-react";
import { Fragment, useId } from "react";
import type { ReactElement } from "react";

import type { MapOverlayGroup } from "../api.ts";
import { messages } from "../messages.ts";
import { MapIcon } from "../view/layers/mapIcons.ts";
import { useMapExtensions } from "./useMapExtensions.tsx";
import type { ContributedSetting } from "./useMapExtensions.tsx";

/** The order of the overlay menu's groups. */
const GROUPS: readonly MapOverlayGroup[] = ["gameplay", "view", "checks"];

/**
 * The view settings other modules add, as switches and choices beside the view's own.
 *
 * @returns the settings, or nothing
 */
export function ContributedSettings(): ReactElement | null {
  const extensions = useMapExtensions();
  if (extensions === null || extensions.settings.length === 0) {
    return null;
  }
  return (
    <>
      {extensions.settings.map((setting) => (
        <ContributedSettingControl key={setting.key} setting={setting} />
      ))}
    </>
  );
}

/**
 * One contributed setting: a switch as a pressed button, a choice as a labeled select.
 *
 * @param props - the setting
 * @returns the control
 */
function ContributedSettingControl({ setting }: { readonly setting: ContributedSetting }): ReactElement {
  const id = useId();
  if (setting.kind === "switch") {
    return (
      <Button
        type="button"
        variant="tertiary"
        size="sm"
        aria-pressed={setting.value === true}
        onClick={() => setting.set(setting.value !== true)}
        className="h-8 px-2 aria-pressed:bg-glass-selected aria-pressed:text-foreground"
        title={setting.module}
        data-contributed-setting={setting.key}
      >
        {setting.title}
      </Button>
    );
  }
  return (
    <div className="flex items-center gap-1.5" data-contributed-setting={setting.key}>
      <label htmlFor={id} className="text-caption text-text-secondary" title={setting.module}>
        {setting.title}
      </label>
      <div className="w-32">
        <Select id={id} className="w-full" value={String(setting.value)} onValueChange={(next) => setting.set(next)} options={setting.choices.map((choice) => ({ value: choice.value, label: choice.title }))} />
      </div>
    </div>
  );
}

/**
 * The overlay menu: what other modules draw on the map, by group, switched on and off by the person.
 *
 * @returns the menu, or nothing without contributed overlays
 */
export function OverlayMenu(): ReactElement | null {
  const t = messages.useT();
  const extensions = useMapExtensions();
  if (extensions === null || extensions.overlays.length === 0) {
    return null;
  }
  const on = extensions.overlays.filter((overlay) => overlay.on).length;
  return (
    <DropdownMenu.Root>
      <DropdownMenu.Trigger asChild>
        <Button type="button" variant="tertiary" size="sm" className="h-8 gap-1.5 px-2" data-overlay-menu="">
          <Layers aria-hidden className="size-4" />
          <span>{t("extend.overlays.menu")}</span>
          {on > 0 ? <span className="figures text-caption text-text-secondary">{on}</span> : null}
          <ChevronDown aria-hidden className="size-3.5" />
        </Button>
      </DropdownMenu.Trigger>
      <DropdownMenu.Content align="end" className="min-w-64 max-w-80">
        {GROUPS.map((group) => {
          const listed = extensions.overlays.filter((overlay) => overlay.group === group);
          if (listed.length === 0) {
            return null;
          }
          return (
            <DropdownMenu.Group key={group}>
              <DropdownMenu.Label>{t(`extend.overlays.groups.${group}`)}</DropdownMenu.Label>
              {listed.map((overlay) => (
                <DropdownMenu.CheckboxItem
                  key={overlay.key}
                  checked={overlay.on}
                  disabled={overlay.failed}
                  onSelect={(event) => event.preventDefault()}
                  onCheckedChange={(checked) => extensions.setOverlay(overlay.key, checked === true)}
                  data-overlay={overlay.key}
                >
                  <span className="flex min-w-0 flex-col">
                    <span className="truncate">{overlay.title}</span>
                    {overlay.failed ? (
                      <span className="inline-flex items-center gap-1 text-caption text-text-secondary">
                        <CircleAlert aria-hidden className="size-3.5 shrink-0" />
                        {t("extend.overlays.failed")}
                      </span>
                    ) : (
                      <span className="truncate text-caption text-text-secondary">{t("extend.overlays.from", { module: overlay.module })}</span>
                    )}
                  </span>
                </DropdownMenu.CheckboxItem>
              ))}
            </DropdownMenu.Group>
          );
        })}
      </DropdownMenu.Content>
    </DropdownMenu.Root>
  );
}

/**
 * The menu of actions other modules add, by module, for those who edit.
 *
 * @returns the menu, or nothing without contributed actions
 */
export function CommandMenu(): ReactElement | null {
  const t = messages.useT();
  const extensions = useMapExtensions();
  if (extensions === null || extensions.commands.length === 0) {
    return null;
  }
  const modules = [...new Set(extensions.commands.map((command) => command.module))];
  return (
    <DropdownMenu.Root>
      <DropdownMenu.Trigger asChild>
        <Button type="button" variant="tertiary" size="sm" className="h-8 gap-1.5 px-2" aria-label={t("extend.commands.label")} data-command-menu="">
          <Zap aria-hidden className="size-4" />
          <span>{t("extend.commands.menu")}</span>
          <ChevronDown aria-hidden className="size-3.5" />
        </Button>
      </DropdownMenu.Trigger>
      <DropdownMenu.Content align="end" className="min-w-64 max-w-80">
        {modules.map((module, index) => (
          <Fragment key={module}>
            {index === 0 ? null : <DropdownMenu.Separator />}
            <DropdownMenu.Label>{module}</DropdownMenu.Label>
            {extensions.commands
              .filter((command) => command.module === module)
              .map((command) => (
                <DropdownMenu.Item key={command.key} disabled={command.unavailable !== null} onSelect={() => command.run()} data-command={command.key}>
                  {command.icon === null ? <span aria-hidden className="size-4 shrink-0" /> : <MapIcon name={command.icon} className="size-4 shrink-0" />}
                  <span className="flex min-w-0 flex-col">
                    <span className="truncate">{command.title}</span>
                    {command.unavailable === null ? null : <span className="truncate text-caption text-text-secondary">{command.unavailable}</span>}
                  </span>
                </DropdownMenu.Item>
              ))}
          </Fragment>
        ))}
      </DropdownMenu.Content>
    </DropdownMenu.Root>
  );
}
