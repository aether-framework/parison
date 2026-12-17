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
 * The shell's read-only view of any document's data: an outline of its fields, named the way people read them, that
 * opens level by level, or the JSON itself.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import type { TFunction } from "i18next";
import { ChevronRight } from "lucide-react";
import { useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { StripButton } from "@/modules/bridge/parts";

/** How many children of one object or array the outline shows before it asks to show more. */
export const DATA_PAGE_SIZE = 100;

/** The names of the properties whose text, in this order, best tells the elements of an array apart. */
const LABEL_PROPERTIES = ["name", "key", "title", "label", "id"] as const;

/** How the data is shown. */
type DataMode = "outline" | "json";

/**
 * The properties of {@link DataView}.
 */
export interface DataViewProps {
  /** The document's content, as the server sends it: any JSON value. */
  readonly content: unknown;
  /** The id of the element that names the document, which labels the data. */
  readonly labeledBy: string;
  /**
   * The heading of the notice above the data.
   *
   * @defaultValue "No editor for this content yet"
   */
  readonly title?: string;
  /**
   * One sentence that says why the data can only be read, shown under the heading.
   *
   * @defaultValue that Parison has no editor for this kind of content
   */
  readonly reason?: string;
  /**
   * Buttons that belong to the reason, such as one that reloads or goes back to the editor; shown beside the heading.
   *
   * @defaultValue none
   */
  readonly actions?: ReactNode;
  /**
   * Whether the content is the head alone of a document stored in parts, `{ head, parts: {} }`; a note then says that
   * the parts are left out, so the empty `parts` is not taken for the document's data.
   *
   * @defaultValue false
   */
  readonly headOnly?: boolean;
}

/**
 * A document's data, read only, for any module: why it cannot be changed, then an outline or the JSON.
 *
 * @remarks
 * - The heading says that there is no editor for this content yet and the reason in one sentence, so the person does
 *   not have to guess why nothing can be changed. The view has no save state and no document menu, because nothing in
 *   it can change.
 * - The outline names each field the way a person reads it: `maxLength` is "Max length", the elements of an array are
 *   "Item 1", "Item 2", truth values are "Yes" and "No". A key that is data rather than a name, such as `menu.start`,
 *   is shown as it is. The exact key is in the field's tooltip, and the JSON shows everything as stored.
 * - The outline lists the top level open; each object and array below it is a disclosure that opens on demand and
 *   renders its children only then, so a large document costs little until it is explored. An object or array with
 *   more than {@link DATA_PAGE_SIZE} children shows them a page at a time.
 * - A closed element of an array is headed by its `name`, `key`, `title`, `label` or `id` text, the first it has, so
 *   a list of entries can be scanned without opening each.
 * - The JSON is the content as the server stores it, indented by two spaces, for reading or copying it whole. For a
 *   document stored in parts and read with its head alone, a note under the reason says that the parts are left out.
 *
 * Both are plain HTML, a list of disclosures and a preformatted block, so keyboard and screen reader users get the
 * browser's own behavior.
 *
 * @param props - the content, the id of the heading that names the document, the notice's heading, the reason, its actions, and whether only a head is shown
 * @returns the data view
 */
export function DataView({ content, labeledBy, title, reason, actions, headOnly = false }: DataViewProps): ReactElement {
  const { t } = useTranslation();
  const [mode, setMode] = useState<DataMode>("outline");
  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="flex shrink-0 flex-wrap items-start gap-x-4 gap-y-2 border-b border-border/70 px-4 py-3 sm:px-6">
        <div className="flex min-w-0 flex-1 basis-80 flex-col gap-1">
          <h2 className="text-heading text-pretty">{title ?? t("dataView.noEditorTitle")}</h2>
          <p className="max-w-prose text-ui text-pretty text-text-secondary">{reason ?? t("dataView.reason")}</p>
          {headOnly ? <p className="max-w-prose text-ui text-pretty text-text-secondary">{t("dataView.headOnly")}</p> : null}
        </div>
        {actions === undefined ? null : <div className="flex shrink-0 items-center gap-2">{actions}</div>}
      </div>
      <div className="flex shrink-0 items-center gap-2 border-b border-border/70 px-4 py-1 sm:px-6">
        <p className="min-w-0 flex-1 truncate text-caption text-text-secondary">{shapeOf(content, t)}</p>
        <div role="group" aria-label={t("dataView.showAs")} className="flex items-center gap-0.5">
          <ModeButton current={mode} mode="outline" onSelect={setMode}>
            {t("dataView.outline")}
          </ModeButton>
          <ModeButton current={mode} mode="json" onSelect={setMode}>
            {t("dataView.json")}
          </ModeButton>
        </div>
      </div>
      {mode === "json" ? (
        <pre
          aria-labelledby={labeledBy}
          tabIndex={0}
          className="min-h-0 flex-1 overflow-auto p-4 font-mono text-caption leading-relaxed outline-none [tab-size:2] focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset sm:px-6"
        >
          {JSON.stringify(content, null, 2)}
        </pre>
      ) : (
        <section aria-labelledby={labeledBy} className="min-h-0 flex-1 overflow-auto px-2 py-2 sm:px-5">
          {isBranch(content) ? <Children value={content} /> : <ul className="py-0.5"><Leaf name={null} value={content} /></ul>}
        </section>
      )}
    </div>
  );
}

