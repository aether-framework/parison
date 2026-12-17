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

import { Button, ErrorMessage, Input, Label, Loading, Select } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Info, Server, ShieldAlert, TriangleAlert } from "lucide-react";
import { useId, useState, type FormEvent, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import {
  adminKeys,
  changeServerSettings,
  getPeople,
  getServerSettings,
  sendTestEmail,
  type Person,
  type EmailServer,
  type SecondFactorPolicy,
  type SecondFactorRequirement,
  type ServerSettings,
} from "@/api/admin";
import { invalidate, useResource } from "@/data/resource";
import { PlacePage, Section } from "@/routes/project/places/parts";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";
import { AgentSettingsSection } from "@/routes/server/agents/AgentSettings";
import { SaveRow, UnsavedChanges, useUnsaved } from "@/routes/server/signIn/unsaved";
import { useUser } from "@/session/session";

/** The ways to protect the connection, in the order the select lists them. */
const SECURITY: readonly EmailServer["security"][] = ["STARTTLS", "TLS", "NONE"];

/** The default port of each way to protect the connection. */
const PORTS: Readonly<Record<EmailServer["security"], number>> = { STARTTLS: 587, TLS: 465, NONE: 25 };

/**
 * Tells whether an address only reaches this computer, so links built from it are dead for everyone else.
 *
 * @param address - the address as typed
 * @returns whether its host is `localhost`, a loopback address or unspecified
 */
export function isLocal(address: string): boolean {
  try {
    const host = new URL(address.trim()).hostname.toLowerCase();
    return host === "localhost" || host.endsWith(".localhost") || host.startsWith("127.") || host === "[::1]" || host === "0.0.0.0";
  } catch {
    return false;
  }
}

/**
 * A labeled field with a hint beneath.
 *
 * @param props - the field's id, label, hint and control
 * @returns the field
 */
function Field({ id, label, hint, children }: { id: string; label: string; hint?: string; children: ReactNode }): ReactElement {
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <Label htmlFor={id} className="text-ui font-medium">{label}</Label>
      {children}
      {hint === undefined ? null : <p id={`${id}-hint`} className="text-caption text-pretty text-muted-foreground">{hint}</p>}
    </div>
  );
}

/**
 * Runs one change of the settings at a time and keeps its failure.
 *
 * @remarks
 * Server settings are sensitive: when the administrator's last sign-in is a while ago the server asks them to
 * confirm who they are, and the change runs once more after they did. Render the returned dialog once.
 *
 * @returns the function that runs a change (a change with a message to show reloads the settings after it), the key
 *   of the running one, the last failure with its key, and the confirmation dialog
 */
function useSettingsChange(): {
  run: (key: string, action: () => Promise<unknown>, done?: string) => void;
  running: string | null;
  failure: { key: string; error: unknown } | null;
  dialog: ReactElement;
} {
  const [running, setRunning] = useState<string | null>(null);
  const [failure, setFailure] = useState<{ key: string; error: unknown } | null>(null);
  const { guard, dialog } = useConfirmIdentity();
  const run = (key: string, action: () => Promise<unknown>, done?: string): void => {
    setFailure(null);
    setRunning(key);
    guard(action).then(() => {
      if (done !== undefined) {
        invalidate(adminKeys.settings);
        invalidate(adminKeys.signIn);
        toastStore.show({ kind: "success", message: done });
      }
    }, (error: unknown) => {
      const shown = shownFailure(error);
      setFailure(shown === null ? null : { key, error: shown });
    }).finally(() => setRunning(null));
  };
  return { run, running, failure, dialog };
}

/** Who may be required to use a second factor, in the order the select lists them. */
const REQUIREMENTS: readonly SecondFactorRequirement[] = ["NOBODY", "ADMINISTRATORS", "EVERYONE"];

/** The longest grace period the server takes, in hours: thirty days. */
const MAX_GRACE_HOURS = 720;

/**
 * Reads a typed grace period.
 *
 * @param typed - the digits as typed
 * @returns the hours, or `null` when the text is empty or beyond {@link MAX_GRACE_HOURS}
 */
export function graceHours(typed: string): number | null {
  if (!/^\d{1,3}$/.test(typed.trim())) {
    return null;
  }
  const hours = Number.parseInt(typed.trim(), 10);
  return hours <= MAX_GRACE_HOURS ? hours : null;
}

