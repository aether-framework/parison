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
 * Recovery codes shown once, with ways to keep them: copy them all, or save them as a text file.
 *
 * @packageDocumentation
 */

import { Button, cn } from "@parison/ui";
import { Check, Copy, Download } from "lucide-react";
import { useId, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

/**
 * Writes the text file of recovery codes: a line that says what they are for, then one code per line.
 *
 * @param codes - the codes
 * @param username - whose codes they are
 * @param server - the address of the server, such as `parison.example.com`
 * @param heading - the translated first line
 * @returns the file's text, with a line break after every line
 */
export function recoveryCodesFile(codes: readonly string[], username: string, server: string, heading: string): string {
  return [`${heading} (${username} @ ${server})`, "", ...codes, ""].join("\n");
}

/**
 * The properties of {@link RecoveryCodes}.
 */
export interface RecoveryCodesProps {
  /** The codes, as the server made them. */
  readonly codes: readonly string[];
  /** The login name of the person they belong to, for the saved file. */
  readonly username: string;
  /** Extra classes for the block. */
  readonly className?: string;
}

/**
 * The recovery codes in two columns of the key skeleton, with a sentence on how they work and buttons that copy
 * them or save them as `parison-recovery-codes.txt`.
 *
 * @remarks
 * Copying falls back to selecting the codes where the browser refuses the clipboard, so the person copies them with
 * the keyboard; a screen reader hears when they were copied or saved.
 *
 * @param props - the codes and whose they are
 * @returns the block
 */
export function RecoveryCodes({ codes, username, className }: RecoveryCodesProps): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const [done, setDone] = useState<"copied" | "saved" | null>(null);
  const text = codes.join("\n");
  const copy = (): void => {
    const select = (): void => {
      const node = document.getElementById(id);
      const selection = window.getSelection();
      if (node !== null && selection !== null) {
        selection.selectAllChildren(node);
      }
    };
    if (navigator.clipboard === undefined) {
      select();
      return;
    }
    navigator.clipboard.writeText(text).then(() => setDone("copied"), select);
  };
  const save = (): void => {
    const file = new Blob([recoveryCodesFile(codes, username, window.location.host, t("factors.codesFileHeading"))], { type: "text/plain;charset=utf-8" });
    const url = URL.createObjectURL(file);
    const link = document.createElement("a");
    link.href = url;
    link.download = "parison-recovery-codes.txt";
    document.body.append(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
    setDone("saved");
  };
  return (
    <div className={cn("flex flex-col gap-3", className)}>
      <p className="text-ui text-pretty text-text-secondary">{t("factors.codesIntro", { count: codes.length })}</p>
      <ol id={id} aria-label={t("factors.codesLabel")}
        className="grid grid-cols-2 gap-x-6 gap-y-1.5 rounded-[10px] border border-foreground/15 bg-background/45 px-4 py-3 font-mono text-ui select-all">
        {codes.map((code) => <li key={code} className="figures tracking-[0.04em]">{code}</li>)}
      </ol>
      <div className="flex flex-wrap gap-2">
        <Button type="button" variant="secondary" size="sm" onClick={copy}>
          {done === "copied" ? <Check aria-hidden className="size-3.5" /> : <Copy aria-hidden className="size-3.5" />}
          {done === "copied" ? t("factors.codesCopied") : t("factors.codesCopy")}
        </Button>
        <Button type="button" variant="secondary" size="sm" onClick={save}>
          {done === "saved" ? <Check aria-hidden className="size-3.5" /> : <Download aria-hidden className="size-3.5" />}
          {done === "saved" ? t("factors.codesSaved") : t("factors.codesSave")}
        </Button>
      </div>
      <p aria-live="polite" className="sr-only">
        {done === "copied" ? t("factors.codesCopied") : done === "saved" ? t("factors.codesSaved") : ""}
      </p>
    </div>
  );
}
