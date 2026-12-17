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
 * The agents part of the Server settings: whether agents and keys work, which clients the address serves, whether
 * programs may register themselves, where a sign-in may return and the limits per agent.
 *
 * @packageDocumentation
 */

import { Button, ConfirmDialog, ErrorMessage, IconButton, Input, Loading, type ConfirmDialogRequest } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Globe, Plus, TriangleAlert, X } from "lucide-react";
import { useEffect, useId, useRef, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import {
  agentKeys,
  changeAgentServerSettings,
  getAgentServerSettings,
  getAgentSwitches,
  setAgentSwitches,
  type AgentServerSettings,
  type AgentServerSettingsChange,
  type AgentSwitches,
} from "@/api/agents";
import { invalidate, setResource, useResource } from "@/data/resource";
import { Field, TickRow } from "@/routes/account/agents/parts";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";
import { Section } from "@/routes/project/places/parts";
import { reachabilityOf } from "@/routes/server/agents/reach";
import { useKeptForm } from "@/routes/server/signIn/keptForm";
import { SaveRow, useUnsaved } from "@/routes/server/signIn/unsaved";

/** The limits, each with its catalog key and the range the server takes. */
export const LIMITS = [
  { key: "callsPerMinute", label: "agents.settings.callsPerMinute", min: 1, max: 100_000 },
  { key: "writesPerHour", label: "agents.settings.writesPerHour", min: 1, max: 1_000_000 },
  { key: "resultCharacters", label: "agents.settings.resultCharacters", min: 10_000, max: 10_000_000 },
  { key: "keyLifetimeDays", label: "agents.settings.keyLifetime", min: 1, max: 365 },
  { key: "unusedExpiryDays", label: "agents.settings.unusedExpiry", min: 15, max: 3650 },
] as const;

/** The name of one limit. */
export type LimitKey = (typeof LIMITS)[number]["key"];

/**
 * Reads a typed limit.
 *
 * @param typed - the digits as typed
 * @param min - the least value
 * @param max - the greatest value
 * @returns the number, or `null` when the text is no whole number in the range
 */
export function limitValue(typed: string, min: number, max: number): number | null {
  const text = typed.trim();
  if (!/^\d+$/.test(text)) {
    return null;
  }
  const value = Number(text);
  return value >= min && value <= max ? value : null;
}

/**
 * The agents section of the Server settings.
 *
 * @remarks
 * Which clients the address serves depends on the server's public address, which the section above changes; a new
 * one reads the agent settings again, so the sentence follows it.
 *
 * @param props - the public address as stored, `null` when none is set
 * @returns the section
 */
export function AgentSettingsSection({ publicUrl = null }: { publicUrl?: string | null }): ReactElement {
  const { t } = useTranslation();
  const shownFor = useRef(publicUrl);
  useEffect(() => {
    if (shownFor.current !== publicUrl) {
      shownFor.current = publicUrl;
      invalidate(agentKeys.settings);
    }
  }, [publicUrl]);
  const switches = useResource(agentKeys.switches, getAgentSwitches);
  const settings = useResource(agentKeys.settings, getAgentServerSettings);
  return (
    <Section title={t("agents.settings.title")} hint={t("agents.settings.hint")}>
      {switches.status === "loading" || settings.status === "loading" ? <Loading /> : null}
      {switches.status === "error" ? <ErrorMessage error={switches.error} onRetry={() => invalidate(agentKeys.switches)} /> : null}
      {settings.status === "error" ? <ErrorMessage error={settings.error} onRetry={() => invalidate(agentKeys.settings)} /> : null}
      {switches.data === undefined ? null : <Switches switches={switches.data} />}
      {settings.data === undefined ? null : <Reachability settings={settings.data} />}
      {settings.data === undefined ? null : <SettingsForm settings={settings.data} />}
      <Link to="/server/agents" className="self-start rounded-[3px] text-ui font-medium text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
        {t("agents.admin.list")}
      </Link>
    </Section>
  );
}

/**
 * The two switches, each saved the moment it changes; switching agents off asks first, since every working agent
 * stops.
 *
 * @param props - the stored switches
 * @returns the switches
 */
function Switches({ switches }: { switches: AgentSwitches }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [question, setQuestion] = useState<ConfirmDialogRequest | null>(null);
  const { guard, dialog } = useConfirmIdentity();
  const set = (change: Partial<AgentSwitches>): void => {
    setRunning(true);
    setFailure(null);
    guard(() => setAgentSwitches(change)).then(() => {
      invalidate(agentKeys.switches);
      invalidate(agentKeys.connect);
    }, (error: unknown) => setFailure(shownFailure(error))).finally(() => setRunning(false));
  };
  return (
    <div className="flex flex-col gap-3">
      <TickRow id={`${id}-agents`} label={t("agents.settings.enabled")} hint={t("agents.settings.enabledHint")} checked={switches.agentsEnabled}
        disabled={running} onChange={(on) => (on ? set({ agentsEnabled: true }) : setQuestion({
          title: t("agents.settings.offTitle"),
          consequence: t("agents.settings.enabledHint"),
          confirmLabel: t("agents.settings.offConfirm"),
          destructive: true,
        }))} />
      <TickRow id={`${id}-keys`} label={t("agents.settings.keys")} hint={t("agents.settings.keysHint")} checked={switches.keysAllowed}
        disabled={running || !switches.agentsEnabled} onChange={(on) => set({ keysAllowed: on })} />
      {failure === null ? null : <ErrorMessage error={failure} />}
      {dialog}
      <ConfirmDialog request={question} onResolve={(confirmed) => {
        setQuestion(null);
        if (confirmed) {
          set({ agentsEnabled: false });
        }
      }} />
    </div>
  );
}

/**
 * Says which public address hosted clients such as claude.ai and ChatGPT reach the server at, as a fact about the
 * address set, and how to serve them when there is none or it is not HTTPS. The address the browser uses now is
 * never judged: behind a reverse proxy, the server itself often runs at `localhost`.
 *
 * @param props - the stored settings with the public address
 * @returns the note
 */
function Reachability({ settings }: { settings: AgentServerSettings }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const reach = reachabilityOf(settings.publicUrl);
  const sentences = [
    t("agents.settings.reach.hosted"),
    t(`agents.settings.reach.${reach.kind}`, { address: reach.address }),
    ...(reach.kind === "https" ? [] : [t("agents.settings.reach.how")]),
  ];
  return (
    <section aria-labelledby={`${id}-reach`} className="flex flex-col gap-1.5">
      <h3 id={`${id}-reach`} className="flex items-center gap-2 text-ui font-semibold">
        <Globe aria-hidden className="size-4 text-text-secondary" />
        {t("agents.settings.reach.title")}
      </h3>
      {sentences.map((sentence) => (
        <p key={sentence} className="max-w-[65ch] text-ui text-pretty text-text-secondary">{sentence}</p>
      ))}
    </section>
  );
}

/**
 * Self-registration, the redirect allowlist and the limits, saved together; nothing is stored while a value is
 * out of range. A field nobody touched follows the stored value; what is typed stays until it is saved or given up,
 * also when the settings are loaded again or the session expires.
 *
 * @param props - the stored settings
 * @returns the form
 */
function SettingsForm({ settings }: { settings: AgentServerSettings }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const { values: form, dirty, set, settle, discard } = useKeptForm("agent-settings", {
    registration: settings.selfRegistration,
    // Addresses are added to and taken from the stored list, so one somebody else adds meanwhile stays in it.
    entered: [] as readonly string[],
    removed: [] as readonly string[],
    added: "",
    callsPerMinute: String(settings.callsPerMinute),
    writesPerHour: String(settings.writesPerHour),
    resultCharacters: String(settings.resultCharacters),
    keyLifetimeDays: String(settings.keyLifetimeDays),
    unusedExpiryDays: String(settings.unusedExpiryDays),
  });
  const { registration, added } = form;
  const stored = settings.redirectAllowlist;
  const allowlist = [...stored.filter((entry) => !form.removed.includes(entry)), ...form.entered.filter((entry) => !stored.includes(entry))];
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const { guard, dialog } = useConfirmIdentity();
  const values = Object.fromEntries(LIMITS.map((limit) => [limit.key, limitValue(form[limit.key], limit.min, limit.max)])) as Record<LimitKey, number | null>;
  const invalid = LIMITS.some((limit) => values[limit.key] === null);
  const change: AgentServerSettingsChange = {};
  if (registration !== settings.selfRegistration) {
    change.selfRegistration = registration;
  }
  if (allowlist.join("\n") !== settings.redirectAllowlist.join("\n")) {
    change.redirectAllowlist = allowlist;
  }
  for (const limit of LIMITS) {
    const value = values[limit.key];
    if (value !== null && value !== settings[limit.key]) {
      change[limit.key] = value;
    }
  }
  useUnsaved(t("agents.settings.title"), dirty, discard);
  const add = (): void => {
    const entry = added.trim();
    const removed = form.removed.filter((one) => one !== entry);
    set(entry === "" || allowlist.includes(entry) ? { added: "" }
      : stored.includes(entry) ? { added: "", removed }
      : { added: "", removed, entered: [...form.entered, entry] });
  };
  const remove = (entry: string): void => set({
    entered: form.entered.filter((one) => one !== entry),
    removed: stored.includes(entry) ? [...form.removed, entry] : form.removed,
  });
  const save = (event: FormEvent): void => {
    event.preventDefault();
    if (invalid) {
      return;
    }
    const pending = added.trim();
    const sent = pending === "" || allowlist.includes(pending) ? change : { ...change, redirectAllowlist: [...allowlist, pending] };
    setRunning(true);
    setFailure(null);
    guard(() => changeAgentServerSettings(sent)).then((answer) => {
      setResource(agentKeys.settings, answer);
      settle(form);
      invalidate(agentKeys.settings);
      toastStore.show({ kind: "success", message: t("agents.settings.saved") });
    }, (error: unknown) => setFailure(shownFailure(error))).finally(() => setRunning(false));
  };
  return (
    <>
      <form className="flex flex-col gap-6" onSubmit={save} noValidate>
        <div className="flex flex-col gap-1.5">
          <TickRow id={`${id}-registration`} label={t("agents.settings.registration")} hint={t("agents.settings.registrationHint")}
            checked={registration} onChange={(on) => set({ registration: on })} />
          <p className="ps-[1.625rem] text-caption text-text-secondary">{t("agents.settings.registrationLimit", { count: settings.registrationsPerHour })}</p>
        </div>
        <fieldset className="flex flex-col gap-2" aria-describedby={`${id}-allowlist-hint`}>
          <legend className="text-ui font-medium">{t("agents.settings.allowlist")}</legend>
          <p id={`${id}-allowlist-hint`} className="max-w-[65ch] text-caption text-pretty text-text-secondary">{t("agents.settings.allowlistHint")}</p>
          <ul className="flex flex-col divide-y divide-border/70 border-y border-border/70">
            {allowlist.map((entry) => (
              <li key={entry} className="flex items-center gap-2 py-1.5">
                <code className="figures min-w-0 flex-1 truncate text-ui">{entry}</code>
                <IconButton label={t("agents.settings.removeAddress", { address: entry })} icon={<X className="size-4" />}
                  onClick={() => remove(entry)} />
              </li>
            ))}
          </ul>
          <div className="flex flex-wrap items-end gap-2">
            <div className="min-w-0 flex-1 basis-72">
              <Field id={`${id}-added`} label={t("agents.settings.newAddress")}>
                <Input id={`${id}-added`} type="url" className="h-9 font-mono text-ui" placeholder="https://studio.example.com/callback"
                  value={added} onChange={(event) => set({ added: event.target.value })}
                  onKeyDown={(event) => {
                    if (event.key === "Enter") {
                      event.preventDefault();
                      add();
                    }
                  }} />
              </Field>
            </div>
            <Button type="button" variant="secondary" disabled={added.trim() === ""} onClick={add}>
              <Plus aria-hidden className="size-4" />
              {t("agents.settings.addAddress")}
            </Button>
          </div>
        </fieldset>
        <fieldset className="flex flex-col gap-3">
          <legend className="mb-1 text-ui font-medium">{t("agents.settings.limits")}</legend>
          <div className="grid gap-4 sm:grid-cols-2">
            {LIMITS.map((limit) => {
              const bad = values[limit.key] === null;
              const hint = bad ? t("agents.settings.outOfRange", { min: limit.min.toLocaleString(), max: limit.max.toLocaleString() })
                : limit.key === "unusedExpiryDays" ? t("agents.settings.unusedExpiryHint") : undefined;
              return (
                <Field key={limit.key} id={`${id}-${limit.key}`} label={t(limit.label)} {...(hint === undefined ? {} : { hint })}>
                  <Input id={`${id}-${limit.key}`} inputMode="numeric" className="figures h-9 w-40 text-ui" value={form[limit.key]} aria-invalid={bad}
                    {...(hint === undefined ? {} : { "aria-describedby": `${id}-${limit.key}-hint` })}
                    onChange={(event) => set({ [limit.key]: event.target.value })} />
                </Field>
              );
            })}
          </div>
          {invalid ? (
            <p className="flex items-start gap-2 text-caption text-state-problem-text">
              <TriangleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0" />
              {t("agents.settings.fixFirst")}
            </p>
          ) : null}
        </fieldset>
        <SaveRow label={t("agents.settings.save")} running={running} busy={running} dirty={dirty}
          blocked={invalid ? t("agents.settings.fixFirst") : null} failure={failure === null ? null : <ErrorMessage error={failure} />} />
      </form>
      {dialog}
    </>
  );
}