/**
 * Lists the people a second-factor rule would ask to set one up: active accounts that sign in with a password and
 * have no second factor, all of them or only the administrators.
 *
 * @remarks
 * People who sign in only through a provider or with a passkey are not asked, since the rule covers password
 * sign-ins; a passkey already is a second factor. Invited people choose how they sign in when they join.
 *
 * @param people - everyone with an account
 * @param requirement - the rule
 * @returns the people it affects, by display name
 */
export function affectedBy(people: readonly Person[], requirement: SecondFactorRequirement): Person[] {
  if (requirement === "NOBODY") {
    return [];
  }
  return people
    .filter((person) => person.state === "ACTIVE" && !person.secondFactor
      && person.signInMethods.some((method) => method.kind === "PASSWORD")
      && (requirement === "EVERYONE" || person.administrator))
    .sort((a, b) => a.displayName.localeCompare(b.displayName));
}

/** Stands in a translated sentence for the names, so the names can be links inside it. */
const NAMES = "⟦names⟧";

/**
 * Lists people as links to them under People, joined the way the interface language joins a list.
 *
 * @param props - the people, and the words for those left out of the list (such as "3 more"), if any
 * @returns the list
 */
function PeopleLinks({ people, more }: { people: readonly Person[]; more: string | null }): ReactElement {
  const { i18n } = useTranslation();
  const names = people.map((person) => person.displayName);
  const parts = new Intl.ListFormat(i18n.language, { type: "conjunction" }).formatToParts(more === null ? names : [...names, more]);
  return (
    <>
      {parts.map((part, at) => {
        if (part.type === "literal") {
          return <span key={at}>{part.value}</span>;
        }
        // The list holds the people in order, then the words for the rest.
        const person = people[parts.slice(0, at).filter((earlier) => earlier.type === "element").length];
        return person === undefined ? <span key={at}>{part.value}</span> : (
          <Link key={at} to={`/server/people?search=${encodeURIComponent(person.username)}`}
            className="rounded-[3px] font-medium text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
            {part.value}
          </Link>
        );
      })}
    </>
  );
}

/**
 * Says whom a chosen rule asks to set up a second factor, by name, before it is saved; each name opens the person
 * under People.
 *
 * @param props - the chosen rule and the grace period in hours, if valid
 * @returns the sentence, or nothing while the people are loading
 */
function Affected({ requirement, hours }: { requirement: SecondFactorRequirement; hours: number | null }): ReactElement | null {
  const { t } = useTranslation();
  const user = useUser();
  const people = useResource(adminKeys.people, getPeople);
  if (requirement === "NOBODY" || people.data === undefined) {
    return null;
  }
  const affected = affectedBy(people.data, requirement);
  if (affected.length === 0) {
    return (
      <p className="flex items-start gap-2 text-ui text-pretty text-text-secondary" role="status">
        <Info aria-hidden className="mt-0.5 size-4 shrink-0" />
        {t("secondFactorPolicy.affectsNobody")}
      </p>
    );
  }
  const SHOWN = 5;
  // The administrator is told about their own account in a sentence of its own, so the others read as "they".
  const self = affected.some((person) => person.username === user.username);
  const others = affected.filter((person) => person.username !== user.username);
  const more = others.length > SHOWN ? t("secondFactorPolicy.affectsMore", { count: others.length - SHOWN }) : null;
  const [before = "", after = ""] = t("secondFactorPolicy.affects", { count: others.length, names: NAMES }).split(NAMES);
  return (
    <p className="flex items-start gap-2 text-ui text-pretty text-state-outdated-text" role="status">
      <ShieldAlert aria-hidden className="mt-0.5 size-4 shrink-0" />
      <span>
        {others.length === 0 ? t("secondFactorPolicy.youOnly") : (
          <>
            {before}
            <PeopleLinks people={others.slice(0, SHOWN)} more={more} />
            {after}{" "}
            <span className="text-foreground">
              {hours === null || hours === 0 ? t("secondFactorPolicy.affectsNow") : t("secondFactorPolicy.affectsGrace", { count: hours })}
            </span>
            {self ? ` ${t("secondFactorPolicy.youToo")}` : null}
          </>
        )}
        {self ? (
          <>
            {" "}
            <Link to="/account" className="rounded-[3px] font-medium text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
              {t("secondFactorPolicy.setUpYours")}
            </Link>
          </>
        ) : null}
      </span>
    </p>
  );
}

