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
 * One of the person's agents: who it is to others, what it did lately, and, opened, everything the person can
 * change about it.
 *
 * @packageDocumentation
 */

import { Button, ErrorMessage, Input, relativeTime, Select } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Bot, ChevronDown, History, RotateCcw } from "lucide-react";
import { useEffect, useId, useState, type FormEvent, type ReactElement } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";

import { agentKeys, changeAgent, type Agent, type AgentChange, type AgentMode, type ConnectionGrant } from "@/api/agents";
import type { ModuleInfo, Project } from "@/api/types";
import { invalidate } from "@/data/resource";
import { AgentKeys, dayOf } from "@/routes/account/agents/AgentKeys";
import { GrantEditor } from "@/routes/account/agents/GrantEditor";
import { emptyProjects, sameGrant } from "@/routes/account/agents/grant";
import { appearance, Field, ModeChoice, TickRow } from "@/routes/account/agents/parts";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";

/** The languages an expiry notice can be written in. */
const NOTICE_LANGUAGES = ["en", "de", "ja"] as const;

/**
 * The properties of {@link AgentRow}.
 */
export interface AgentRowProps {
  /** The agent. */
  readonly agent: Agent;
  /** The name of the agent's person, the signed-in person. */
  readonly person: string;
  /** Whether its settings are open. */
  readonly open: boolean;
  /** Opens or closes its settings. */
  readonly onToggle: () => void;
  /** Asks to undo its work. */
  readonly onUndo: () => void;
  /** Asks to revoke it. */
  readonly onRevoke: () => void;
  /** Told the name typed in the settings, empty while it is the stored one, so it can be given back when the agent stops. */
  readonly onTypedName?: (name: string) => void;
  /** The person's projects, for the grant. */
  readonly projects: readonly Project[];
  /** Every module of the server, for the names of content areas. */
  readonly modules: readonly ModuleInfo[];
  /** Whether connection keys work on this server. */
  readonly keysAllowed: boolean;
}

/**
 * Says what an agent did lately: when it last worked, how many changes it stored and how many calls it made.
 *
 * @param agent - the agent
 * @param t - translates
 * @param language - the interface language
 * @returns the line
 */
export function activityLine(agent: Pick<Agent, "lastUsed" | "changes" | "calls">, t: TFunction, language: string): string {
  if (agent.lastUsed == null) {
    return t("agents.row.neverWorked");
  }
  return [
    t("agents.row.lastWorked", { when: relativeTime(agent.lastUsed, language) }),
    t("agents.row.changes", { count: agent.changes }),
    t("agents.row.calls", { count: agent.calls }),
  ].join(" · ");
}

/**
 * One agent of the person.
 *
 * @remarks
 * Closed, the row answers "who is it to others and what did it do lately": its name, how it appears, the program it
 * signed in with and the host it returns to, and its last work. An agent that ends soon for lack of use says so in
 * the outdated color with the day. Opened, the row holds its settings and keys. Undo and revoke are always at hand.
 *
 * @param props - the agent, its person, whether it is open and the actions
 * @returns the row
 */
export function AgentRow({ agent, person, open, onToggle, onUndo, onRevoke, onTypedName, projects, modules, keysAllowed }: AgentRowProps): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  return (
    <li className="flex flex-col gap-3 py-3">
      <div className="flex flex-wrap items-start gap-x-3 gap-y-2">
        <span aria-hidden className="mt-0.5 inline-flex size-8 shrink-0 items-center justify-center rounded-full bg-foreground/[0.07] text-text-secondary">
          <Bot className="size-4" />
        </span>
        <div className="flex min-w-0 flex-1 basis-64 flex-col gap-0.5">
          <h3 className="truncate text-ui font-semibold">{agent.name}</h3>
          <p className="text-caption text-pretty text-text-secondary">{appearance(t, agent.name, person, agent.ownParticipant)}</p>
          <p className="text-caption text-pretty text-text-secondary">
            {agent.client.redirectHost === ""
              ? t("agents.row.clientNoHost", { client: agent.client.name })
              : t("agents.row.client", { client: agent.client.name, host: agent.client.redirectHost })}
          </p>
          <p className="figures text-caption text-text-secondary">{activityLine(agent, t, i18n.language)}</p>
          {agent.expiryNoticed && agent.expiresAt != null ? (
            <p className="mt-0.5 flex items-start gap-1.5 text-caption text-pretty text-state-outdated-text">
              <History aria-hidden className="mt-px size-3.5 shrink-0" />
              {t("agents.row.expires", { date: dayOf(agent.expiresAt, i18n.language) })}
            </p>
          ) : null}
        </div>
        <div className="flex shrink-0 flex-wrap items-center gap-1">
          {agent.changes > 0 ? (
            <Button variant="tertiary" size="sm" onClick={onUndo}>
              <RotateCcw aria-hidden className="size-4" />
              {t("agents.undo.open")}
            </Button>
          ) : null}
          <Button variant="tertiary" size="sm" aria-expanded={open} aria-controls={`${id}-detail`}
            aria-label={t("agents.row.openNamed", { name: agent.name })} onClick={onToggle}>
            {t(open ? "agents.row.close" : "agents.row.open")}
            <ChevronDown aria-hidden className={`size-4 transition-transform motion-reduce:transition-none ${open ? "rotate-180" : ""}`} />
          </Button>
          <Button variant="destructive-inline" size="sm" aria-label={t("agents.revoke.named", { name: agent.name })} onClick={onRevoke}>
            {t("agents.revoke.button")}
          </Button>
        </div>
      </div>
      {open ? (
        <div id={`${id}-detail`} className="flex flex-col gap-6 rounded-[10px] bg-foreground/[0.03] p-4">
          <AgentSettingsForm agent={agent} person={person} projects={projects} modules={modules} onTypedName={onTypedName} />
          <section aria-labelledby={`${id}-keys`} className="flex flex-col gap-2">
            <h4 id={`${id}-keys`} className="text-ui font-semibold">{t("agents.keys.title")}</h4>
            <p className="text-caption text-pretty text-text-secondary">{t("agents.keys.hint")}</p>
            <AgentKeys agentId={agent.id} allowed={keysAllowed} />
          </section>
        </div>
      ) : null}
    </li>
  );
}

