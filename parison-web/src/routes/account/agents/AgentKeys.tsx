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
 * An agent's connection keys: for scripts and programs that cannot open a browser, each with the day it ends.
 *
 * @packageDocumentation
 */

import { Button, ConfirmDialog, ErrorMessage, Label, Loading, relativeTime, Select, type ConfirmDialogRequest } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { useId, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { getAgentKeys, issueAgentKey, revokeAgentKey, type AgentKey } from "@/api/agents";
import { CopyField } from "@/components/CopyField";
import { invalidate, useResource } from "@/data/resource";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";

/** The lifetimes a person picks from, in days; the server's default is 90. */
export const KEY_DAYS: readonly number[] = [7, 30, 90, 365];

/**
 * Writes a moment as a day in the interface language, such as "Mar 9, 2027".
 *
 * @param iso - the moment
 * @param language - the interface language
 * @returns the day
 */
export function dayOf(iso: string, language: string): string {
  return new Intl.DateTimeFormat(language, { dateStyle: "medium" }).format(new Date(iso));
}

/**
 * Returns the key of an agent's keys resource.
 *
 * @param agentId - the agent
 * @returns the key
 */
export function keysKey(agentId: string): string {
  return `/api/v1/agents/${agentId}/keys`;
}

/**
 * An agent's keys: the working ones first with the day each ends, a form to make one, and revoke.
 *
 * @remarks
 * A new key's secret shows once, ready to copy. Making a key asks the person to confirm who they are; revoking one
 * asks first and names the key by its first characters.
 *
 * @param props - the agent's id and whether keys work on this server
 * @returns the section's content
 */
export function AgentKeys({ agentId, allowed }: { agentId: string; allowed: boolean }): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const keys = useResource(keysKey(agentId), () => getAgentKeys(agentId));
  const [days, setDays] = useState("90");
  const [issued, setIssued] = useState<{ hint: string; secret: string } | null>(null);
  const [running, setRunning] = useState<string | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const [question, setQuestion] = useState<{ request: ConfirmDialogRequest; key: AgentKey } | null>(null);
  const { guard, dialog } = useConfirmIdentity();
  const [now] = useState(() => Date.now());
  const run = (what: string, action: () => Promise<unknown>): void => {
    setRunning(what);
    setFailure(null);
    action().catch((error: unknown) => setFailure(shownFailure(error))).finally(() => setRunning(null));
  };
  const create = (event: FormEvent): void => {
    event.preventDefault();
    run("issue", async () => {
      const made = await guard(() => issueAgentKey(agentId, Number(days)));
      setIssued({ hint: made.key.hint, secret: made.secret });
      invalidate(keysKey(agentId));
    });
  };
  const list = [...(keys.data ?? [])].sort((a, b) => Number(working(b, now)) - Number(working(a, now)) || b.created.localeCompare(a.created));
  return (
    <div className="flex flex-col gap-3">
      {allowed ? null : <p className="text-ui text-text-secondary">{t("agents.keys.off")}</p>}
      {issued === null ? null : (
        <div className="flex flex-col gap-2 rounded-[10px] bg-foreground/[0.04] p-3">
          <CopyField label={issued.hint} text={issued.secret} copyLabel={t("agents.keys.copy")} copiedLabel={t("agents.connect.copied")} />
          <p className="text-ui text-pretty text-text-secondary">{t("agents.keys.shownOnce")}</p>
        </div>
      )}
      {keys.status === "loading" ? <Loading /> : null}
      {keys.status === "error" ? <ErrorMessage error={keys.error} onRetry={() => invalidate(keysKey(agentId))} /> : null}
      {keys.data?.length === 0 ? <p className="text-ui text-text-secondary">{t("agents.keys.none")}</p> : null}
      {list.length === 0 ? null : (
        <ul className="flex flex-col divide-y divide-border/70 border-y border-border/70">
          {list.map((key) => {
            const live = working(key, now);
            return (
              <li key={key.id} className="flex flex-wrap items-center gap-x-3 gap-y-1 py-2">
                <code className="figures min-w-0 text-ui">{key.hint}…</code>
                <span className="min-w-0 flex-1 basis-48 text-caption text-text-secondary">
                  {key.revoked != null
                    ? t("agents.keys.revoked", { date: dayOf(key.revoked, i18n.language) })
                    : !live
                      ? t("agents.keys.ended", { date: dayOf(key.expires, i18n.language) })
                      : key.lastUsed == null
                        ? t("agents.keys.lineUnused", { date: dayOf(key.expires, i18n.language) })
                        : t("agents.keys.line", { date: dayOf(key.expires, i18n.language), used: relativeTime(key.lastUsed, i18n.language) })}
                </span>
                {live ? (
                  <Button variant="destructive-inline" size="sm" disabled={running !== null} aria-label={t("agents.keys.revokeNamed", { hint: key.hint })}
                    onClick={() => setQuestion({ key, request: {
                      title: t("agents.keys.revokeTitle", { hint: key.hint }),
                      consequence: t("agents.keys.revokeText"),
                      confirmLabel: t("agents.keys.revokeConfirm"),
                      destructive: true,
                    } })}>
                    {t("agents.keys.revoke")}
                  </Button>
                ) : null}
              </li>
            );
          })}
        </ul>
      )}
      {allowed ? (
        <form className="flex flex-wrap items-end gap-3" onSubmit={create} noValidate>
          <div className="flex w-44 flex-col gap-1.5">
            <Label htmlFor={`${id}-days`} className="text-ui font-medium">{t("agents.keys.days")}</Label>
            <Select id={`${id}-days`} value={days} onValueChange={setDays}
              options={KEY_DAYS.map((count) => ({ value: String(count), label: t("agents.keys.daysOption", { count }) }))} />
          </div>
          <Button type="submit" variant="secondary" aria-busy={running === "issue"} disabled={running !== null}>{t("agents.keys.create")}</Button>
        </form>
      ) : null}
      {failure === null ? null : <ErrorMessage error={failure} />}
      {dialog}
      <ConfirmDialog request={question?.request ?? null} onResolve={(confirmed) => {
        const asked = question;
        setQuestion(null);
        if (confirmed && asked !== null) {
          run("revoke", async () => {
            await revokeAgentKey(agentId, asked.key.id);
            invalidate(keysKey(agentId));
            toastStore.show({ kind: "info", message: t("agents.keys.revokedToast", { hint: asked.key.hint }) });
          });
        }
      }} />
    </div>
  );
}

/**
 * Tells whether a key still works.
 *
 * @param key - the key
 * @param now - the current time in milliseconds
 * @returns whether it is neither revoked nor past its end
 */
function working(key: AgentKey, now: number): boolean {
  return key.revoked == null && Date.parse(key.expires) > now;
}
