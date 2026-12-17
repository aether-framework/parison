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
 * How modules look in the shell: their icon, color and name.
 *
 * @remarks
 * A module's icon is its own SVG when its jar brings one (the server checked it at scan time), else the Lucide icon it
 * names from the set below, else a generic document icon.
 *
 * @packageDocumentation
 */

import {
  BookOpen,
  Box,
  Brush,
  Clapperboard,
  Database,
  Dices,
  FileText,
  Flag,
  Gem,
  Grid3x3,
  Image as ImageIcon,
  Languages,
  Layers,
  Map as MapIcon,
  MessageSquare,
  Music,
  Package,
  Puzzle,
  ScrollText,
  Shield,
  Sparkles,
  Swords,
  Table,
  Trophy,
  Users,
  Workflow,
  type LucideIcon,
  type LucideProps,
} from "lucide-react";
import { createElement, forwardRef } from "react";

import type { ModuleInfo } from "@/api/types";
import { moduleName } from "@/lib/moduleNames";
import { identitiesFor } from "@/lib/palette";

/**
 * The icons a module can name, by their Lucide name.
 *
 * @remarks
 * A module names its icon as text so it does not depend on the shell's build. The shell knows a set chosen for game
 * content; a name outside it falls back to a generic document icon rather than breaking.
 */
const ICONS: Record<string, LucideIcon> = {
  "book-open": BookOpen,
  box: Box,
  brush: Brush,
  clapperboard: Clapperboard,
  database: Database,
  dices: Dices,
  "file-text": FileText,
  flag: Flag,
  gem: Gem,
  "grid-3x3": Grid3x3,
  image: ImageIcon,
  languages: Languages,
  layers: Layers,
  map: MapIcon,
  "message-square": MessageSquare,
  music: Music,
  package: Package,
  "scroll-text": ScrollText,
  shield: Shield,
  sparkles: Sparkles,
  swords: Swords,
  table: Table,
  trophy: Trophy,
  users: Users,
  workflow: Workflow,
};

/** The icon of a module that names none, or one the shell does not know. */
export const FALLBACK_MODULE_ICON: LucideIcon = FileText;

/** The icon of a module that did not load. */
export const BROKEN_MODULE_ICON: LucideIcon = Puzzle;

/**
 * Returns the Lucide icon of a name, if the shell knows it.
 *
 * @param name - the icon's Lucide name in kebab case, such as `users`
 * @returns the icon, or `undefined` for a name outside the shell's set
 */
export function namedIcon(name: string): LucideIcon | undefined {
  return Object.hasOwn(ICONS, name) ? ICONS[name] : undefined;
}

/**
 * The form of the path under which the server serves a module's own icon; any other value is ignored.
 */
const ICON_PATH = /^\/modules\/[a-z0-9.-]{1,64}\/icon\/[0-9a-f]{8}\.svg$/;

/** The properties of a Lucide icon that a mask has no use for. */
const STROKE_PROPS: ReadonlySet<string> = new Set(["absoluteStrokeWidth", "nonScalingStroke", "strokeWidth", "color"]);

/** The icon components made from modules' SVG files, by path, so each keeps its identity across renders. */
const svgIcons = new Map<string, LucideIcon>();

/**
 * Returns an icon component that draws a module's own SVG file in the current text color.
 *
 * @remarks
 * The file is used as a mask over a square of `currentColor`, so only its shapes count, the way the shell's Lucide
 * icons take the color of their place; an SVG used as a mask image cannot run anything. The component takes the same
 * properties as a Lucide icon (`className`, `size`, `style`) and ignores the stroke ones.
 *
 * @param path - the icon's path from the module list
 * @returns the component, or `undefined` when the path does not have the form the server uses
 */
export function svgIcon(path: string): LucideIcon | undefined {
  if (!ICON_PATH.test(path)) {
    return undefined;
  }
  const known = svgIcons.get(path);
  if (known !== undefined) {
    return known;
  }
  const mask = `url("${path}") center / contain no-repeat`;
  const Icon = forwardRef<SVGSVGElement, Omit<LucideProps, "ref">>(function ModuleSvgIcon({ size = 24, style, ...props }, ref) {
    const rest = Object.fromEntries(Object.entries(props).filter(([name]) => !STROKE_PROPS.has(name))) as Omit<LucideProps, "ref">;
    return createElement(
      "svg",
      {
        ...rest,
        ref,
        xmlns: "http://www.w3.org/2000/svg",
        width: size,
        height: size,
        viewBox: "0 0 24 24",
        "aria-hidden": rest["aria-label"] === undefined ? true : undefined,
        "data-module-icon": "",
        style: { mask, WebkitMask: mask, ...style },
      },
      createElement("rect", { width: 24, height: 24, fill: "currentColor" }),
    );
  });
  svgIcons.set(path, Icon);
  return Icon;
}

