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

import {
  Avatar,
  Button,
  Checkbox,
  ConfirmDialog,
  ErrorMessage,
  Input,
  Label,
  Loading,
  relativeTime,
  type ConfirmDialogRequest,
} from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Monitor, UserRound } from "lucide-react";
import { useId, useState, type FormEvent, type ReactElement, type ReactNode } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import {
  adminKeys,
  changeOwnEmail,
  changePassword,
  createToken,
  endOtherSessions,
  endOwnSession,
  getOwnSessions,
  getTokens,
  revokeToken,
  type ApiToken,
  type OwnSession,
} from "@/api/admin";
import { getWhatsNewSetting, setWhatsNewSetting } from "@/api/releases";
import { CopyField } from "@/components/CopyField";
import { invalidate, setResource, useResource } from "@/data/resource";
import { Empty, PlacePage, PlainList, Section } from "@/routes/project/places/parts";
import { getSecurity, securityKeys, setFirstPassword } from "@/api/security";
import { RecoveryCodes } from "@/components/RecoveryCodes";
import { AccountSecurity } from "@/routes/account/security/AccountSecurity";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";
import { ProviderIdentities } from "@/routes/account/security/ProviderIdentities";
import { changelogPath } from "@/news/news";
import { useUser } from "@/session/session";

/** How many sessions the list shows before "show more": this one and the most recent others. */
const SHOWN_SESSIONS = 4;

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
 * Runs one change at a time and keeps its failure.
 *
 * @returns the function that runs a change, the key of the running one, and the last failure with its key
 */
function useRun(): {
  run: (key: string, action: () => Promise<unknown>, after?: () => void) => void;
  running: string | null;
  failure: { key: string; error: unknown } | null;
} {
  const [running, setRunning] = useState<string | null>(null);
  const [failure, setFailure] = useState<{ key: string; error: unknown } | null>(null);
  const run = (key: string, action: () => Promise<unknown>, after?: () => void): void => {
    setFailure(null);
    setRunning(key);
    action().then(() => after?.(), (error: unknown) => {
      // A closed "Confirm it is you" changed nothing, so it shows nothing.
      const shown = shownFailure(error);
      setFailure(shown === null ? null : { key, error: shown });
    }).finally(() => setRunning(null));
  };
  return { run, running, failure };
}

/**
 * The person's own account, at `/account`: "is my account safe, and how do I sign in?".
 *
 * @remarks
 * Six sections answer it in order: who the person is to the server (name, login name, the address reset links go
 * to), the provider accounts the person signs in with, whether the account is safe (the second factors, passkeys and
 * recovery codes), the password, every browser signed in to the account, and the tokens scripts use; last, whether the
 * page of what's new opens after an update. Changing the address or the password asks for the current
 * password. Ending a session or revoking a token takes effect at once.
 *
 * @returns the page
 */
export function YourAccountScreen(): ReactElement {
  const { t } = useTranslation();
  const { run, running, failure } = useRun();
  const failed = (key: string): ReactElement | null => (failure?.key === key ? <ErrorMessage error={failure.error} /> : null);
  return (
    <div className="flex min-h-0 flex-1 flex-col overflow-auto">
      <PlacePage icon={UserRound} title={t("yourAccount.title")} purpose={t("yourAccount.purpose")}>
        <IdentitySection run={run} running={running} failed={failed} />
        <ProviderIdentities />
        <AccountSecurity />
        <PasswordSection run={run} running={running} failed={failed} />
        <SessionsSection run={run} running={running} failed={failed} />
        <TokensSection run={run} running={running} failed={failed} />
        <WhatsNewSection />
      </PlacePage>
    </div>
  );
}

/**
 * What every section gets: the shared runner and its state.
 */
interface SectionProps {
  /** Runs a change. */
  readonly run: (key: string, action: () => Promise<unknown>, after?: () => void) => void;
  /** The key of the running change, or `null`. */
  readonly running: string | null;
  /** The failure of a change, as a message, or `null` when it did not fail. */
  readonly failed: (key: string) => ReactElement | null;
}

