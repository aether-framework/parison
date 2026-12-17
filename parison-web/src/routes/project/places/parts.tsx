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
 * The parts the project places share: the page with its header, sections, the plain list of rows, the module tile
 * and the way a change against the server is run.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import { Lock, type LucideIcon } from "lucide-react";
import { useId, useState, type ReactElement, type ReactNode } from "react";
import { useOutletContext } from "react-router";

import { pickLocalized, type DocumentTypeInfo, type FormatInfo, type ModuleInfo, type Project } from "@/api/types";
import { invalidate } from "@/data/resource";
import { useDocumentTitle } from "@/lib/title";

/**
 * Runs changes against the server one at a time, keeps the last failure and refreshes what a change touched.
 *
 * @param refresh - the key prefix to invalidate after a successful change
 * @returns the function that runs a change (and, if given, what follows its success), the key of the change running
 *   and the last failure
 */
export function useChange(refresh: string): {
  change: (key: string, action: () => Promise<unknown>, after?: () => void) => void;
  running: string | null;
  failure: unknown;
} {
  const [running, setRunning] = useState<string | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const change = (key: string, action: () => Promise<unknown>, after?: () => void): void => {
    setFailure(null);
    setRunning(key);
    action()
      .then(() => {
        invalidate(refresh);
        after?.();
      })
      .catch((reason: unknown) => setFailure(reason))
      .finally(() => setRunning(null));
  };
  return { change, running, failure };
}

/**
 * Returns the project of the current place.
 *
 * @returns the project the surrounding editor loaded
 */
export function useProject(): Project {
  return useOutletContext<Project>();
}

/**
 * The name of a module in a language: its translation for the language, or the name it declares.
 *
 * @param module - the module
 * @param language - the BCP 47 tag of the interface language
 * @returns the name; the jar's file name when the manifest could not be read
 */
export function moduleName(module: ModuleInfo, language: string): string {
  return pickLocalized({ text: module.displayName ?? module.file, translations: module.displayNames ?? {} }, language);
}

/**
 * The name of a document type in a language, falling back to its name within the module.
 *
 * @param type - the document type
 * @param language - the BCP 47 tag of the interface language
 * @returns the name people know the type by
 */
export function typeName(type: DocumentTypeInfo, language: string): string {
  return type.displayName === undefined ? type.name : pickLocalized(type.displayName, language);
}

/**
 * The human name and description of each export format of a document type, in the type's order.
 *
 * @remarks
 * A type whose formats declare nothing shows its format names, without a description.
 *
 * @param type - the document type
 * @returns the formats
 */
export function formatsOf(type: DocumentTypeInfo): FormatInfo[] {
  return type.formatDetails ?? type.formats.map((name) => ({ name, displayName: { text: name, translations: {} }, description: null }));
}

/**
 * A page of a project's places: a header with the page's mark, title and purpose, its one action at the end, and the
 * sections below.
 *
 * @remarks
 * The title takes the focus when the editor moves it to the page, as after the last tab was closed.
 *
 * @param props - the page's icon, title and one-line purpose, its action, whether it is a wide reading page, and its sections
 * @returns the page
 */
export function PlacePage({
  icon: Icon,
  title,
  purpose,
  action,
  wide = false,
  children,
}: {
  icon: LucideIcon;
  title: string;
  purpose: string;
  action?: ReactNode;
  wide?: boolean;
  children: ReactNode;
}): ReactElement {
  const project = useOutletContext<Project | undefined>();
  useDocumentTitle([title, project?.name]);
  return (
    <div className="flex flex-col">
      <header className="border-b border-border/70">
        <div className="flex w-full max-w-[55rem] flex-wrap items-center gap-x-4 gap-y-3 px-5 py-4">
          <span aria-hidden className="inline-flex size-8 shrink-0 items-center justify-center rounded-[8px] bg-foreground/[0.07] text-text-secondary">
            <Icon className="size-4" />
          </span>
          <div className="flex min-w-0 flex-1 basis-64 flex-col gap-0.5">
            <h1 tabIndex={-1} className="text-title text-balance outline-none">
              {title}
            </h1>
            <p className="text-ui text-pretty text-text-secondary">{purpose}</p>
          </div>
          {action === undefined ? null : <div className="flex shrink-0 items-center gap-2">{action}</div>}
        </div>
      </header>
      <div className={cn("flex w-full flex-col gap-8 px-5 py-6", wide ? "max-w-[84rem]" : "max-w-[55rem]")}>{children}</div>
    </div>
  );
}

/**
 * A section of a place: a heading, optionally a count and a line of explanation, then its content.
 *
 * @param props - the heading, its leading mark, the count, the explanation and the content
 * @returns the section
 */
export function Section({
  title,
  mark,
  count,
  hint,
  children,
}: {
  title: string;
  mark?: ReactNode;
  count?: number;
  hint?: string;
  children: ReactNode;
}): ReactElement {
  const id = useId();
  return (
    <section aria-labelledby={id} className="flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <h2 id={id} className="flex items-center gap-2 text-heading">
          {mark}
          {title}
          {count === undefined ? null : <span className="figures text-caption text-muted-foreground">{count}</span>}
        </h2>
        {hint === undefined ? null : <p className="text-ui text-pretty text-text-secondary">{hint}</p>}
      </div>
      {children}
    </section>
  );
}

/**
 * The rows of a section as one plain list, divided by hairlines, with no frame of its own.
 *
 * @param props - the rows
 * @returns the list
 */
export function PlainList({ children }: { children: ReactNode }): ReactElement {
  return <ul className="flex flex-col divide-y divide-border/70 border-y border-border/70">{children}</ul>;
}

/**
 * The quiet message of a section with nothing in it.
 *
 * @param props - what is missing and what to do about it
 * @returns the message
 */
export function Empty({ title, hint }: { title: string; hint?: string }): ReactElement {
  return (
    <div className="flex flex-col gap-1 py-2">
      <p className="text-ui font-medium">{title}</p>
      {hint === undefined ? null : <p className="text-ui text-pretty text-text-secondary">{hint}</p>}
    </div>
  );
}

/**
 * Says that the user may look but not change, and who may.
 *
 * @param props - the sentence
 * @returns the note
 */
export function ReadOnlyNote({ children }: { children: string }): ReactElement {
  return (
    <p className="flex items-start gap-2 text-ui text-text-secondary">
      <Lock aria-hidden className="mt-0.5 size-3.5 shrink-0" />
      {children}
    </p>
  );
}

/**
 * The tile of a module: its icon in its identity color on a tint of it.
 *
 * @param props - the icon and the identity color
 * @returns the tile, hidden from assistive technology
 */
export function ModuleTile({ icon: Icon, color }: { icon: LucideIcon; color: string }): ReactElement {
  return (
    <span
      aria-hidden
      className="inline-flex size-7 shrink-0 items-center justify-center rounded-[8px]"
      style={{ background: `color-mix(in oklab, ${color} 16%, transparent)`, color }}
    >
      <Icon className="size-3.5" />
    </span>
  );
}
