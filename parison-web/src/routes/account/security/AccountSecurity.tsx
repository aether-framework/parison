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
 * The "Sign-in and security" section of Your account: whether the account is safe, and the authenticator app,
 * passkeys and recovery codes that make it so.
 *
 * @packageDocumentation
 */

import {
  absoluteTime,
  Button,
  cn,
  ConfirmDialog,
  ErrorMessage,
  Input,
  Loading,
  relativeTime,
  type ConfirmDialogRequest,
} from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { CalendarClock, CircleCheck, Fingerprint, History, Info, LifeBuoy, Smartphone, type LucideIcon } from "lucide-react";
import { useId, useState, type FormEvent, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import {
  addPasskey,
  disableTotp,
  enableTotp,
  getSecurity,
  passkeyOptions,
  regenerateRecoveryCodes,
  removePasskey,
  renamePasskey,
  securityKeys,
  startTotpSetup,
  type Passkey,
  type Security,
  type TotpSetup,
} from "@/api/security";
import { RecoveryCodes } from "@/components/RecoveryCodes";
import { invalidate, useResource } from "@/data/resource";
import { createPasskey, isCanceled, passkeysSupported } from "@/lib/passkeys";
import { PlainList, Section } from "@/routes/project/places/parts";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";
import { PasskeyLabelField, QuietNote, TotpEnrollment, usePasskeyLabel } from "@/routes/account/security/parts";
import { useUser } from "@/session/session";

/** Recovery codes count as running low at this many left. */
const FEW_CODES = 3;

/**
 * Writes the day of a moment in the interface language.
 *
 * @param iso - the moment, ISO 8601
 * @param language - the interface language
 * @returns the day, such as "Nov 27, 2026"
 */
function dayOf(iso: string, language: string): string {
  return new Intl.DateTimeFormat(language, { dateStyle: "medium" }).format(new Date(iso));
}

/** What the account's protection amounts to, for the sentence that leads the section. */
export type Standing = "due" | "required" | "protected" | "providers" | "passwordOnly";

/**
 * Says how well the account is protected, and whether the server waits for the person.
 *
 * @param security - how the person signs in
 * @returns `due` while a required second factor is still missing, `required` or `protected` with one,
 *   `providers` without one when connected providers protect the sign-ins through them, and `passwordOnly`
 *   otherwise
 */
export function standingOf(security: Security): Standing {
  const hasFactor = security.totp.enabled || security.passkeys.length > 0;
  if (security.required && !hasFactor) {
    return "due";
  }
  if (hasFactor) {
    return security.required ? "required" : "protected";
  }
  return security.providers.length > 0 ? "providers" : "passwordOnly";
}

/** The icon and the text color of each standing; done is quiet, a missing requirement asks for attention. */
const STANDING: Record<Standing, { icon: LucideIcon; tone: string }> = {
  due: { icon: CalendarClock, tone: "text-state-outdated-text" },
  required: { icon: CircleCheck, tone: "text-state-done-text" },
  protected: { icon: CircleCheck, tone: "text-state-done-text" },
  providers: { icon: Info, tone: "text-text-secondary" },
  passwordOnly: { icon: Info, tone: "text-text-secondary" },
};

/** The form that is open in the section; one at a time, so the section has at most one filled button. */
type Open = { kind: "totp"; setup: TotpSetup } | { kind: "passkey" } | { kind: "rename"; id: string } | null;

/** A question to confirm before a change, and the change. */
interface Question {
  /** What the dialog asks. */
  readonly request: ConfirmDialogRequest;
  /** What confirming does. */
  readonly onYes: () => void;
}

/** The guard of the section, which asks the person to confirm who they are when the server wants it. */
type Guard = <T>(action: () => Promise<T>, resumeAs?: string) => Promise<T>;

/**
 * Tells whether a guarded action's name is one of this section's: setting up the authenticator app, turning it off,
 * new recovery codes, adding a passkey, and removing one (`passkey-remove:<id>`).
 *
 * @param name - the name a guard gave
 * @returns whether the section carries it on after a confirmation through a provider
 */
export function isSecurityAction(name: string): boolean {
  return name === "totp-setup" || name === "totp-remove" || name === "codes" || name === "passkey-add"
    || (name.startsWith("passkey-remove:") && name.length > "passkey-remove:".length);
}

/**
 * The section "Sign-in and security": one sentence that says whether the account is safe and what the server
 * requires, then the authenticator app, the passkeys and the recovery codes, each with what can be done about it.
 *
 * @remarks
 * Turning a factor off, removing a passkey and making new recovery codes may ask the person to confirm who they are
 * first; the action then runs once more on its own. A confirmation through a provider leaves the page; when the page
 * opens again the action the person had started is carried on (adding a passkey opens its form again, since the
 * browser asks for the passkey only after a click). Recovery codes are shown once, right where they were made, until
 * the person says they kept them. A passkey the person canceled in the browser saves nothing and says so quietly.
 *
 * Every action is defined before the section waits for the account's security, so the guard can carry one on as
 * soon as the page opens, while the rest is still loading.
 *
 * @returns the section
 */
export function AccountSecurity(): ReactElement {
  const { t, i18n } = useTranslation();
  const user = useUser();
  const security = useResource(securityKeys.me, getSecurity);
  const { guard, dialog } = useConfirmIdentity({ onResume: carryOn, resumes: isSecurityAction });
  const [open, setOpen] = useState<Open>(null);
  const [codes, setCodes] = useState<readonly string[] | null>(null);
  const [running, setRunning] = useState<string | null>(null);
  const [failure, setFailure] = useState<{ key: string; error: unknown } | null>(null);
  const [question, setQuestion] = useState<Question | null>(null);
  const id = useId();
  // Closing a form puts the focus back on the button that opened it, once that button is shown again.
  const closeForm = (opener: "totp" | "passkey"): void => {
    setOpen(null);
    window.requestAnimationFrame(() => document.getElementById(`${id}-${opener}`)?.focus());
  };

  const run = (key: string, name: string, action: () => Promise<unknown>, after?: () => void): void => {
    setFailure(null);
    setRunning(key);
    guard(action, name).then(() => {
      invalidate(securityKeys.me);
      after?.();
    }, (error: unknown) => {
      const shown = shownFailure(error);
      if (shown !== null) {
        setFailure({ key, error: shown });
      }
    }).finally(() => setRunning(null));
  };
  const failed = (key: string): ReactElement | null => (failure?.key === key ? <ErrorMessage error={failure.error} /> : null);
  const madeCodes = (made: readonly string[] | null): void => {
    if (made !== null) {
      setCodes(made);
    }
  };
  const setUpTotp = (): void => {
    setFailure(null);
    setRunning("totp-setup");
    guard(startTotpSetup, "totp-setup").then((setup) => setOpen({ kind: "totp", setup }), (error: unknown) => {
      const shown = shownFailure(error);
      if (shown !== null) {
        setFailure({ key: "totp", error: shown });
      }
    }).finally(() => setRunning(null));
  };
  const removeTotp = (): void => run("totp", "totp-remove", disableTotp,
    () => toastStore.show({ kind: "info", message: t("accountSecurity.totpRemoved") }));
  // The name is known when the person removes the passkey from the list; after the trip to a provider the list may
  // not be loaded yet, and the sentence names no passkey.
  const removeOnePasskey = (id: string, label: string | null): void => run(`passkey:${id}`, `passkey-remove:${id}`,
    () => removePasskey(id), () => toastStore.show({ kind: "info",
      message: label === null ? t("accountSecurity.passkeyRemovedUnnamed") : t("accountSecurity.passkeyRemoved", { name: label }) }));
  const newCodes = (): void => run("codes", "codes", async () => madeCodes((await regenerateRecoveryCodes()).recoveryCodes));
  const askRemoveTotp = (): void => setQuestion({
    request: {
      title: t("accountSecurity.totpRemoveTitle"),
      consequence: t("accountSecurity.totpRemoveText"),
      confirmLabel: t("accountSecurity.totpRemoveConfirm"),
      destructive: true,
    },
    onYes: removeTotp,
  });
  const askRemovePasskey = (passkey: Passkey): void => setQuestion({
    request: {
      title: t("accountSecurity.passkeyRemoveTitle", { name: passkey.label }),
      consequence: t("accountSecurity.passkeyRemoveText", { name: passkey.label }),
      confirmLabel: t("accountSecurity.passkeyRemoveConfirm"),
      destructive: true,
    },
    onYes: () => removeOnePasskey(passkey.id, passkey.label),
  });
  const askNewCodes = (): void => setQuestion({
    request: {
      title: t("accountSecurity.codesNewTitle"),
      consequence: t("accountSecurity.codesNewText"),
      confirmLabel: t("accountSecurity.codesNewConfirm"),
    },
    onYes: newCodes,
  });

  /**
   * Carries on the action the person started before confirming through a provider. They already answered the
   * section's own question then, so it runs without asking again.
   *
   * @param name - the name the action's guard gave, one that {@link isSecurityAction} accepts
   */
  function carryOn(name: string): void {
    if (name === "totp-setup") {
      setUpTotp();
    } else if (name === "totp-remove") {
      removeTotp();
    } else if (name === "codes") {
      newCodes();
    } else if (name === "passkey-add") {
      setOpen({ kind: "passkey" });
    } else if (name.startsWith("passkey-remove:")) {
      const id = name.slice("passkey-remove:".length);
      removeOnePasskey(id, security.data?.passkeys.find((passkey) => passkey.id === id)?.label ?? null);
    }
  }

  if (security.data === undefined) {
    return (
      <Section title={t("accountSecurity.title")} hint={t("accountSecurity.hint")}>
        {security.status === "error" ? <ErrorMessage error={security.error} onRetry={() => invalidate(securityKeys.me)} /> : <Loading />}
        {dialog}
      </Section>
    );
  }
  const data = security.data;
  const standing = standingOf(data);
  const { icon: StandingIcon, tone } = STANDING[standing];
  const hasFactor = standing === "required" || standing === "protected";
  const list = new Intl.ListFormat(i18n.language, { type: "conjunction" });
  const busy = running !== null;

  return (
    <Section title={t("accountSecurity.title")} hint={t("accountSecurity.hint")}>
      <p className={cn("flex items-start gap-2 text-ui text-pretty", tone)}>
        <StandingIcon aria-hidden className="mt-0.5 size-4 shrink-0" />
        <span className={standing === "passwordOnly" || standing === "providers" ? undefined : "text-foreground"}>
          {standing === "providers"
            ? t(data.password ? "providerStanding.passwordAndProviders" : "providerStanding.providersOnly", { names: list.format(data.providers) })
            : t(`accountSecurity.standing.${standing}`, { time: data.due === null ? "" : absoluteTime(data.due, i18n.language) })}
        </span>
      </p>
      <PlainList>
        <FactorRow
          icon={Smartphone}
          name={t("accountSecurity.totp")}
          line={data.totp.enabled
            ? (data.totp.since === null ? t("accountSecurity.totpOn") : t("accountSecurity.totpSince", { time: dayOf(data.totp.since, i18n.language) }))
            : t("accountSecurity.totpOff")}
          action={data.totp.enabled ? (
            <Button variant="destructive-inline" size="sm" disabled={busy} onClick={askRemoveTotp}>{t("accountSecurity.remove")}</Button>
          ) : open?.kind === "totp" ? null : (
            <Button id={`${id}-totp`} variant="secondary" size="sm" aria-busy={running === "totp-setup"} disabled={busy} onClick={setUpTotp}>{t("accountSecurity.totpSetUp")}</Button>
          )}
        >
          {open?.kind === "totp" ? (
            <div className="rounded-[10px] bg-foreground/[0.04] p-4">
              <TotpEnrollment setup={open.setup} size="place" autoFocus submitLabel={t("accountSecurity.totpTurnOn")} onCancel={() => closeForm("totp")}
                onConfirm={async (code) => {
                  const { recoveryCodes } = await enableTotp(code);
                  setOpen(null);
                  madeCodes(recoveryCodes);
                  invalidate(securityKeys.me);
                  toastStore.show({ kind: "success", message: t("accountSecurity.totpTurnedOn") });
                }} />
            </div>
          ) : null}
          {failed("totp")}
        </FactorRow>
        <FactorRow
          icon={Fingerprint}
          name={t("accountSecurity.passkeys")}
          {...(data.passkeys.length === 0 ? { line: t("accountSecurity.passkeysNone") } : {})}
          action={!data.passkeysAvailable || !passkeysSupported() || open?.kind === "passkey" ? null : (
            <Button id={`${id}-passkey`} variant="secondary" size="sm" disabled={busy} onClick={() => setOpen({ kind: "passkey" })}>{t("accountSecurity.passkeyAdd")}</Button>
          )}
        >
          {data.passkeysAvailable ? null : <p className="text-ui text-pretty text-text-secondary">{t("accountSecurity.passkeysUnavailable")}</p>}
          {data.passkeysAvailable && !passkeysSupported() ? <p className="text-ui text-pretty text-text-secondary">{t("accountSecurity.passkeysUnsupported")}</p> : null}
          {data.passkeys.length === 0 ? null : (
            <ul className="flex flex-col divide-y divide-border/60">
              {data.passkeys.map((passkey) => (
                <PasskeyItem key={passkey.id} passkey={passkey} busy={busy} renaming={open?.kind === "rename" && open.id === passkey.id}
                  onRename={() => setOpen({ kind: "rename", id: passkey.id })} onCancelRename={() => setOpen(null)}
                  onRenamed={() => {
                    setOpen(null);
                    invalidate(securityKeys.me);
                  }}
                  onRemove={() => askRemovePasskey(passkey)} failed={failed(`passkey:${passkey.id}`)} />
              ))}
            </ul>
          )}
          {open?.kind === "passkey" ? (
            <AddPasskey guard={guard} onCancel={() => closeForm("passkey")} onAdded={(made) => {
              setOpen(null);
              madeCodes(made);
              invalidate(securityKeys.me);
            }} />
          ) : null}
        </FactorRow>
        <FactorRow
          icon={LifeBuoy}
          name={t("accountSecurity.codes")}
          line={<CodesLine security={data} hasFactor={hasFactor} />}
          action={hasFactor && codes === null ? (
            <Button variant="secondary" size="sm" aria-busy={running === "codes"} disabled={busy} onClick={askNewCodes}>
              {data.recoveryCodes.total === 0 ? t("accountSecurity.codesMake") : t("accountSecurity.codesNew")}
            </Button>
          ) : null}
        >
          {codes === null ? null : (
            <div className="flex flex-col gap-3 rounded-[10px] bg-foreground/[0.04] p-4">
              <RecoveryCodes codes={codes} username={user.username} />
              <Button variant="tertiary" size="sm" className="self-start" onClick={() => setCodes(null)}>{t("accountSecurity.codesKept")}</Button>
            </div>
          )}
          {failed("codes")}
        </FactorRow>
      </PlainList>
      {dialog}
      <ConfirmDialog
        request={question?.request ?? null}
        onResolve={(confirmed) => {
          const asked = question;
          setQuestion(null);
          if (confirmed) {
            asked?.onYes();
          }
        }}
      />
    </Section>
  );
}

/**
 * One kind of factor: its icon, its name, a line on where it stands, the action it calls for, and what opens
 * beneath it.
 *
 * @param props - the icon, the name, the line, the action and the content beneath
 * @returns the row
 */
function FactorRow({ icon: Icon, name, line, action, children }: {
  icon: LucideIcon;
  name: string;
  line?: ReactNode;
  action: ReactNode;
  children?: ReactNode;
}): ReactElement {
  return (
    <li className="flex flex-col gap-3 py-3">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5">
        <Icon aria-hidden className="size-4 shrink-0 text-text-secondary" />
        <div className="flex min-w-0 flex-1 basis-40 flex-col gap-0.5">
          <span className="text-ui font-medium">{name}</span>
          {line === undefined ? null : <span className="text-caption text-pretty text-muted-foreground">{line}</span>}
        </div>
        <div className="ms-auto shrink-0">{action}</div>
      </div>
      {children === undefined ? null : <div className="flex flex-col gap-3 ps-7">{children}</div>}
    </li>
  );
}

/**
 * Where the recovery codes stand: how many are left of how many, running low, or none yet.
 *
 * @param props - how the person signs in and whether they have a second factor
 * @returns the line
 */
function CodesLine({ security, hasFactor }: { security: Security; hasFactor: boolean }): ReactElement {
  const { t, i18n } = useTranslation();
  const { left, total, createdAt } = security.recoveryCodes;
  if (total === 0) {
    return <>{hasFactor ? t("accountSecurity.codesNone") : t("accountSecurity.codesLater")}</>;
  }
  const made = createdAt === null ? "" : relativeTime(createdAt, i18n.language);
  if (left <= FEW_CODES) {
    return (
      <span className="inline-flex items-start gap-1 text-state-outdated-text">
        <History aria-hidden className="mt-px size-3.5 shrink-0" />
        {t("accountSecurity.codesFew", { count: left, total })}
      </span>
    );
  }
  return <>{t("accountSecurity.codesLeft", { count: left, total, made })}</>;
}

/**
 * One passkey: its name, when it was added and last used, and renaming or removing it.
 *
 * @param props - the passkey, whether another change runs, whether it is being renamed, and what the actions do
 * @returns the item
 */
function PasskeyItem({ passkey, busy, renaming, onRename, onCancelRename, onRenamed, onRemove, failed }: {
  passkey: Passkey;
  busy: boolean;
  renaming: boolean;
  onRename: () => void;
  onCancelRename: () => void;
  onRenamed: () => void;
  onRemove: () => void;
  failed: ReactElement | null;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const [label, setLabel] = useState(passkey.label);
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const save = (event: FormEvent): void => {
    event.preventDefault();
    setFailure(null);
    setRunning(true);
    renamePasskey(passkey.id, label.trim()).then(onRenamed, setFailure).finally(() => setRunning(false));
  };
  const added = passkey.createdAt === null ? null : relativeTime(passkey.createdAt, i18n.language);
  const used = passkey.lastUsedAt === null ? t("accountSecurity.neverUsed") : relativeTime(passkey.lastUsedAt, i18n.language);
  if (renaming) {
    return (
      <li className="py-2.5">
        <form className="flex flex-wrap items-end gap-2" onSubmit={save} noValidate>
          <label htmlFor={`${id}-label`} className="sr-only">{t("factors.passkeyName")}</label>
          <Input id={`${id}-label`} className="h-9 min-w-0 flex-1 basis-56 text-ui" maxLength={64} value={label} autoFocus
            onChange={(event) => setLabel(event.target.value)} />
          <Button type="submit" variant="secondary" size="sm" aria-busy={running} disabled={running || label.trim() === ""}>{t("accountSecurity.rename")}</Button>
          <Button type="button" variant="tertiary" size="sm" onClick={onCancelRename}>{t("common.cancel")}</Button>
        </form>
        {failure === null ? null : <div className="mt-2"><ErrorMessage error={failure} /></div>}
      </li>
    );
  }
  return (
    <li className="flex flex-col gap-2 py-2.5">
      <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
        <div className="flex min-w-0 flex-1 basis-48 flex-col gap-0.5">
          <span className="truncate text-ui">{passkey.label}</span>
          <span className="text-caption text-muted-foreground">
            {added === null ? t("accountSecurity.passkeyUsed", { used }) : t("accountSecurity.passkeyLine", { added, used })}
          </span>
        </div>
        <div className="ms-auto flex shrink-0 items-center gap-1">
          <Button variant="tertiary" size="sm" disabled={busy} aria-label={t("accountSecurity.renameNamed", { name: passkey.label })} onClick={onRename}>
            {t("accountSecurity.rename")}
          </Button>
          <Button variant="destructive-inline" size="sm" disabled={busy} aria-label={t("accountSecurity.removeNamed", { name: passkey.label })} onClick={onRemove}>
            {t("accountSecurity.remove")}
          </Button>
        </div>
      </div>
      {failed}
    </li>
  );
}

/**
 * Adds a passkey: its name, offered from this browser, then the browser's own dialog.
 *
 * @remarks
 * Asking for the options may need a fresh confirmation of who is at the keyboard; the guard asks for it and asks
 * for the options again. After a confirmation through a provider the form opens again, and the person creates the
 * passkey with one more click.
 *
 * @param props - the confirmation guard, and what canceling and a saved passkey do
 * @returns the form
 */
function AddPasskey({ guard, onCancel, onAdded }: {
  guard: Guard;
  onCancel: () => void;
  onAdded: (codes: readonly string[] | null) => void;
}): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const [label, setLabel] = usePasskeyLabel();
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [canceled, setCanceled] = useState(false);
  const submit = (event: FormEvent): void => {
    event.preventDefault();
    setFailure(null);
    setCanceled(false);
    setRunning(true);
    (async () => {
      const credential = await createPasskey(await guard(passkeyOptions, "passkey-add"));
      const added = await addPasskey(label.trim(), credential);
      toastStore.show({ kind: "success", message: t("accountSecurity.passkeyAdded", { name: added.passkey.label }) });
      onAdded(added.recoveryCodes);
    })().catch((reason: unknown) => {
      if (isCanceled(reason)) {
        setCanceled(true);
      } else {
        setFailure(shownFailure(reason));
      }
    }).finally(() => setRunning(false));
  };
  return (
    <form className="flex flex-col gap-3 rounded-[10px] bg-foreground/[0.04] p-4" onSubmit={submit} noValidate>
      <PasskeyLabelField id={`${id}-label`} value={label} onChange={setLabel} size="place" autoFocus />
      {canceled ? <QuietNote>{t("factors.nothingSaved")}</QuietNote> : null}
      {failure === null ? null : <ErrorMessage error={failure} />}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" aria-busy={running} disabled={running}>
          <Fingerprint aria-hidden className="size-4" />
          {t("accountSecurity.passkeyCreate")}
        </Button>
        <Button type="button" variant="tertiary" onClick={onCancel}>{t("common.cancel")}</Button>
      </div>
    </form>
  );
}