/**
 * The settings of an agent: its name, how it appears, the language of its notices, how its changes land and where
 * it may work, saved together.
 *
 * @remarks
 * Only what changed is sent. A change of mode or grant asks the person to confirm who they are first, which the
 * server demands; the note above the save button says so before the person presses it.
 *
 * @param props - the agent, its person, the person's projects and the modules
 * @returns the form
 */
function AgentSettingsForm({ agent, person, projects, modules, onTypedName }: {
  agent: Agent;
  person: string;
  projects: readonly Project[];
  modules: readonly ModuleInfo[];
  onTypedName: ((name: string) => void) | undefined;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const [name, setName] = useState(agent.name);
  const [ownParticipant, setOwnParticipant] = useState(agent.ownParticipant);
  const [mode, setMode] = useState<AgentMode>(agent.mode);
  const [grant, setGrant] = useState<ConnectionGrant>(agent.grant);
  const [language, setLanguage] = useState(agent.noticeLanguage ?? "");
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const { guard, dialog } = useConfirmIdentity();
  const trimmed = name.trim();
  useEffect(() => onTypedName?.(trimmed === agent.name ? "" : trimmed), [trimmed, agent.name, onTypedName]);
  const nameOk = trimmed.length >= 1 && trimmed.length <= 128;
  const change: AgentChange & { language?: string } = {};
  if (trimmed !== agent.name) {
    change.name = trimmed;
  }
  if (ownParticipant !== agent.ownParticipant) {
    change.ownParticipant = ownParticipant;
  }
  if (mode !== agent.mode) {
    change.mode = mode;
  }
  if (!sameGrant(grant, agent.grant)) {
    change.grant = grant;
  }
  if (agent.noticeLanguage !== undefined && language !== agent.noticeLanguage) {
    change.language = language;
  }
  const dirty = Object.keys(change).length > 0;
  const empty = emptyProjects(grant);
  const save = (event: FormEvent): void => {
    event.preventDefault();
    if (!dirty || !nameOk) {
      return;
    }
    setRunning(true);
    setFailure(null);
    guard(() => changeAgent(agent.id, change)).then(() => {
      invalidate(agentKeys.agents);
      toastStore.show({ kind: "success", message: t("agents.detail.saved", { name: trimmed }) });
    }, (error: unknown) => setFailure(shownFailure(error))).finally(() => setRunning(false));
  };
  return (
    <>
    <form className="flex flex-col gap-6" onSubmit={save} noValidate>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field id={`${id}-name`} label={t("agents.detail.name")} hint={nameOk ? t("agents.detail.nameHint") : t("agents.detail.nameMissing")}>
          <Input id={`${id}-name`} className="h-9 text-ui" value={name} maxLength={128} autoComplete="off" aria-invalid={!nameOk}
            aria-describedby={`${id}-name-hint`} onChange={(event) => setName(event.target.value)} />
        </Field>
        {agent.noticeLanguage === undefined ? null : (
          <Field id={`${id}-language`} label={t("agents.detail.language")} hint={t("agents.detail.languageHint")}>
            <Select id={`${id}-language`} value={language} aria-describedby={`${id}-language-hint`} onValueChange={setLanguage}
              options={NOTICE_LANGUAGES.map((code) => ({ value: code, label: new Intl.DisplayNames([i18n.language], { type: "language" }).of(code) ?? code }))} />
          </Field>
        )}
      </div>
      <TickRow id={`${id}-own`} label={t("agents.detail.ownParticipant")}
        hint={t("agents.detail.ownHint", { name: trimmed === "" ? agent.name : trimmed, person })}
        checked={ownParticipant} onChange={setOwnParticipant} />
      <section aria-labelledby={`${id}-mode`} className="flex flex-col gap-2">
        <h4 id={`${id}-mode`} className="text-ui font-semibold">{t("agents.mode.title")}</h4>
        <ModeChoice value={mode} onChange={setMode} />
      </section>
      <section aria-labelledby={`${id}-grant`} className="flex flex-col gap-2">
        <h4 id={`${id}-grant`} className="text-ui font-semibold">{t("agents.grant.title")}</h4>
        <GrantEditor grant={grant} onChange={setGrant} projects={projects} modules={modules} mode={mode} />
      </section>
      <div className="flex flex-col gap-2">
        {change.mode !== undefined || change.grant !== undefined
          ? <p className="text-caption text-pretty text-text-secondary">{t("agents.detail.confirmNote")}</p>
          : null}
        {failure === null ? null : <ErrorMessage error={failure} />}
        <div className="flex flex-wrap items-center gap-3">
          <Button type="submit" aria-busy={running} disabled={running || !dirty || !nameOk || empty.length > 0}>{t("agents.detail.save")}</Button>
          {dirty ? <span role="status" className="text-caption text-text-secondary">{t("agents.detail.unsaved")}</span> : null}
        </div>
      </div>
    </form>
    {/* Outside the form: a submit inside the portalled dialog must not bubble into this form's submit. */}
    {dialog}
    </>
  );
}