/**
 * Who the person is to the server: name, login name and email address, which they change with their password.
 *
 * @param props - the runner
 * @returns the section
 */
function IdentitySection({ run, running, failed }: SectionProps): ReactElement {
  const { t } = useTranslation();
  const user = useUser();
  const id = useId();
  const [email, setEmail] = useState(user.email ?? null);
  const [editing, setEditing] = useState(false);
  const [newEmail, setNewEmail] = useState("");
  const [current, setCurrent] = useState("");
  const save = (event: FormEvent): void => {
    event.preventDefault();
    run("email", () => changeOwnEmail(newEmail.trim(), current).then((changed) => setEmail(changed.email ?? null)), () => {
      setEditing(false);
      setCurrent("");
      toastStore.show({ kind: "success", message: t("yourAccount.emailSaved") });
    });
  };
  return (
    <Section title={t("yourAccount.you")}>
      <div className="flex items-center gap-3">
        <Avatar person={user} className="size-10" />
        <dl className="grid min-w-0 flex-1 grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-ui">
          <dt className="text-text-secondary">{t("yourAccount.displayName")}</dt>
          <dd className="min-w-0 truncate font-medium">{user.displayName}</dd>
          <dt className="text-text-secondary">{t("yourAccount.username")}</dt>
          <dd className="min-w-0 truncate font-mono">{user.username}</dd>
          <dt className="text-text-secondary">{t("yourAccount.email")}</dt>
          <dd className="flex min-w-0 flex-wrap items-center gap-x-3">
            <span className="truncate">{email ?? t("yourAccount.noEmail")}</span>
            {editing ? null : (
              <Button variant="link" size="sm" className="h-auto p-0" onClick={() => {
                setNewEmail(email ?? "");
                setEditing(true);
              }}>
                {t("yourAccount.changeEmail")}
              </Button>
            )}
          </dd>
        </dl>
      </div>
      {editing ? (
        <form className="flex flex-col gap-3 rounded-[10px] bg-foreground/[0.04] p-3" onSubmit={save} noValidate>
          <div className="grid gap-3 sm:grid-cols-2">
            <Field id={`${id}-email`} label={t("yourAccount.newEmail")} hint={t("yourAccount.newEmailHint")}>
              <Input id={`${id}-email`} type="email" className="h-9 text-ui" autoComplete="email" value={newEmail}
                aria-describedby={`${id}-email-hint`} onChange={(event) => setNewEmail(event.target.value)} />
            </Field>
            <Field id={`${id}-current`} label={t("yourAccount.currentPassword")}>
              <Input id={`${id}-current`} type="password" className="h-9 text-ui" autoComplete="current-password" value={current}
                onChange={(event) => setCurrent(event.target.value)} />
            </Field>
          </div>
          {failed("email")}
          <div className="flex gap-2">
            <Button type="submit" variant="secondary" aria-busy={running === "email"} disabled={running !== null || current === ""}>
              {t("yourAccount.saveEmail")}
            </Button>
            <Button type="button" variant="tertiary" onClick={() => setEditing(false)}>{t("common.cancel")}</Button>
          </div>
        </form>
      ) : null}
    </Section>
  );
}

/**
 * Changes the password; every other session ends with it. An account without a password, which signs in through a
 * provider or with a passkey, is told so and can set a first one instead.
 *
 * @param props - the runner
 * @returns the section
 */