/** What each section of the settings gets from the place: the runner of changes and its state. */
interface SectionProps {
  /** Runs a change; a change with a message to show reloads the settings after it. */
  readonly run: (key: string, action: () => Promise<unknown>, done?: string) => void;
  /** The key of the running change, or `null`. */
  readonly running: string | null;
  /** The failure of a section's change, shown above its save button, or `null`. */
  readonly failed: (key: string) => ReactElement | null;
}

/**
 * Who must use a second factor, and how long someone newly required has to set one up; before saving, it names who
 * would be asked.
 *
 * @param props - the stored rule and the settings' runner
 * @returns the section
 */
function SecondFactorPolicySection({ policy, run, running, failed }: SectionProps & { policy: SecondFactorPolicy }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const [requiredFor, setRequiredFor] = useState<SecondFactorRequirement>(policy.requiredFor);
  const [grace, setGrace] = useState(String(policy.gracePeriodHours));
  const hours = graceHours(grace);
  const changed = requiredFor !== policy.requiredFor || (requiredFor !== "NOBODY" && hours !== policy.gracePeriodHours);
  useUnsaved(t("secondFactorPolicy.title"), changed);
  const save = (event: FormEvent): void => {
    event.preventDefault();
    if (hours === null) {
      return;
    }
    run("secondFactor", () => changeServerSettings({ secondFactor: { requiredFor, gracePeriodHours: hours } }), t("secondFactorPolicy.saved"));
  };
  return (
    <Section title={t("secondFactorPolicy.title")} hint={t("secondFactorPolicy.hint")}>
      <form className="flex flex-col gap-4" onSubmit={save} noValidate>
        <div className="grid gap-4 sm:grid-cols-[1fr_12rem]">
          <Field id={`${id}-who`} label={t("secondFactorPolicy.who")}>
            <Select id={`${id}-who`} className="h-9" value={requiredFor} onValueChange={(value) => setRequiredFor(value as SecondFactorRequirement)}
              options={REQUIREMENTS.map((value) => ({ value, label: t(`secondFactorPolicy.options.${value}`), description: t(`secondFactorPolicy.descriptions.${value}`) }))} />
          </Field>
          {requiredFor === "NOBODY" ? null : (
            <Field id={`${id}-grace`} label={t("secondFactorPolicy.grace")} {...(hours === null ? {} : { hint: hours === 0 ? t("secondFactorPolicy.graceNow") : t("secondFactorPolicy.graceHint", { count: hours }) })}>
              <Input id={`${id}-grace`} inputMode="numeric" className="figures h-9 text-ui" value={grace} aria-invalid={hours === null}
                aria-describedby={`${id}-grace-hint`} onChange={(event) => setGrace(event.target.value.replace(/[^0-9]/g, ""))} />
              {hours === null ? <p id={`${id}-grace-hint`} className="text-caption text-state-problem-text">{t("secondFactorPolicy.graceInvalid")}</p> : null}
            </Field>
          )}
        </div>
        <Affected requirement={requiredFor} hours={hours} />
        <p className="flex items-start gap-2 text-ui text-pretty text-text-secondary">
          <Info aria-hidden className="mt-0.5 size-4 shrink-0" />
          {t("secondFactorPolicy.providers")}
        </p>
        <SaveRow label={t("secondFactorPolicy.save")} running={running === "secondFactor"} busy={running !== null} dirty={changed}
          blocked={hours === null && requiredFor !== "NOBODY" ? t("secondFactorPolicy.graceBlocked") : null} failure={failed("secondFactor")} />
      </form>
    </Section>
  );
}

/**
 * The Server settings place: the server's address, who must use a second factor, and the email server that sends
 * invitations and reset links.
 *
 * @remarks
 * Each section saves on its own with its own button, says when it holds unsaved changes, and leaving the place with
 * any asks first, like a provider's page. Saving one section keeps what is typed in the others.
 *
 * @returns the place
 */
