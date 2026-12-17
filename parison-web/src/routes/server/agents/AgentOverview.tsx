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
 * Every agent on the server, at `/server/agents`: "which agents work here, for whom, and how much did they do?".
 *
 * @packageDocumentation
 */

import { Button, ConfirmDialog, ErrorMessage, Loading, type ConfirmDialogRequest } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Bot } from "lucide-react";
import { useState, type ReactElement } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { agentKeys, getAgentOverview, revokeAgentAsAdministrator, type AgentOverview } from "@/api/agents";
import { invalidate, useResource } from "@/data/resource";
import { activityLine } from "@/routes/account/agents/AgentRow";
import { dayOf } from "@/routes/account/agents/AgentKeys";
import { Empty, PlacePage, PlainList } from "@/routes/project/places/parts";

/**
 * Names whose an agent is.
 *
 * @param agent - the agent
 * @param t - translates
 * @returns "for Aiko", or that the account was deleted
 */
export function ownerOf(agent: AgentOverview, t: TFunction): string {
  return agent.person == null ? t("agents.admin.forDeleted") : t("agents.admin.forPerson", { person: agent.person.displayName });
}

/**
 * The administrators' overview of agents.
 *
 * @remarks
 * One row per agent, newest first, revoked and expired ones included and marked: its name and whose it is, the
 * program it signed in with and where that returns to, when it last worked and how much it did. An administrator
 * revokes an agent here; undoing its work stays its person's choice. More rows load on request.
 *
 * @returns the page
 */
export function AgentOverviewScreen(): ReactElement {
  const { t, i18n } = useTranslation();
  const first = useResource(agentKeys.overview, () => getAgentOverview());
  const [later, setLater] = useState<{ agents: AgentOverview[]; next: string | null } | null>(null);
  const [revoked, setRevoked] = useState<ReadonlyMap<string, string>>(new Map());
  const [loading, setLoading] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [question, setQuestion] = useState<{ request: ConfirmDialogRequest; agent: AgentOverview } | null>(null);
  const agents = first.data === undefined ? null
    : [...first.data.agents, ...(later?.agents ?? [])].map((agent) => ({ ...agent, revoked: agent.revoked ?? revoked.get(agent.id) ?? null }));
  const next = later === null ? (first.data?.next ?? null) : later.next;
  const more = (): void => {
    if (next === null) {
      return;
    }
    setLoading(true);
    setFailure(null);
    getAgentOverview(next).then((page) => setLater({ agents: [...(later?.agents ?? []), ...page.agents], next: page.next ?? null }), setFailure)
      .finally(() => setLoading(false));
  };
  const revoke = (agent: AgentOverview): void => {
    setFailure(null);
    revokeAgentAsAdministrator(agent.id).then((stopped) => {
      setRevoked((before) => new Map(before).set(agent.id, stopped.revoked ?? new Date().toISOString()));
      toastStore.show({ kind: "info", message: t("agents.admin.revoked", { name: agent.name }) });
    }, setFailure);
  };
  return (
    <PlacePage icon={Bot} title={t("agents.admin.place")} purpose={t("agents.admin.purpose")}
      action={<Link to="/server/settings" className="rounded-[3px] text-ui font-medium text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">{t("agents.admin.settingsLink")}</Link>}>
      {first.status === "error" ? <ErrorMessage error={first.error} onRetry={() => invalidate(agentKeys.overview)} /> : null}
      {failure === null ? null : <ErrorMessage error={failure} />}
      {first.status === "loading" ? <Loading /> : null}
      {agents !== null && agents.length === 0 ? <Empty title={t("agents.admin.empty")} hint={t("agents.admin.emptyHint")} /> : null}
      {agents === null || agents.length === 0 ? null : (
        <section aria-label={t("agents.admin.list")} className="flex flex-col gap-3">
          <PlainList>
            {agents.map((agent) => (
              <li key={agent.id} className="flex flex-wrap items-center gap-x-3 gap-y-1.5 py-2.5">
                <div className="flex min-w-0 flex-1 basis-72 flex-col gap-0.5">
                  <span className="flex min-w-0 flex-wrap items-baseline gap-x-2">
                    <span className="truncate text-ui font-medium">{agent.name}</span>
                    <span className="text-caption text-text-secondary">{ownerOf(agent, t)}</span>
                  </span>
                  <span className="text-caption text-pretty text-text-secondary">
                    {agent.client.redirectHost === ""
                      ? t("agents.row.clientNoHost", { client: agent.client.name })
                      : t("agents.row.client", { client: agent.client.name, host: agent.client.redirectHost })}
                  </span>
                  <span className="figures text-caption text-text-secondary">
                    {agent.revoked == null ? activityLine(agent, t, i18n.language)
                      : `${t("agents.row.ended", { when: dayOf(agent.revoked, i18n.language) })} · ${activityLine(agent, t, i18n.language)}`}
                  </span>
                </div>
                {agent.revoked == null ? (
                  <Button variant="destructive-inline" size="sm" aria-label={t("agents.revoke.named", { name: agent.name })}
                    onClick={() => setQuestion({ agent, request: {
                      title: t("agents.admin.revokeTitle", { name: agent.name, person: agent.person?.displayName ?? t("agents.admin.deletedAccount") }),
                      consequence: t("agents.admin.revokeText", { person: agent.person?.displayName ?? t("agents.admin.deletedAccount") }),
                      confirmLabel: t("agents.revoke.confirm"),
                      destructive: true,
                    } })}>
                    {t("agents.revoke.button")}
                  </Button>
                ) : null}
              </li>
            ))}
          </PlainList>
          {next === null ? null : (
            <Button variant="secondary" className="self-start" aria-busy={loading} disabled={loading} onClick={more}>{t("agents.admin.more")}</Button>
          )}
        </section>
      )}
      <ConfirmDialog request={question?.request ?? null} onResolve={(confirmed) => {
        const asked = question;
        setQuestion(null);
        if (confirmed && asked !== null) {
          revoke(asked.agent);
        }
      }} />
    </PlacePage>
  );
}