function PasswordSection({ run, running, failed }: SectionProps): ReactElement {
  const { t, i18n } = useTranslation();
  const user = useUser();
  const security = useResource(securityKeys.me, getSecurity);
  const id = useId();
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [revoke, setRevoke] = useState(false);
  const save = (event: FormEvent): void => {
    event.preventDefault();
    run("password", () => changePassword(current, next, revoke), () => {
      setCurrent("");
      setNext("");
      setRevoke(false);
      invalidate(adminKeys.sessions);
      invalidate(adminKeys.tokens);
      toastStore.show({ kind: "success", message: t("yourAccount.passwordSaved") });
    });
  };
  if (security.data?.password === false) {
    // An account that signs in through a provider or with a passkey alone has no password to change, only one to add.
    const names = new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(security.data.providers);
    return (
      <Section title={t("yourAccount.password")}>
        <p className="text-ui text-pretty text-text-secondary">
          {security.data.providers.length === 0 ? t("identities.noPasswordPasskeys") : t("identities.noPassword", { names })}
        </p>
        <FirstPassword username={user.username} />
      </Section>
    );
  }
  return (
    <Section title={t("yourAccount.password")} hint={t("yourAccount.passwordHint")}>
      <form className="flex flex-col gap-3" onSubmit={save} noValidate>
        <input type="text" name="username" autoComplete="username" value={user.username} readOnly hidden />
        <div className="grid gap-3 sm:grid-cols-2">
          <Field id={`${id}-current`} label={t("yourAccount.currentPassword")}>
            <Input id={`${id}-current`} type="password" className="h-9 text-ui" autoComplete="current-password" value={current}
              onChange={(event) => setCurrent(event.target.value)} />
          </Field>
          <Field id={`${id}-new`} label={t("yourAccount.newPassword")} hint={t("join.passwordHint")}>
            <Input id={`${id}-new`} type="password" className="h-9 text-ui" autoComplete="new-password" value={next}
              aria-describedby={`${id}-new-hint`} onChange={(event) => setNext(event.target.value)} />
          </Field>
        </div>
        <div className="flex items-center gap-2.5">
          <Checkbox id={`${id}-revoke`} checked={revoke} onCheckedChange={setRevoke} />
          <Label htmlFor={`${id}-revoke`} className="text-ui">{t("yourAccount.revokeTokens")}</Label>
        </div>
        {failed("password")}
        <Button type="submit" variant="secondary" className="self-start" aria-busy={running === "password"}
          disabled={running !== null || current === "" || next === ""}>
          {t("yourAccount.savePassword")}
        </Button>
      </form>
    </Section>
  );
}

/**
 * Sets the first password of an account that signs in without one, after confirming it is the person, and shows the
 * recovery codes that come with it when the account has a second factor.
 *
 * @remarks
 * The form stays closed behind one quiet button: most people who chose a passkey or a provider do not want a
 * password, and the button says what it adds.
 *
 * @param props - the login name, for the password manager
 * @returns the button, the form or the codes
 */
export function FirstPassword({ username }: { username: string }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const { guard, dialog } = useConfirmIdentity();
  const [open, setOpen] = useState(false);
  const [password, setPassword] = useState("");
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [codes, setCodes] = useState<readonly string[] | null>(null);
  const save = (event: FormEvent): void => {
    event.preventDefault();
    setFailure(null);
    setRunning(true);
    guard(() => setFirstPassword(password)).then((made) => {
      setPassword("");
      setOpen(false);
      setCodes(made.recoveryCodes);
      invalidate(securityKeys.me);
      toastStore.show({ kind: "success", message: t("yourAccount.firstPasswordSaved") });
    }, setFailure).finally(() => setRunning(false));
  };
  if (codes !== null) {
    return (
      <div className="flex flex-col gap-3 rounded-[10px] bg-foreground/[0.04] p-4">
        <p className="text-ui text-pretty">{t("yourAccount.firstPasswordCodes")}</p>
        <RecoveryCodes codes={codes} username={username} />
        <Button variant="tertiary" size="sm" className="self-start" onClick={() => setCodes(null)}>{t("accountSecurity.codesKept")}</Button>
      </div>
    );
  }
  if (!open) {
    return (
      <div className="flex flex-col gap-1.5">
        <Button variant="secondary" className="self-start" onClick={() => setOpen(true)}>{t("yourAccount.firstPassword")}</Button>
        <p className="text-caption text-pretty text-muted-foreground">{t("yourAccount.firstPasswordHint")}</p>
      </div>
    );
  }
  return (
    <>
      {dialog}
      <form className="flex flex-col gap-3" onSubmit={save} noValidate>
        <input type="text" name="username" autoComplete="username" value={username} readOnly hidden />
        <Field id={`${id}-new`} label={t("yourAccount.newPassword")} hint={t("join.passwordHint")}>
          <Input id={`${id}-new`} type="password" className="h-9 max-w-sm text-ui" autoComplete="new-password" value={password}
            autoFocus aria-describedby={`${id}-new-hint`} onChange={(event) => setPassword(event.target.value)} />
        </Field>
        {shownFailure(failure) === null ? null : <ErrorMessage error={failure} />}
        <div className="flex flex-wrap items-center gap-2">
          <Button type="submit" variant="secondary" aria-busy={running} disabled={running || password === ""}
            disabledReason={password === "" ? t("yourAccount.firstPasswordEmpty") : undefined}>
            {t("yourAccount.firstPasswordSave")}
          </Button>
          <Button type="button" variant="tertiary" onClick={() => {
            setOpen(false);
            setPassword("");
            setFailure(null);
          }}>
            {t("common.cancel")}
          </Button>
        </div>
      </form>
    </>
  );
}

