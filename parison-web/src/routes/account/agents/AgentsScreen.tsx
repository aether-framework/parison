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
 * The person's agents, at `/account/agents`: "which AI assistants did I let in, what did they do, and how do I take
 * it back?".
 *
 * @packageDocumentation
 */

import { ErrorMessage, Loading } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Bot, ChevronDown, Info } from "lucide-react";
import { useCallback, useEffect, useId, useRef, useState, type ReactElement } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";

import { agentKeys, getAgents, getConnectInfo, type Agent, type Revoked } from "@/api/agents";
import { getModules, getProjects, keys } from "@/api/parison";
import { CopyField } from "@/components/CopyField";
import { invalidate, useResource } from "@/data/resource";
import { activityLine, AgentRow } from "@/routes/account/agents/AgentRow";
import { RevokeDialog } from "@/routes/account/agents/RevokeDialog";
import { UndoDialog } from "@/routes/account/agents/UndoDialog";
import { dayOf } from "@/routes/account/agents/AgentKeys";
import { AgentDataNote } from "@/legal/AgentDataNote";
import { Empty, PlacePage, PlainList, Section } from "@/routes/project/places/parts";
import { useUser } from "@/session/session";

/**
 * Writes the sentences that say what revoking did, for the toast after it.
 *
 * @param result - what revoking did
 * @param asked - which follow-ups the person ticked
 * @param t - translates
 * @returns the sentences, the revocation first
 */
export function revokedMessage(result: Revoked, asked: { undo: boolean; rejectSuggestions: boolean }, t: TFunction): string {
  const parts = [t("agents.revoke.done", { name: result.agent.name })];
  if (result.notRun.includes("undo")) {
    parts.push(t("agents.revoke.notRun.undo"));
  } else if (asked.undo) {
    parts.push(t("agents.revoke.undone", { undone: result.undone, left: result.leftAlone }));
  }
  if (result.notRun.includes("rejectSuggestions")) {
    parts.push(t("agents.revoke.notRun.rejectSuggestions"));
  } else if (asked.rejectSuggestions) {
    parts.push(t("agents.revoke.rejected", { count: result.rejectedSuggestions }));
  }
  return parts.join(" ");
}

/**
 * The page of the person's agents.
 *
 * @remarks
 * Three questions, in order: how do I connect one (the address, ready to copy, or why agents are off), which agents
 * work for me and what did they do (one row each, opened for its settings and keys), and which ones stopped
 * (revoked or expired, folded away). Revoking asks with two unticked follow-ups; undoing previews first. When an
 * agent whose settings are open stops elsewhere, the name typed there is given back in a message.
 *
 * @returns the page
 */