/**
 * One of the two buttons that switch between the outline and the JSON.
 *
 * @param props - the current mode, the button's mode, what selecting it does, and its label
 * @returns the button
 */
function ModeButton({
  current,
  mode,
  onSelect,
  children,
}: {
  current: DataMode;
  mode: DataMode;
  onSelect: (mode: DataMode) => void;
  children: ReactNode;
}): ReactElement {
  const selected = current === mode;
  return (
    <StripButton
      aria-pressed={selected}
      onClick={() => onSelect(mode)}
      className={cn("h-7 px-2.5 text-caption", selected ? "bg-glass-selected" : "text-text-secondary hover:text-foreground")}
    >
      {children}
    </StripButton>
  );
}

/** An object or array of JSON. */
type Branch = Readonly<Record<string, unknown>> | readonly unknown[];

/**
 * Tells whether a value has children: an object or an array.
 *
 * @param value - the value
 * @returns `true` for an object or an array
 */
function isBranch(value: unknown): value is Branch {
  return typeof value === "object" && value !== null;
}

/**
 * Lists the children of an object or an array, as name and value pairs.
 *
 * @param value - the object or array
 * @returns the pairs; an array's names are its indices
 */
function entriesOf(value: Branch): readonly (readonly [string, unknown])[] {
  return Array.isArray(value) ? value.map((child, index) => [String(index), child] as const) : Object.entries(value);
}

/**
 * Describes the shape of a value in a few words: how many fields or items it has, or its kind.
 *
 * @param value - the value
 * @param t - the shell's translate function
 * @returns the description
 */
function shapeOf(value: unknown, t: TFunction): string {
  if (Array.isArray(value)) {
    return t("dataView.items", { count: value.length });
  }
  if (isBranch(value)) {
    return t("dataView.fields", { count: Object.keys(value).length });
  }
  return t("dataView.single");
}

/**
 * Finds the text that names an element of an array, from its first property in {@link LABEL_PROPERTIES} that holds
 * a non-empty string.
 *
 * @param value - the element
 * @returns the text, or `null` when it has none
 */
function labelOf(value: unknown): string | null {
  if (!isBranch(value) || Array.isArray(value)) {
    return null;
  }
  const record = value as Readonly<Record<string, unknown>>;
  for (const property of LABEL_PROPERTIES) {
    const candidate = record[property];
    if (typeof candidate === "string" && candidate.trim() !== "") {
      return candidate;
    }
  }
  return null;
}

/**
 * The children of an object or array as a list, a page at a time.
 *
 * @param props - the object or array
 * @returns the list
 */
function Children({ value }: { value: Branch }): ReactElement {
  const { t } = useTranslation();
  const [shown, setShown] = useState(DATA_PAGE_SIZE);
  const entries = entriesOf(value);
  const inArray = Array.isArray(value);
  const rest = entries.length - shown;
  return (
    <ul className="py-0.5">
      {entries.slice(0, shown).map(([name, child]) =>
        isBranch(child) ? (
          <Node key={name} name={name} value={child} label={inArray ? labelOf(child) : null} index={inArray} />
        ) : (
          <Leaf key={name} name={name} value={child} index={inArray} />
        ),
      )}
      {rest > 0 ? (
        <li className="py-1 pl-[1.375rem]">
          <StripButton onClick={() => setShown((current) => current + DATA_PAGE_SIZE)} className="text-ui">
            {t("dataView.more", { count: Math.min(rest, DATA_PAGE_SIZE), total: rest })}
          </StripButton>
        </li>
      ) : null}
    </ul>
  );
}

/**
 * Writes the name of a field the way a person reads it: the words of a camel case, snake case or kebab case name
 * apart, the first one capitalized.
 *
 * @remarks
 * Only names that are written as names change. A key that holds a dot, a slash, a space, a digit at the start or a
 * letter outside plain ASCII, or that is already capitalized, is data or already readable and stays as it is.
 *
 * @example
 * ```ts
 * humanize("maxLength"); // "Max length"
 * humanize("menu.start"); // "menu.start"
 * ```
 *
 * @param key - the key as stored
 * @returns the readable name
 */
