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
 * The parts every place that reads a folder template shares: reading a file and reading it again after a fix, its
 * problems with line and column, and a template's folders as a small tree.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import { Folder, OctagonX } from "lucide-react";
import type { TFunction } from "i18next";
import { useCallback, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { TemplateFolder, TemplateProblem } from "@/api/folderTemplates";
import { pickLocalized } from "@/api/types";

/** The largest file the server reads as a template, in bytes. */
export const MAX_TEMPLATE_BYTES = 65_536;

/** A file handle of the File System Access API, where the browser has it. */
interface FileHandle {
  /** Reads the file as it is on disk now. */
  getFile(): Promise<File>;
}

/** The picker of the File System Access API. */
type OpenFilePicker = (options: { types: { description: string; accept: Record<string, string[]> }[]; multiple: boolean }) => Promise<FileHandle[]>;

/**
 * A template file as read: its name and its text.
 */
export interface ReadFile {
  /** The file's name. */
  readonly name: string;
  /** Its text. */
  readonly text: string;
}

/**
 * A template file the person chose, which can be read again after they fixed it in their editor.
 */
export interface TemplateFile {
  /** The file's name, or `null` before one is chosen. */
  readonly name: string | null;
  /** Opens the file chooser and reads the chosen file; resolves with the file, or `null` if nothing was chosen. */
  readonly choose: () => Promise<ReadFile | null>;
  /** Reads the same file again as it is on disk now; resolves with the file, or `null` if nothing was read. */
  readonly readAgain: () => Promise<ReadFile | null>;
  /** Forgets the file. */
  readonly clear: () => void;
  /** The hidden file input to render once, for browsers without the File System Access API. */
  readonly input: ReactElement;
}

/**
 * Reads a template file, and the same file again once the person fixed it.
 *
 * @remarks
 * Where the browser has the File System Access API, the chooser hands out a handle, and reading again reads the file
 * as it is on disk now. Elsewhere the chosen file is read again where the browser allows it; a browser that refuses
 * to read a file changed after it was chosen opens the chooser again, on the same folder.
 *
 * @returns the file and how to read it
 */
export function useTemplateFile(): TemplateFile {
  const [name, setName] = useState<string | null>(null);
  const handle = useRef<FileHandle | null>(null);
  const file = useRef<File | null>(null);
  const inputRef = useRef<HTMLInputElement>(null);
  const pending = useRef<((read: ReadFile | null) => void) | null>(null);

  const read = useCallback(async (chosen: File): Promise<ReadFile> => {
    const text = await chosen.text();
    file.current = chosen;
    setName(chosen.name);
    return { name: chosen.name, text };
  }, []);

  const choose = useCallback(async (): Promise<ReadFile | null> => {
    const picker = (window as unknown as { showOpenFilePicker?: OpenFilePicker }).showOpenFilePicker;
    if (picker !== undefined) {
      try {
        const [picked] = await picker({ types: [{ description: "YAML", accept: { "application/yaml": [".yaml", ".yml"] } }], multiple: false });
        if (picked === undefined) {
          return null;
        }
        handle.current = picked;
        return await read(await picked.getFile());
      } catch {
        // A closed chooser, or one the page may not open, reads nothing.
        return null;
      }
    }
    handle.current = null;
    return new Promise((resolve) => {
      pending.current = resolve;
      inputRef.current?.click();
    });
  }, [read]);

  const readAgain = useCallback(async (): Promise<ReadFile | null> => {
    if (handle.current !== null) {
      try {
        return await read(await handle.current.getFile());
      } catch {
        return choose();
      }
    }
    if (file.current !== null) {
      try {
        return await read(file.current);
      } catch {
        // The browser keeps the file as it was chosen and refuses it once changed: choose it again.
      }
    }
    return choose();
  }, [choose, read]);

  const clear = useCallback((): void => {
    handle.current = null;
    file.current = null;
    setName(null);
  }, []);

  const input = (
    <input
      ref={inputRef}
      type="file"
      accept=".yaml,.yml,application/yaml,text/yaml"
      className="hidden"
      tabIndex={-1}
      aria-hidden
      onChange={(event) => {
        const chosen = event.target.files?.[0];
        event.target.value = "";
        const resolve = pending.current;
        pending.current = null;
        if (chosen === undefined) {
          resolve?.(null);
          return;
        }
        read(chosen).then(
          (done) => resolve?.(done),
          () => resolve?.(null),
        );
      }}
    />
  );

  return { name, choose, readAgain, clear, input };
}

/**
 * Says one problem of a template in the reader's language.
 *
 * @param problem - the problem
 * @param t - the translation function
 * @returns the sentence; the server's English one for a kind the catalog does not know
 */
export function problemSentence(problem: TemplateProblem, t: TFunction): string {
  const args = problem.arguments;
  const kind = problem.kind;
  const options: Record<string, string> = { ...args, defaultValue: problem.message };
  if (kind === "wrong-type") {
    options.expected = t(`templates.type.${args.expected ?? ""}`, { defaultValue: args.expected ?? "" });
    options.found = t(`templates.type.${args.found ?? ""}`, { defaultValue: args.found ?? "" });
    const quote = args.expected === "text" && (args.found === "number" || args.found === "yes-no");
    return t(quote ? "templates.problem.wrong-type-quote" : "templates.problem.wrong-type", options);
  }
  if (kind === "unknown-field" && args.suggestion !== undefined) {
    return t("templates.problem.unknown-field-suggestion", options);
  }
  if ((kind === "name-taken" || kind === "path-too-long") && args.language !== undefined && args.language !== "") {
    return t(`templates.problem.${kind}-language`, options);
  }
  return t(`templates.problem.${kind}`, options);
}

/**
 * The problems of a template, each with its line and column, its sentence, and the line itself with a mark under the
 * column.
 *
 * @param props - the problems, the name of the file they are in, whether they were just found and are announced,
 *   and extra classes
 * @returns the list
 */
export function TemplateProblems({
  problems,
  file,
  live = false,
  className,
}: {
  readonly problems: readonly TemplateProblem[];
  readonly file?: string | null;
  readonly live?: boolean;
  readonly className?: string;
}): ReactElement {
  const { t } = useTranslation();
  return (
    <div role={live ? "alert" : undefined} className={cn("flex flex-col gap-2.5 rounded-[10px] border border-state-problem/45 bg-state-problem-wash px-3 py-2.5", className)}>
      <p className="flex items-center gap-2 text-ui font-medium text-state-problem-text">
        <OctagonX aria-hidden className="size-4 shrink-0" />
        {file === undefined || file === null ? t("templates.problems", { count: problems.length }) : t("templates.problemsIn", { count: problems.length, file })}
      </p>
      <ol className="flex flex-col gap-2.5">
        {problems.map((problem, index) => (
          <li key={`${problem.line}:${problem.column}:${index}`} className="flex min-w-0 flex-col gap-1">
            <span className="text-ui text-pretty text-foreground">
              <span className="figures me-2 text-caption font-medium text-text-secondary">{t("templates.at", { line: problem.line, column: problem.column })}</span>
              {problemSentence(problem, t)}
            </span>
            {problem.excerpt === "" ? null : <Excerpt text={problem.excerpt} column={problem.column} />}
          </li>
        ))}
      </ol>
    </div>
  );
}

/**
 * One line of a file with a mark under a column, as a compiler prints it.
 *
 * @param props - the line and the column, from 1
 * @returns the excerpt
 */
function Excerpt({ text, column }: { readonly text: string; readonly column: number }): ReactElement {
  const points = Array.from(text);
  const offset = Math.min(Math.max(column - 1, 0), points.length);
  return (
    <pre aria-hidden className="figures overflow-x-auto rounded-[6px] bg-background/60 px-2.5 py-1.5 text-caption leading-5 text-foreground">
      <code>
        {points.join("")}
        {"\n"}
        <span className="text-state-problem-text">{" ".repeat(offset)}^</span>
      </code>
    </pre>
  );
}

/**
 * A template's folders as a small tree, in the reader's language, as far as it fits.
 *
 * @param props - the folders, the language, and the most rows to show
 * @returns the tree
 */
export function TemplateTree({ folders, language, limit = 6 }: { readonly folders: readonly TemplateFolder[]; readonly language: string; readonly limit?: number }): ReactElement {
  const { t } = useTranslation();
  const rows: { name: string; depth: number }[] = [];
  let total = 0;
  const walk = (list: readonly TemplateFolder[], depth: number): void => {
    for (const folder of list) {
      total += 1;
      if (rows.length < limit) {
        rows.push({ name: pickLocalized(folder.name, language), depth });
      }
      walk(folder.folders, depth + 1);
    }
  };
  walk(folders, 0);
  return (
    <ul className="flex w-full flex-col gap-0.5 text-caption text-text-secondary">
      {rows.map((row, index) => (
        <li key={`${index}:${row.name}`} className="flex min-w-0 items-center gap-1.5" style={{ paddingInlineStart: `${row.depth * 0.875}rem` }}>
          <Folder aria-hidden className="size-3.5 shrink-0" />
          <span className="truncate">{row.name}</span>
        </li>
      ))}
      {total > rows.length ? <li className="ps-5 text-muted-foreground">{t("templates.more", { count: total - rows.length })}</li> : null}
    </ul>
  );
}
