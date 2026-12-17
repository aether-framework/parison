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
 * The module tile of the frame and the module's name in the interface language.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import type { LucideIcon } from "lucide-react";
import type { ReactElement } from "react";

import type { ModuleInfo } from "@/api/types";
import { moduleLooks } from "@/lib/modules";

/**
 * The tile of a module in the frame: its icon in its identity color on a 16 % tint of it, 20 px square.
 *
 * @remarks
 * The only place a module's identity color appears in the explorer, the tabs and the path bar: never as a dot, an
 * edge or a text color. Decorative, since the module's or the document's name always stands beside it.
 *
 * @param props - the icon, the identity color and extra classes
 * @returns the tile, hidden from assistive technology
 */
export function ModuleMark({ icon: Icon, color, className }: { icon: LucideIcon; color: string; className?: string }): ReactElement {
  return (
    <span
      aria-hidden
      data-module-tile=""
      className={cn("inline-flex size-5 shrink-0 items-center justify-center rounded-[6px] forced-color-adjust-none", className)}
      style={{ background: `color-mix(in oklab, ${color} 16%, transparent)`, color }}
    >
      <Icon className="size-3.5" />
    </span>
  );
}

/**
 * Names a module in the interface language: its translated name, else its declared name, else its id when it is not
 * installed (the only name there is then).
 *
 * @param modules - the installed modules, once known
 * @param id - the module id
 * @param language - the interface language
 * @returns the name
 */
export function moduleNameOf(modules: readonly ModuleInfo[] | undefined, id: string, language: string): string {
  return moduleLooks(modules, language)(id).name;
}