export function humanize(key: string): string {
  if (!/^[a-z][a-zA-Z0-9]*(?:[_-][a-zA-Z0-9]+)*$/.test(key)) {
    return key;
  }
  const words = key
    .replace(/([a-z0-9])([A-Z])/g, "$1 $2")
    .replace(/[_-]+/g, " ")
    .toLowerCase();
  return words.charAt(0).toUpperCase() + words.slice(1);
}

/**
 * The name of a child: a property's readable name, with its exact key as the tooltip, or an array element's number.
 *
 * @param props - the key and whether it is an array index
 * @returns the name
 */
function Name({ name, index }: { name: string; index: boolean }): ReactElement {
  const { t } = useTranslation();
  if (index) {
    return <span className="figures shrink-0 text-text-secondary">{t("dataView.item", { number: Number(name) + 1 })}</span>;
  }
  const readable = humanize(name);
  return (
    <span className="shrink-0 font-medium text-foreground" title={readable === name ? undefined : name}>
      {readable}
    </span>
  );
}

/**
 * An object or array inside the data, as a disclosure whose children render once it is opened.
 *
 * @param props - its name, the value, the text that names it, and whether the name is an index
 * @returns the list item
 */
function Node({ name, value, label, index }: { name: string; value: Branch; label: string | null; index: boolean }): ReactElement {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false);
  const count = Array.isArray(value) ? value.length : Object.keys(value).length;
  return (
    <li>
      <details open={open} onToggle={(event) => setOpen(event.currentTarget.open)}>
        <summary
          className={
            "flex min-h-8 cursor-pointer list-none items-baseline gap-2 rounded-[6px] py-1 pr-2 pl-1 text-ui outline-none "
            + "select-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring [&::-webkit-details-marker]:hidden"
          }
        >
          <ChevronRight
            aria-hidden
            className={cn(
              "size-3.5 shrink-0 translate-y-[0.15em] self-start text-muted-foreground transition-transform motion-reduce:transition-none",
              open && "rotate-90",
            )}
          />
          <Name name={name} index={index} />
          {label === null ? null : <span className="min-w-0 truncate text-foreground">{label}</span>}
          <span className="shrink-0 text-caption text-text-secondary">
            {count === 0
              ? t(Array.isArray(value) ? "dataView.noItems" : "dataView.noFields")
              : t(Array.isArray(value) ? "dataView.items" : "dataView.fields", { count })}
          </span>
        </summary>
        {open && count > 0 ? (
          <div className="ml-[0.8125rem] border-l border-border/70 pl-2">
            <Children value={value} />
          </div>
        ) : null}
      </details>
    </li>
  );
}

/**
 * A single value inside the data: a text, a number, a truth value or nothing.
 *
 * @remarks
 * Texts keep their line breaks and wrap anywhere, so a long id or path never widens the pane. Truth values read "Yes"
 * and "No" and nothing reads "Empty"; numbers are set in the accent's text color and the rest in plain ink, so the
 * kinds tell apart without a legend.
 *
 * @param props - its name (`null` for a document that is a single value), the value, and whether the name is an index
 * @returns the list item
 */
function Leaf({ name, value, index = false }: { name: string | null; value: unknown; index?: boolean }): ReactElement {
  const { t } = useTranslation();
  return (
    <li className="flex min-h-8 items-baseline gap-2 rounded-[6px] py-1 pr-2 pl-[1.625rem] text-ui hover:bg-glass-hover">
      {name === null ? null : <Name name={name} index={index} />}
      <span className={cn("min-w-0 [overflow-wrap:anywhere] whitespace-pre-wrap", valueTone(value))}>{formatValue(value, t)}</span>
    </li>
  );
}

/**
 * Returns the classes that color a value by its kind.
 *
 * @param value - the value
 * @returns the classes
 */
function valueTone(value: unknown): string {
  if (typeof value === "string") {
    return value === "" ? "text-text-secondary" : "text-foreground";
  }
  if (typeof value === "number") {
    return "figures text-accent-text";
  }
  return value === null || value === undefined ? "text-text-secondary" : "text-foreground";
}

/**
 * Writes a single value as a person reads it: a text as it is, a number as a number, a truth value as "Yes" or "No",
 * nothing as "Empty".
 *
 * @param value - the value
 * @param t - the translate function
 * @returns the text
 */
function formatValue(value: unknown, t: TFunction): string {
  if (typeof value === "string") {
    return value === "" ? t("dataView.emptyText") : value;
  }
  if (typeof value === "boolean") {
    return value ? t("dataView.yes") : t("dataView.no");
  }
  if (value === null || value === undefined) {
    return t("dataView.empty");
  }
  return String(value);
}
