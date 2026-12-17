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
 * A conversation to read: who speaks, what the player can answer, and what follows from it.
 *
 * @packageDocumentation
 */

import { useDescribedContributions, useDocument, useEditorContext } from "@parison/module-sdk";
import { useCallback, useId, useMemo } from "react";
import type { ReactElement } from "react";

import type { NodeKindJson } from "../api.ts";
import { messages } from "../messages.ts";
import { DIALOG_DOCUMENT } from "./document.ts";
import { kindOf, Row } from "./Row.tsx";
import type { RowContext } from "./Row.tsx";
import { scriptOf } from "./script.ts";
import type { NodeRow } from "./script.ts";
import { useSpeakers } from "./useSpeakers.ts";
import "../module.css";

/**
 * Shows a dialog like a script, read only.
 *
 * @returns the view
 */
export function ScriptView(): ReactElement {
  const t = messages.useT();
  const { name } = useEditorContext().document;
  const { content } = useDocument(DIALOG_DOCUMENT);
  const speaker = useSpeakers(content.cast);
  const described = useDescribedContributions<NodeKindJson>("core.dialog/nodes@1");
  const kinds = useMemo(() => new Map(described.status === "ready" ? described.items.map((item) => [item.data.type, item.data] as const) : []), [described]);
  const script = useMemo(() => scriptOf(content.nodes, (node) => kindOf(node, kinds)?.outcomes?.map((outcome) => outcome.id) ?? []), [content.nodes, kinds]);
  const rows = useMemo(() => new Map([...script.rows, ...script.loose].filter((row) => row.type === "node").map((row: NodeRow) => [row.node.id, row] as const)), [script]);
  const prefix = useId();
  const go = useCallback(
    (id: string) => {
      const target = document.getElementById(`${prefix}${rows.get(id)?.key ?? ""}`);
      target?.scrollIntoView({ block: "center" });
      target?.focus({ preventScroll: true });
    },
    [prefix, rows],
  );
  const context: RowContext = {
    speaker,
    kinds,
    go,
    place: (id) => {
      const row = typeof id === "string" ? rows.get(id) : undefined;
      if (row === undefined) return null;
      if (typeof row.node.name === "string") return row.node.name;
      return row.node.kind === "line" || row.node.kind === "choice" ? t(`node.${row.node.kind}`, { number: row.number }) : t("node.place");
    },
  };
  return (
    <div className="flex h-full min-h-0 flex-col overflow-auto px-6 pt-6 pb-10">
      <header className="flex flex-col gap-1 pb-6">
        <h1 className="text-title truncate text-foreground">{name}</h1>
        <p className="text-ui max-w-prose text-text-secondary">{t("script.intro")}</p>
        <p className="text-ui max-w-prose text-text-secondary">{t("script.readOnly")}</p>
      </header>
      {content.nodes.length === 0 ? (
        <div className="flex max-w-prose flex-col gap-1">
          <h2 className="text-heading text-foreground">{t("script.empty")}</h2>
          <p className="text-ui text-text-secondary">{t("script.emptyHint")}</p>
        </div>
      ) : null}
      {script.rows.length === 0 ? null : (
        <ol aria-label={t("script.flow", { name })} className="flex flex-col gap-1">
          {script.rows.map((row) => (
            <Row key={row.key} id={`${prefix}${row.key}`} row={row} context={context} />
          ))}
        </ol>
      )}
      {script.loose.length === 0 ? null : (
        <section aria-labelledby={`${prefix}loose`} className="mt-10 flex flex-col gap-3">
          <div className="flex max-w-prose flex-col gap-1">
            <h2 id={`${prefix}loose`} className="text-heading text-foreground">
              {t("script.loose")}
            </h2>
            <p className="text-ui text-text-secondary">{t("script.looseHint")}</p>
          </div>
          <ol aria-labelledby={`${prefix}loose`} className="flex flex-col gap-1">
            {script.loose.map((row) => (
              <Row key={row.key} id={`${prefix}${row.key}`} row={row} context={context} />
            ))}
          </ol>
        </section>
      )}
    </div>
  );
}