/**
 * Names the browser and system of a session.
 *
 * @param session - the session
 * @param t - the translation function
 * @returns the name, such as "Firefox on Windows"
 */
function deviceName(session: OwnSession, t: TFunction): string {
  if (session.browser === null && session.system === null) {
    return t("yourAccount.unknownDevice");
  }
  if (session.browser === null || session.system === null) {
    return session.browser ?? session.system ?? "";
  }
  return t("yourAccount.device", { browser: session.browser, system: session.system });
}

/**
 * Every browser signed in to the account, this one first; the others can be ended one by one or all at once.
 *
 * @param props - the runner
 * @returns the section
 */
function SessionsSection({ run, running, failed }: SectionProps): ReactElement {
  const { t, i18n } = useTranslation();
  const sessions = useResource(adminKeys.sessions, getOwnSessions);
  const [all, setAll] = useState(false);
  const others = (sessions.data ?? []).filter((session) => !session.current);
  const listed = all ? (sessions.data ?? []) : (sessions.data ?? []).slice(0, SHOWN_SESSIONS);
  const hidden = (sessions.data?.length ?? 0) - listed.length;
  return (
    <Section title={t("yourAccount.sessions")} hint={t("yourAccount.sessionsHint")} count={sessions.data?.length}>
      {sessions.status === "loading" ? <Loading /> : null}
      {sessions.status === "error" ? <ErrorMessage error={sessions.error} onRetry={() => invalidate(adminKeys.sessions)} /> : null}
      {sessions.data === undefined ? null : others.length === 0 ? (
        <p className="text-ui text-text-secondary">{t("yourAccount.noOthers")}</p>
      ) : (
        <Button variant="secondary" className="self-start" aria-busy={running === "sessions"} disabled={running !== null}
          onClick={() => run("sessions", async () => {
            const { ended } = await endOtherSessions();
            toastStore.show({ kind: "info", message: t("yourAccount.othersEnded", { count: ended }) });
          }, () => invalidate(adminKeys.sessions))}>
          {t("yourAccount.endOthers")}
        </Button>
      )}
      {sessions.data === undefined ? null : (
        <PlainList>
          {listed.map((session) => {
            const device = deviceName(session, t);
            return (
              <li key={session.id} className="flex flex-wrap items-center gap-x-3 gap-y-1.5 py-2.5">
                <Monitor aria-hidden className="size-4 shrink-0 text-text-secondary" />
                <div className="flex min-w-0 flex-1 basis-56 flex-col gap-0.5">
                  <span className="text-ui font-medium">
                    {device}
                    {session.current ? <span className="ms-2 font-normal text-text-secondary">{t("yourAccount.thisBrowser")}</span> : null}
                  </span>
                  <span className="text-caption text-muted-foreground">
                    {t("yourAccount.sessionLine", {
                      started: relativeTime(session.startedAt, i18n.language),
                      used: relativeTime(session.lastUsedAt, i18n.language),
                    })}
                  </span>
                </div>
                {session.current ? null : (
                  <Button variant="tertiary" size="sm" disabled={running !== null}
                    aria-label={t("yourAccount.endSessionNamed", { device, started: relativeTime(session.startedAt, i18n.language) })}
                    onClick={() => run(`session:${session.id}`, () => endOwnSession(session.id), () => {
                      invalidate(adminKeys.sessions);
                      toastStore.show({ kind: "info", message: t("yourAccount.sessionEnded") });
                    })}>
                    {t("yourAccount.endSession")}
                  </Button>
                )}
              </li>
            );
          })}
        </PlainList>
      )}
      {hidden > 0 ? (
        <Button variant="tertiary" size="sm" className="self-start" onClick={() => setAll(true)}>
          {t("yourAccount.moreSessions", { count: hidden })}
        </Button>
      ) : null}
      {failed("sessions")}
    </Section>
  );
}