/**
 * Returns a module's icon: its own SVG file, else the Lucide icon it names, else the generic one.
 *
 * @param module - the module as the server lists it, or `undefined` for a module that is not installed
 * @returns the icon
 */
export function moduleIcon(module: Pick<ModuleInfo, "icon" | "iconUrl"> | undefined): LucideIcon {
  const own = module?.iconUrl === undefined ? undefined : svgIcon(module.iconUrl);
  const named = module?.icon === null || module?.icon === undefined ? undefined : namedIcon(module.icon);
  return own ?? named ?? FALLBACK_MODULE_ICON;
}

/**
 * How one module is shown.
 */
export interface ModuleLook {
  /** The module's name. */
  name: string;
  /** The module's icon. */
  icon: LucideIcon;
  /**
   * The module's identity color, as a CSS value that follows the theme: only ever the fill and icon of the module's
   * tile, never a dot, edge, bar or text color.
   */
  color: string;
}

/**
 * Builds the lookup from module id to how the module is shown.
 *
 * @remarks
 * Identity colors follow the sorted module ids, so a module keeps its color as long as the installed set does not
 * change; the fifth module and beyond, and a document of a module that is not installed, get the neutral ink. Such a
 * document still gets its module's name, as {@link moduleName} finds it, and the generic icon.
 *
 * A document type that names an icon of its own the shell knows shows it in place of the module's icon, so a module's
 * kinds of document, such as maps and tilesets, are told apart at a glance; the color stays the module's.
 *
 * @param modules - the installed modules, once known
 * @param language - the interface language the names are wanted in, as a BCP 47 tag
 * @returns the lookup, from a module id and, for a document, its type's name
 */
export function moduleLooks(modules: readonly ModuleInfo[] | undefined, language: string): (id: string, type?: string) => ModuleLook {
  const installed = (modules ?? []).filter((module) => module.id !== null);
  const colorOf = identitiesFor(installed.map((module) => module.id ?? ""));
  return (id, type) => {
    const module = installed.find((candidate) => candidate.id === id);
    const typeIcon = type === undefined ? undefined : module?.documents.find((document) => document.name === type)?.icon;
    return {
      name: moduleName(installed, id, language),
      icon: (typeIcon === undefined ? undefined : namedIcon(typeIcon)) ?? moduleIcon(module),
      color: colorOf(id),
    };
  };
}

/**
 * Adds to chosen modules every module they need, and puts each needed module before the modules that need it.
 *
 * @remarks
 * The server turns a module on in a project only while the modules it requires are on, so the shell turns modules on
 * in the order returned here. A needed module that is not among `modules` is left out: it cannot be turned on, and the
 * server says why.
 *
 * @param chosen - the ids of the chosen modules
 * @param modules - every module that could be turned on, with what each requires
 * @returns the chosen modules and those they need, each needed one before the first module that needs it
 */
export function withRequired(chosen: readonly string[], modules: readonly Pick<ModuleInfo, "id" | "requires">[]): readonly string[] {
  const known = new Map(modules.filter((module) => module.id !== null).map((module) => [module.id ?? "", module.requires ?? []]));
  const ordered: string[] = [];
  const visit = (id: string, path: ReadonlySet<string>): void => {
    if (ordered.includes(id) || path.has(id) || !known.has(id)) {
      return;
    }
    const inner = new Set(path).add(id);
    for (const needed of known.get(id) ?? []) {
      visit(needed, inner);
    }
    ordered.push(id);
  };
  for (const id of chosen) {
    visit(id, new Set());
  }
  return ordered;
}

/**
 * Removes a module from a choice together with every chosen module that needs it, directly or through another.
 *
 * @param chosen - the ids of the chosen modules
 * @param removed - the id of the module no longer chosen
 * @param modules - every module that could be turned on, with what each requires
 * @returns the remaining choice, in its order
 */
export function withoutDependents(chosen: readonly string[], removed: string, modules: readonly Pick<ModuleInfo, "id" | "requires">[]): readonly string[] {
  const gone = new Set([removed]);
  for (let grew = true; grew; ) {
    grew = false;
    for (const module of modules) {
      const id = module.id ?? "";
      if (!gone.has(id) && chosen.includes(id) && (module.requires ?? []).some((needed) => gone.has(needed))) {
        gone.add(id);
        grew = true;
      }
    }
  }
  return chosen.filter((id) => !gone.has(id));
}