export function ServerSettingsScreen(): ReactElement {
  const { t } = useTranslation();
  const settings = useResource(adminKeys.settings, getServerSettings);
  return (
    <PlacePage icon={Server} title={t("server.settings")} purpose={t("serverSettings.purpose")}>
      {settings.status === "loading" ? <Loading /> : null}
      {settings.status === "error" ? <ErrorMessage error={settings.error} onRetry={() => invalidate(adminKeys.settings)} /> : null}
      {settings.data === undefined ? null : (
        <UnsavedChanges>
          <SettingsForms settings={settings.data} />
        </UnsavedChanges>
      )}
    </PlacePage>
  );
}

/**
 * The sections of the settings, each filled with what is stored and filled again when its own part changes.
 *
 * @param props - the stored settings
 * @returns the sections
 */
function SettingsForms({ settings }: { settings: ServerSettings }): ReactElement {
  const { run, running, failure, dialog } = useSettingsChange();
  const failed = (key: string): ReactElement | null => (failure?.key === key ? <ErrorMessage error={failure.error} /> : null);
  return (
    <>
      <AddressSection key={settings.publicUrl ?? ""} stored={settings.publicUrl} run={run} running={running} failed={failed} />
      <SecondFactorPolicySection key={JSON.stringify(settings.secondFactor)} policy={settings.secondFactor} run={run} running={running} failed={failed} />
      <EmailSection key={JSON.stringify(settings.email)} stored={settings.email} run={run} running={running} failed={failed} />
      <AgentSettingsSection publicUrl={settings.publicUrl} />
      {dialog}
    </>
  );
}

/**
 * The server's address, which links and passkeys start with.
 *
 * @param props - the stored address and the settings' runner
 * @returns the section
 */
function AddressSection({ stored, run, running, failed }: SectionProps & { stored: string | null }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const [publicUrl, setPublicUrl] = useState(stored ?? "");
  const dirty = publicUrl.trim() !== (stored ?? "");
  useUnsaved(t("serverSettings.address"), dirty);
  const save = (event: FormEvent): void => {
    event.preventDefault();
    run("address", () => changeServerSettings({ publicUrl: publicUrl.trim() }), t("serverSettings.addressSaved"));
  };
  return (
    <Section title={t("serverSettings.address")} hint={t("serverSettings.addressHint")}>
      <form className="flex flex-col gap-4" onSubmit={save} noValidate>
        <Field id={`${id}-url`} label={t("serverSettings.publicUrl")}>
          <Input id={`${id}-url`} type="url" className="h-9 font-mono text-ui" placeholder="https://parison.example.com"
            value={publicUrl} onChange={(event) => setPublicUrl(event.target.value)} />
        </Field>
        {isLocal(publicUrl) ? (
          <p className="flex items-start gap-2 text-ui text-pretty text-state-outdated-text">
            <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0" />
            {t("serverSettings.localAddress")}
          </p>
        ) : null}
        <SaveRow label={t("serverSettings.saveAddress")} running={running === "address"} busy={running !== null} dirty={dirty} failure={failed("address")} />
      </form>
    </Section>
  );
}

/**
 * The email server that sends invitations and reset links, and a test email.
 *
 * @param props - the stored email server, or `null`, and the settings' runner
 * @returns the section
 */
