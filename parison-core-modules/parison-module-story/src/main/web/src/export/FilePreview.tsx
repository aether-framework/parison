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
 * The preview of a file of the story.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import { useMemo } from "react";
import type { ReactElement } from "react";

import { readBeginning } from "./markdown.ts";
import type { Block, Line } from "./markdown.ts";
import { exportMessages } from "./messages.ts";
import type { FileLanguage } from "./requests.ts";

/** How many characters of a file the preview shows at most; a longer one would make the page slow. */
export const PREVIEW_LIMIT = 60_000;

/** The headings of a file, one level below the title of the page. */
const HEADINGS = { 1: "h2", 2: "h3", 3: "h4" } as const;

/** How the headings look. */
const HEADING_LOOKS = { 1: "text-title", 2: "text-title border-t border-border mt-4 pt-5", 3: "text-heading -mb-2 pt-2" } as const;

/** The properties of {@link FilePreview}. */
export interface FilePreviewProps {
  /** The name of the file. */
  readonly name: string;
  /** Its text. */
  readonly text: string;
  /** The language of its fixed words. */
  readonly language: FileLanguage;
}

/**
 * Shows how a file reads, as plain text in headings, lists and tables. Nothing in the file is run or followed.
 *
 * @param props - the properties
 * @returns the preview
 */
export function FilePreview({ name, text, language }: FilePreviewProps): ReactElement {
  const t = exportMessages.useT();
  const { blocks, more } = useMemo(() => readBeginning(text, PREVIEW_LIMIT), [text]);
  return (
    <article aria-label={t("export.preview", { name })} className="flex max-w-[68ch] flex-col gap-3 text-reading text-foreground">
      <div lang={language} className="flex flex-col gap-3">
        {blocks.map((block, index) => <BlockView key={index} block={block} />)}
      </div>
      {more ? <p className="text-ui border-t border-border pt-4 text-text-secondary">{t("export.more", { name })}</p> : null}
    </article>
  );
}

/**
 * Shows a part of the file.
 *
 * @param props - the part
 * @returns the part
 */
function BlockView({ block }: { readonly block: Block }): ReactElement {
  if (block.kind === "heading") {
    const Heading = HEADINGS[block.level];
    return <Heading dir="auto" className={cn("text-balance wrap-anywhere", HEADING_LOOKS[block.level])}><Pieces line={block.line} /></Heading>;
  }
  if (block.kind === "list") {
    return (
      <ul className="flex list-disc flex-col gap-1 ps-5">
        {block.items.map((item, index) => <li key={index} dir="auto" className="wrap-anywhere"><Pieces line={item} /></li>)}
      </ul>
    );
  }
  if (block.kind === "table") {
    return (
      <div className="overflow-x-auto">
        <table className="text-ui w-full border-collapse text-start">
          <thead>
            <tr>{block.head.map((cell, index) => <th key={index} scope="col" className="border-b border-border py-1.5 pe-4 text-start font-semibold"><Pieces line={cell} /></th>)}</tr>
          </thead>
          <tbody>
            {block.rows.map((row, index) => (
              <tr key={index}>{row.map((cell, column) => <td key={column} dir="auto" className="min-w-20 border-b border-border/60 py-1.5 pe-4 text-start align-top wrap-anywhere"><Pieces line={cell} /></td>)}</tr>
            ))}
          </tbody>
        </table>
      </div>
    );
  }
  return (
    <p dir="auto" className="text-pretty wrap-anywhere">
      {block.lines.map((line, index) => <span key={index}>{index === 0 ? null : <br />}<Pieces line={line} /></span>)}
    </p>
  );
}

/**
 * Shows a line.
 *
 * @param props - the line
 * @returns its runs of text
 */
function Pieces({ line }: { readonly line: Line }): ReactElement {
  return (
    <>
      {line.map((piece, index) => {
        if (piece.kind === "strong") return <strong key={index} className="font-semibold">{piece.text}</strong>;
        if (piece.kind === "remark") return <span key={index} className="text-text-secondary">{piece.text}</span>;
        return <span key={index}>{piece.text}</span>;
      })}
    </>
  );
}