/**
 * The personal API tokens: create one (its text shown once), see when each was last used, revoke one.
 *
 * @remarks
 * Creating a token is sensitive: a token outlives the session that made it, so the server asks for a fresh proof of
 * who is at the keyboard when the last sign-in is a while ago, and never lets a token make another.
 *
 * @param props - the runner
 * @returns the section
 */
function TokensSection({ run, running, failed }: SectionProps): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const tokens = useResource(adminKeys.tokens, getTokens);
  const [name, setName] = useState("");
  const [created, setCreated] = useState<{ name: string; text: string } | null>(null);
  const [question, setQuestion] = useState<{ request: ConfirmDialogRequest; token: ApiToken } | null>(null);
  const { guard, dialog } = useConfirmIdentity();
  const create = (event: FormEvent): void => {
    event.preventDefault();
    run("token", async () => {
      const made = await guard(() => createToken(name.trim()));
      setCreated({ name: made.token.name, text: made.text });
    }, () => {
      setName("");
      invalidate(adminKeys.tokens);
    });
  };
  return (
    <Section title={t("yourAccount.tokens")} hint={t("yourAccount.tokensHint")} count={tokens.data?.length}>
      {created === null ? null : (
        <div className="flex flex-col gap-2 rounded-[10px] bg-foreground/[0.04] p-3">
          <CopyField label={created.name} text={created.text} copyLabel={t("yourAccount.copyToken")} copiedLabel={t("link.copied")} />
          <p className="text-ui text-pretty text-text-secondary">{t("yourAccount.tokenShownOnce")}</p>
        </div>
      )}
      {tokens.status === "loading" ? <Loading /> : null}
      {tokens.status === "error" ? <ErrorMessage error={tokens.error} onRetry={() => invalidate(adminKeys.tokens)} /> : null}
      {tokens.data?.length === 0 ? <Empty title={t("yourAccount.noTokens")} /> : null}
      {tokens.data !== undefined && tokens.data.length > 0 ? (
        <PlainList>
          {tokens.data.map((token) => (
            <li key={token.id} className="flex flex-wrap items-center gap-x-3 gap-y-1.5 py-2.5">
              <div className="flex min-w-0 flex-1 basis-56 flex-col gap-0.5">
                <span className="flex min-w-0 items-baseline gap-2">
                  <span className="truncate text-ui font-medium">{token.name}</span>
                  <code className="text-caption text-muted-foreground">{token.prefix}…</code>
                </span>
                <span className="text-caption text-muted-foreground">
                  {token.lastUsedAt === null
                    ? t("yourAccount.tokenLineUnused", { created: relativeTime(token.createdAt, i18n.language) })
                    : t("yourAccount.tokenLine", { created: relativeTime(token.createdAt, i18n.language), used: relativeTime(token.lastUsedAt, i18n.language) })}
                </span>
              </div>
              <Button variant="destructive-inline" size="sm" disabled={running !== null} aria-label={t("yourAccount.revokeNamed", { name: token.name })}
                onClick={() => setQuestion({
                  token,
                  request: {
                    title: t("yourAccount.revokeTitle", { name: token.name }),
                    consequence: t("yourAccount.revokeText"),
                    confirmLabel: t("yourAccount.revokeConfirm"),
                    destructive: true,
                  },
                })}>
                {t("yourAccount.revoke")}
              </Button>
            </li>
          ))}
        </PlainList>
      ) : null}
      <form className="flex flex-wrap items-end gap-3" onSubmit={create} noValidate>
        <div className="min-w-0 flex-1 basis-64">
          <Field id={`${id}-name`} label={t("yourAccount.tokenName")}>
            <Input id={`${id}-name`} className="h-9 text-ui" placeholder="CI export" autoComplete="off" value={name}
              onChange={(event) => setName(event.target.value)} />
          </Field>
        </div>
        <Button type="submit" variant="secondary" aria-busy={running === "token"} disabled={running !== null || name.trim() === ""}>
          {t("yourAccount.createToken")}
        </Button>
      </form>
      {failed("token")}
      {failed("revoke")}
      {dialog}
      <ConfirmDialog
        request={question?.request ?? null}
        onResolve={(confirmed) => {
          const asked = question;
          setQuestion(null);
          if (confirmed && asked !== null) {
            run("revoke", () => revokeToken(asked.token.id), () => {
              invalidate(adminKeys.tokens);
              toastStore.show({ kind: "info", message: t("yourAccount.revoked", { name: asked.token.name }) });
            });
          }
        }}
      />
    </Section>
  );
}