export function AgentsScreen(): ReactElement {
  const { t } = useTranslation();
  const user = useUser();
  const agents = useResource(agentKeys.agents, getAgents);
  const connect = useResource(agentKeys.connect, getConnectInfo);
  const projects = useResource(keys.projects, getProjects);
  const modules = useResource(keys.modules, getModules);
  const [open, setOpen] = useState<string | null>(null);
  const [revoking, setRevoking] = useState<Agent | null>(null);
  const [undoing, setUndoing] = useState<Agent | null>(null);
  const active = (agents.data ?? []).filter((agent) => agent.revoked == null);
  const stopped = (agents.data ?? []).filter((agent) => agent.revoked != null);
  const typedName = useRef("");
  const hearName = useCallback((name: string) => {
    typedName.current = name;
  }, []);
  const stoppedElsewhere = open !== null && agents.data !== undefined && !active.some((agent) => agent.id === open);
  const [stops, setStops] = useState(0);
  if (stoppedElsewhere) {
    setOpen(null);
    setStops((count) => count + 1);
  }
  useEffect(() => {
    if (stops > 0 && typedName.current !== "") {
      toastStore.show({ kind: "error", message: t("agents.detail.stopped", { name: typedName.current }) });
      typedName.current = "";
    }
  }, [stops, t]);
  return (
    <div className="flex min-h-0 flex-1 flex-col overflow-auto">
      <PlacePage icon={Bot} title={t("agents.place")} purpose={t("agents.purpose")}>
        <Section title={t("agents.connect.title")} hint={t("agents.connect.hint")}>
          {connect.status === "loading" ? <Loading /> : null}
          {connect.status === "error" ? <ErrorMessage error={connect.error} onRetry={() => invalidate(agentKeys.connect)} /> : null}
          {connect.data === undefined ? null : connect.data.enabled ? (
            <div className="flex flex-col gap-3">
              <CopyField label={t("agents.connect.address")} text={connect.data.address} copyLabel={t("agents.connect.copy")} copiedLabel={t("agents.connect.copied")} />
              <CopyField label={t("agents.connect.claudeCode")} text={`claude mcp add --transport http parison ${connect.data.address}`}
                copyLabel={t("agents.connect.copyCommand")} copiedLabel={t("agents.connect.copied")} />
              <AgentDataNote />
            </div>
          ) : (
            <p className="flex items-start gap-2 text-ui text-pretty text-text-secondary">
              <Info aria-hidden className="mt-0.5 size-4 shrink-0" />
              {t("agents.connect.off")}
            </p>
          )}
        </Section>
        <Section title={t("agents.list.title")} count={agents.data === undefined ? undefined : active.length}>
          {agents.status === "loading" ? <Loading /> : null}
          {agents.status === "error" ? <ErrorMessage error={agents.error} onRetry={() => invalidate(agentKeys.agents)} /> : null}
          {agents.data !== undefined && active.length === 0 ? <Empty title={t("agents.list.empty")} hint={t("agents.list.emptyHint")} /> : null}
          {active.length === 0 ? null : (
            <PlainList>
              {active.map((agent) => (
                <AgentRow key={agent.id} agent={agent} person={user.displayName} open={open === agent.id}
                  onToggle={() => setOpen((current) => (current === agent.id ? null : agent.id))}
                  onUndo={() => setUndoing(agent)} onRevoke={() => setRevoking(agent)} onTypedName={hearName}
                  projects={projects.data ?? []} modules={modules.data ?? []} keysAllowed={connect.data?.keysAllowed ?? true} />
              ))}
            </PlainList>
          )}
        </Section>
        {stopped.length === 0 ? null : <StoppedAgents agents={stopped} onUndo={setUndoing} />}
      </PlacePage>
      <RevokeDialog agent={revoking} onCancel={() => setRevoking(null)} onRevoked={(result, asked) => {
        setRevoking(null);
        setOpen(null);
        invalidate(agentKeys.agents);
        toastStore.show({ kind: "info", message: revokedMessage(result, asked, t) });
      }} />
      <UndoDialog agent={undoing} onClose={() => {
        setUndoing(null);
        invalidate(agentKeys.agents);
      }} />
    </div>
  );
}

/**
 * The agents that stopped, folded away: revoked or expired, each with when it stopped, and the undo of its work,
 * which stays the person's to run.
 *
 * @param props - the agents and what asking to undo one does
 * @returns the section
 */
function StoppedAgents({ agents, onUndo }: { agents: readonly Agent[]; onUndo: (agent: Agent) => void }): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const [open, setOpen] = useState(false);
  return (
    <section aria-labelledby={`${id}-title`} className="flex flex-col gap-3">
      <h2 id={`${id}-title`} className="text-heading">
        <button type="button" aria-expanded={open} aria-controls={`${id}-list`} onClick={() => setOpen((value) => !value)}
          className="flex items-center gap-2 rounded-[6px] outline-none focus-visible:ring-2 focus-visible:ring-ring">
          <ChevronDown aria-hidden className={`size-4 text-text-secondary transition-transform motion-reduce:transition-none ${open ? "" : "-rotate-90"}`} />
          {t("agents.list.revoked")}
          <span className="figures text-caption text-muted-foreground">{agents.length}</span>
        </button>
      </h2>
      {open ? (
        <ul id={`${id}-list`} className="flex flex-col divide-y divide-border/70 border-y border-border/70">
          {agents.map((agent) => (
            <li key={agent.id} className="flex flex-wrap items-center gap-x-3 gap-y-1 py-2.5">
              <div className="flex min-w-0 flex-1 basis-64 flex-col gap-0.5">
                <span className="truncate text-ui font-medium">{agent.name}</span>
                <span className="figures text-caption text-text-secondary">
                  {t("agents.row.ended", { when: dayOf(agent.revoked ?? agent.created, i18n.language) })} · {activityLine(agent, t, i18n.language)}
                </span>
              </div>
              {agent.changes > 0 ? (
                <button type="button" onClick={() => onUndo(agent)}
                  className="rounded-[6px] px-2 py-1 text-ui text-text-secondary outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring">
                  {t("agents.undo.open")}
                </button>
              ) : null}
            </li>
          ))}
        </ul>
      ) : null}
    </section>
  );
}