function EmailSection({ stored, run, running, failed }: SectionProps & { stored: EmailServer | null }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const [host, setHost] = useState(stored?.host ?? "");
  const [security, setSecurity] = useState<EmailServer["security"]>(stored?.security ?? "STARTTLS");
  const [port, setPort] = useState(stored === null ? "" : String(stored.port));
  const [username, setUsername] = useState(stored?.username ?? "");
  const [password, setPassword] = useState("");
  const [from, setFrom] = useState(stored?.from ?? "");
  const [testTo, setTestTo] = useState("");
  const [testToResult, setTestToResult] = useState<string | null>(null);
  const dirty = host.trim() !== (stored?.host ?? "")
    || (stored !== null && security !== stored.security)
    || port !== (stored === null ? "" : String(stored.port))
    || username.trim() !== (stored?.username ?? "")
    || password !== ""
    || from.trim() !== (stored?.from ?? "");
  useUnsaved(t("serverSettings.email"), dirty);

  const save = (event: FormEvent): void => {
    event.preventDefault();
    const portNumber = Number.parseInt(port, 10);
    run("email", () => changeServerSettings({
      email: {
        host: host.trim(),
        security,
        ...(Number.isNaN(portNumber) ? {} : { port: portNumber }),
        username: username.trim(),
        ...(password === "" ? {} : { password }),
        from: from.trim(),
      },
    }), t("serverSettings.emailSaved"));
  };
  const test = (): void => {
    const to = testTo.trim();
    setTestToResult(null);
    run("test", async () => {
      const sent = await sendTestEmail(to === "" ? undefined : to);
      setTestToResult(sent.to);
    });
  };

  return (
    <Section title={t("serverSettings.email")} hint={t("serverSettings.emailHint")}>
      {stored === null ? <p className="text-ui text-text-secondary">{t("serverSettings.emailNone")}</p> : null}
      <form className="flex flex-col gap-4" onSubmit={save} noValidate>
        <div className="grid gap-4 sm:grid-cols-[1fr_12rem_7rem]">
          <Field id={`${id}-host`} label={t("serverSettings.host")}>
            <Input id={`${id}-host`} className="h-9 font-mono text-ui" placeholder="smtp.example.com" autoComplete="off"
              spellCheck={false} value={host} onChange={(event) => setHost(event.target.value)} />
          </Field>
          <Field id={`${id}-security`} label={t("serverSettings.security")}>
            <Select id={`${id}-security`} className="h-9" value={security}
              onValueChange={(value) => setSecurity(value as EmailServer["security"])}
              options={SECURITY.map((value) => ({ value, label: t(`serverSettings.securityOptions.${value}`) }))} />
          </Field>
          <Field id={`${id}-port`} label={t("serverSettings.port")}>
            <Input id={`${id}-port`} inputMode="numeric" className="figures h-9 text-ui" placeholder={String(PORTS[security])}
              value={port} onChange={(event) => setPort(event.target.value.replace(/[^0-9]/g, ""))} />
          </Field>
        </div>
        <div className="grid gap-4 sm:grid-cols-2">
          <Field id={`${id}-user`} label={t("serverSettings.username")}>
            <Input id={`${id}-user`} className="h-9 text-ui" autoComplete="off" spellCheck={false} value={username}
              onChange={(event) => setUsername(event.target.value)} />
          </Field>
          <Field id={`${id}-password`} label={t("serverSettings.password")}
            {...(stored?.passwordSet === true ? { hint: t("serverSettings.passwordStored") } : {})}>
            <Input id={`${id}-password`} type="password" className="h-9 text-ui" autoComplete="new-password" value={password}
              aria-describedby={stored?.passwordSet === true ? `${id}-password-hint` : undefined}
              onChange={(event) => setPassword(event.target.value)} />
          </Field>
        </div>
        <Field id={`${id}-from`} label={t("serverSettings.from")}>
          <Input id={`${id}-from`} type="email" className="h-9 text-ui sm:max-w-[calc(50%-0.5rem)]" placeholder="parison@example.com"
            value={from} onChange={(event) => setFrom(event.target.value)} />
        </Field>
        <div className="flex flex-wrap items-start gap-x-2 gap-y-3">
          <SaveRow label={t("serverSettings.saveEmail")} running={running === "email"} busy={running !== null} dirty={dirty} failure={failed("email")} />
          {stored === null ? null : (
            <Button type="button" variant="destructive-inline" disabled={running !== null}
              onClick={() => run("email", () => changeServerSettings({ email: { host: "" } }), t("serverSettings.emailRemoved"))}>
              {t("serverSettings.removeEmail")}
            </Button>
          )}
        </div>
      </form>
      {stored === null ? null : (
        <div className="flex flex-col gap-3 border-t border-border/70 pt-4">
          <div className="flex flex-wrap items-end gap-3">
            <div className="min-w-0 flex-1 basis-64">
              <Field id={`${id}-test`} label={t("serverSettings.testTo")} hint={t("serverSettings.testToHint")}>
                <Input id={`${id}-test`} type="email" className="h-9 text-ui" value={testTo}
                  aria-describedby={`${id}-test-hint`} onChange={(event) => setTestTo(event.target.value)} />
              </Field>
            </div>
            <Button type="button" variant="secondary" className="mb-6" aria-busy={running === "test"} disabled={running !== null} onClick={test}>
              {t("serverSettings.test")}
            </Button>
          </div>
          {testToResult === null ? null : (
            <p role="status" className="text-ui text-text-secondary">{t("serverSettings.testSent", { address: testToResult })}</p>
          )}
          {failed("test")}
        </div>
      )}
    </Section>
  );
}