/** The cache key of the person's switch for the page of what's new. */
export const WHATS_NEW_SETTING_KEY = "/api/v1/me/whats-new";

/**
 * The switch for the page of what's new: whether it opens once after an update with something new for the person's
 * work. When it is off, the start page's quiet line still says what changed, and the changelog keeps everything.
 *
 * @returns the section
 */
export function WhatsNewSection(): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const setting = useResource(WHATS_NEW_SETTING_KEY, getWhatsNewSetting);
  // The box shows the new state at once and stays enabled while it saves, so the focus stays on it; a failed save
  // puts the stored state back and says why.
  const [pending, setPending] = useState<boolean | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const change = (showPage: boolean): void => {
    setPending(showPage);
    setFailure(null);
    setWhatsNewSetting(showPage).then(
      (saved) => setResource(WHATS_NEW_SETTING_KEY, saved),
      (error: unknown) => setFailure(error),
    ).finally(() => setPending((current) => (current === showPage ? null : current)));
  };
  return (
    <Section title={t("news.settingTitle")}>
      {setting.status === "error" && setting.data === undefined ? (
        <ErrorMessage error={setting.error} onRetry={() => invalidate(WHATS_NEW_SETTING_KEY)} />
      ) : setting.data === undefined ? (
        <Loading />
      ) : (
        <div className="flex items-start gap-2.5">
          <Checkbox
            id={`${id}-show`}
            checked={pending ?? setting.data.showPage}
            onCheckedChange={change}
            aria-describedby={`${id}-hint`}
            className="mt-0.5"
          />
          <div className="flex flex-col gap-1">
            <Label htmlFor={`${id}-show`} className="text-ui font-medium">{t("news.settingLabel")}</Label>
            <p id={`${id}-hint`} className="max-w-prose text-ui text-pretty text-text-secondary">
              {t("news.settingHint")}{" "}
              <Link to={changelogPath()} className="rounded-[3px] font-medium text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
                {t("news.settingLink")}
              </Link>
            </p>
          </div>
        </div>
      )}
      {failure === null ? null : <ErrorMessage error={failure} />}
    </Section>
  );
}
