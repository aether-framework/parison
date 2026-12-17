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
 * The screens before login: the first-run setup and the login.
 *
 * @packageDocumentation
 */

import { Button, cn, ErrorMessage, Input, Label, Loading, PrismPane } from "@parison/ui";
import { Check, ChevronRight, CircleAlert, Copy, Eye, EyeOff, Fingerprint, History, TriangleAlert } from "lucide-react";
import { useEffect, useId, useRef, useState, type FormEvent, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Navigate, useLocation, useNavigate } from "react-router";

import { adminKeys, forgotPassword, getSignInOptions } from "@/api/admin";
import { ApiError } from "@/api/client";
import { providerSignInUrl, readProviderReturn } from "@/api/providers";
import { passkeySignInOptions, signInWithPasskey } from "@/api/security";
import { GlassBackground } from "@/components/background/GlassBackground";
import { BrandMark } from "@/components/BrandMark";
import { useResource } from "@/data/resource";
import { LanguageMenu } from "@/components/LanguageMenu";
import { isCanceled, passkeysSupported, signWithPasskey } from "@/lib/passkeys";
import { LegalLinks } from "@/legal/LegalLinks";
import { useDocumentTitle } from "@/lib/title";
import { leaveFor, ProviderButton, ProviderProblemMessage, useMatchedAddress } from "@/routes/providers/parts";
import { loginTarget, type LoginTarget } from "@/routes/account/loginNext";
import { SignInStepCard } from "@/routes/account/security/SignInStep";
import { loginNameOf } from "@/routes/server/People";
import { isLocal } from "@/routes/server/ServerSettings";
import { useSession } from "@/session/session";

/**
 * The frame of the account screens: the glass behind, a scrim over it, the form on a card in the middle, the language
 * switch in the top corner and, on the screens people reach without an account, the legal links in the bottom one.
 *
 * @remarks
 * The screen follows the theme like the rest of Parison: ink glass at night, frosted glass by day. The glass is a
 * moment, not the subject, so a scrim of the page color lies over it and the card sits in the middle of the
 * screen, where the form is the first thing the eye finds. Everything readable lives on glass, never directly on
 * the moving background. Under the card the frame keeps room for the legal links where the window is too narrow for
 * them to stand beside it. The card is prism glass, so the folds behind it bend at its rim.
 *
 * @param props - the title, the introduction, the footer of the card, the form and whether to show the legal links
 * @returns the frame
 */
export function AccountFrame({
  title,
  intro,
  footer,
  children,
  legalLinks = false,
}: {
  title: string;
  intro: string;
  footer: ReactNode;
  children: ReactNode;
  legalLinks?: boolean;
}): ReactElement {
  const { t } = useTranslation();
  useDocumentTitle([title]);
  return (
    <div className="relative isolate min-h-svh overflow-hidden bg-background text-foreground">
      <GlassBackground />
      <div aria-hidden className="pointer-events-none absolute inset-0 bg-background/30" />
      <PrismPane className="absolute top-4 right-4 z-10 rounded-[14px] sm:top-8 sm:right-8">
        <LanguageMenu />
      </PrismPane>
      <main className={cn("relative flex min-h-svh flex-col items-center justify-center px-4 py-20 sm:px-10", legalLinks && "pb-28 sm:pb-32 min-[70rem]:pb-20")}>
        <div className="w-full max-w-[26rem]">
          <PrismPane as="section" stacked aria-labelledby="account-title" className="flex flex-col p-7 sm:p-8">
            <div className="mb-7 flex items-center gap-3">
              <BrandMark className="text-rail-muted" />
              <span className="text-[0.8125rem] leading-5 text-muted-foreground">{t("common.tagline")}</span>
            </div>
            <header className="mb-6 flex flex-col gap-1.5">
              <h1 id="account-title" className="text-2xl leading-8 font-semibold tracking-[-0.015em] text-balance">
                {title}
              </h1>
              <p className="text-sm leading-6 text-muted-foreground text-pretty">{intro}</p>
            </header>
            {children}
            <div className="mt-6 border-t border-foreground/10 pt-4 text-sm leading-6 text-muted-foreground">
              {footer}
            </div>
          </PrismPane>
        </div>
      </main>
      {legalLinks ? <LegalLinks /> : null}
    </div>
  );
}

/**
 * A line that opens its explanation in place, for the one thing a few people need and most never do. The
 * explanation is only mounted while it is open, so what it loads is loaded when someone asks.
 *
 * @param props - the line that opens it and the explanation
 * @returns the disclosure
 */
export function Help({ label, children }: { label: string; children: ReactNode }): ReactElement {
  const [open, setOpen] = useState(false);
  const panel = useId();
  return (
    <div>
      <button
        type="button"
        aria-expanded={open}
        aria-controls={panel}
        onClick={() => setOpen((value) => !value)}
        className={
          "-mx-1 inline-flex items-center gap-1 rounded-md px-1 py-0.5 font-medium text-foreground outline-none "
          + "hover:underline focus-visible:ring-2 focus-visible:ring-ring"
        }
      >
        <ChevronRight
          aria-hidden
          className={cn("size-4 transition-transform rtl:-scale-x-100", open && "rotate-90 rtl:rotate-90")}
        />
        {label}
      </button>
      <div id={panel} hidden={!open} className="mt-2 ps-5 text-pretty">
        {open ? children : null}
      </div>
    </div>
  );
}

/**
 * A labeled text field of an account form; a password field has a button that shows or hides what was typed, and a
 * field with a hint says beneath it what the value is for.
 *
 * @param props - the id, the label, the value, how to change it, an optional hint, whether it is required (by
 *   default it is), whether the value is a machine name set in the mono figures, the field's input properties, and
 *   what is wrong with the value, shown under the field and read with it
 * @returns the field
 */
export function Field({
  id,
  label,
  value,
  onChange,
  type = "text",
  autoComplete,
  hint,
  required = true,
  mono = false,
  error = null,
}: {
  id: string;
  label: string;
  value: string;
  onChange: (value: string) => void;
  type?: string;
  autoComplete: string;
  hint?: string;
  required?: boolean;
  mono?: boolean;
  error?: string | null;
}): ReactElement {
  const { t } = useTranslation();
  const [revealed, setRevealed] = useState(false);
  const secret = type === "password";
  return (
    <div className="flex flex-col gap-2">
      <Label htmlFor={id} className="text-[0.8125rem] text-foreground">
        {label}
      </Label>
      <div className="relative">
        <Input
          className={cn("h-11 rounded-[12px] bg-background/45 px-3.5", secret && "pr-12", mono && "font-mono")}
          id={id}
          name={id}
          type={secret && revealed ? "text" : type}
          autoComplete={autoComplete}
          autoCapitalize={secret ? "off" : undefined}
          spellCheck={secret ? false : undefined}
          required={required}
          aria-invalid={error === null ? undefined : true}
          aria-describedby={[error === null ? null : `${id}-error`, hint === undefined ? null : `${id}-hint`].filter((part) => part !== null).join(" ") || undefined}
          value={value}
          onChange={(event) => onChange(event.target.value)}
        />
        {secret ? (
          <button
            type="button"
            aria-controls={id}
            aria-pressed={revealed}
            aria-label={revealed ? t("common.hidePassword") : t("common.showPassword")}
            title={revealed ? t("common.hidePassword") : t("common.showPassword")}
            onClick={() => setRevealed((value) => !value)}
            className={
              "absolute top-1/2 right-1.5 inline-flex size-9 -translate-y-1/2 items-center justify-center rounded-[9px] "
              + "text-muted-foreground outline-none transition-colors hover:bg-foreground/10 hover:text-foreground "
              + "focus-visible:ring-2 focus-visible:ring-ring"
            }
          >
            {revealed ? <EyeOff aria-hidden className="size-[18px]" /> : <Eye aria-hidden className="size-[18px]" />}
          </button>
        ) : null}
      </div>
      {error === null ? null : (
        <p id={`${id}-error`} className="flex gap-1.5 text-[0.8125rem] leading-5 text-state-problem-text text-pretty">
          <CircleAlert aria-hidden className="mt-0.5 size-4 shrink-0" />
          {error}
        </p>
      )}
      {hint === undefined ? null : (
        <p id={`${id}-hint`} className="text-[0.8125rem] leading-5 text-muted-foreground text-pretty">
          {hint}
        </p>
      )}
    </div>
  );
}

/** A login name the server accepts: 3 to 32 lower-case letters, digits, `.`, `_` and `-`, starting with a letter or digit. */
const LOGIN_NAME = /^[a-z0-9][a-z0-9._-]{2,31}$/;

/** The fewest characters of a password the server accepts. */
const PASSWORD_MIN = 12;

/**
 * Checks the setup form before it is sent, so each problem stands at its field in the person's language.
 *
 * @param values - the display name, login name and password as typed
 * @returns the problem of each field that has one, by field id, in the order of the form
 */
export function setupProblems(values: { displayName: string; username: string; password: string }): Partial<Record<"displayName" | "username" | "password", "missing" | "invalid" | "short">> {
  const problems: Partial<Record<"displayName" | "username" | "password", "missing" | "invalid" | "short">> = {};
  if (values.displayName.trim() === "") {
    problems.displayName = "missing";
  }
  if (!LOGIN_NAME.test(values.username)) {
    problems.username = values.username === "" ? "missing" : "invalid";
  }
  if ([...values.password].length < PASSWORD_MIN) {
    problems.password = values.password === "" ? "missing" : "short";
  }
  return problems;
}

/**
 * Runs a form submission and keeps its failure for display.
 *
 * @param action - what the form does
 * @returns the submit handler, whether it is running and the last failure
 */
export function useSubmit(action: () => Promise<void>): {
  submit: (event: FormEvent<HTMLFormElement>) => void;
  running: boolean;
  failure: unknown;
} {
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const submit = (event: FormEvent<HTMLFormElement>): void => {
    event.preventDefault();
    setFailure(null);
    setRunning(true);
    action()
      .catch((reason: unknown) => setFailure(reason))
      .finally(() => setRunning(false));
  };
  return { submit, running, failure };
}

/**
 * The command that brings a locked-out administrator back in, shown once after the setup, with a way to copy it.
 *
 * @remarks
 * Copying uses the clipboard where the browser allows it; where it does not (a plain-HTTP address, a refused
 * permission), the command is selected instead, so the person copies it with the keyboard. Either way the command
 * stays on screen until the person continues.
 *
 * @param props - the command and what continuing does
 * @returns the recovery step
 */
function RecoveryStep({ command, onContinue }: { command: string; onContinue: () => void }): ReactElement {
  const { t } = useTranslation();
  const [copied, setCopied] = useState<"no" | "yes" | "failed">("no");
  const codeId = useId();
  const copy = (): void => {
    const select = (): void => {
      const node = document.getElementById(codeId);
      const selection = window.getSelection();
      if (node !== null && selection !== null) {
        selection.selectAllChildren(node);
      }
    };
    const failed = (): void => {
      select();
      setCopied("failed");
    };
    if (navigator.clipboard === undefined) {
      failed();
      return;
    }
    navigator.clipboard.writeText(command).then(() => setCopied("yes"), failed);
  };
  return (
    <AccountFrame title={t("recovery.title")} intro={t("recovery.intro")} footer={<p>{t("recovery.note")}</p>}>
      <div className="flex flex-col gap-4">
        <p className="text-sm leading-6 text-foreground text-pretty">{t("recovery.stop")}</p>
        <div className="flex flex-col gap-2">
          <span id={`${codeId}-label`} className="text-[0.8125rem] font-medium leading-5 text-foreground">
            {t("recovery.command")}
          </span>
          <div className="flex items-stretch gap-2 rounded-[12px] border border-foreground/15 bg-background/45 p-1.5">
            <code
              id={codeId}
              aria-labelledby={`${codeId}-label`}
              className="min-w-0 flex-1 self-center px-2 py-1 font-mono text-[0.8125rem] leading-5 break-all select-all"
            >
              {command}
            </code>
            <Button type="button" variant="ghost" size="sm" className="h-9 shrink-0 rounded-[9px]" onClick={copy}>
              {copied === "yes" ? <Check aria-hidden className="size-4" /> : <Copy aria-hidden className="size-4" />}
              {copied === "yes" ? t("recovery.copied") : t("recovery.copy")}
            </Button>
          </div>
          <p aria-live="polite" className={copied === "failed" ? "text-[0.8125rem] leading-5 text-foreground text-pretty" : "sr-only"}>
            {copied === "yes" ? t("recovery.copied") : copied === "failed" ? t("recovery.copyFailed") : ""}
          </p>
        </div>
        <Button type="button" size="lg" className="mt-2 h-11 w-full rounded-[12px] font-semibold" onClick={onContinue}>
          {t("recovery.continue")}
        </Button>
      </div>
    </AccountFrame>
  );
}

/**
 * The first-run setup: creates the first administrator with the server's address, logs in, and then shows the
 * recovery command once before Parison opens.
 *
 * @returns the screen, or a redirect once the server is set up
 */
export function SetupScreen(): ReactElement {
  const { t } = useTranslation();
  const session = useSession();
  const navigate = useNavigate();
  const [typedUsername, setUsername] = useState<string | null>(null);
  const [displayName, setDisplayName] = useState("");
  const [password, setPassword] = useState("");
  const [publicUrl, setPublicUrl] = useState(() => window.location.origin);
  // The login name follows the display name until the person types one of their own.
  const username = typedUsername ?? loginNameOf(displayName);
  const local = isLocal(publicUrl);
  const [recovery, setRecovery] = useState<string | null>(null);
  const [checked, setChecked] = useState(false);
  const problems = checked ? setupProblems({ displayName, username, password }) : {};
  const problemText = (field: "displayName" | "username" | "password"): string | null => {
    const problem = problems[field];
    return problem === undefined ? null : t(`setup.problems.${field}.${problem}`);
  };
  const { submit: send, running, failure } = useSubmit(async () => {
    const address = publicUrl.trim();
    setRecovery(await session.completeSetup({
      username, displayName, password, ...(address === "" ? {} : { publicUrl: address }),
    }));
  });

  // Each problem stands at its field, and the first field with one takes the focus; only a form without any is sent.
  const submit = (event: FormEvent<HTMLFormElement>): void => {
    const found = setupProblems({ displayName, username, password });
    const first = (["displayName", "username", "password"] as const).find((field) => found[field] !== undefined);
    if (first !== undefined) {
      event.preventDefault();
      setChecked(true);
      document.getElementById(first)?.focus();
      return;
    }
    send(event);
  };

  if (recovery !== null) {
    return <RecoveryStep command={recovery} onContinue={() => void navigate("/", { replace: true })} />;
  }
  if (session.state.kind === "loading") {
    return <Loading />;
  }
  if (session.state.kind !== "setup" && !running) {
    return <Navigate to="/" replace />;
  }
  return (
    <AccountFrame title={t("setup.title")} intro={t("setup.intro")} footer={<p>{t("setup.note")}</p>}>
      <form className="flex flex-col gap-4" onSubmit={submit} noValidate>
        <Field id="displayName" label={t("setup.displayName")} value={displayName} onChange={setDisplayName}
          autoComplete="name" hint={t("setup.displayNameHint")} error={problemText("displayName")} />
        <Field id="username" label={t("setup.username")} value={username} onChange={setUsername}
          autoComplete="username" hint={t("setup.usernameHint")} mono error={problemText("username")} />
        <Field id="password" type="password" label={t("setup.password")} value={password} onChange={setPassword}
          autoComplete="new-password" hint={t("setup.passwordHint")} error={problemText("password")} />
        <Field id="publicUrl" type="url" label={t("setup.publicUrl")} value={publicUrl} onChange={setPublicUrl}
          autoComplete="url" hint={t("setup.publicUrlHint")} />
        {local ? (
          <p className="-mt-2 flex gap-2 text-[0.8125rem] leading-5 text-state-outdated-text text-pretty">
            <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0" />
            {t("setup.publicUrlLocal")}
          </p>
        ) : null}
        {failure === null ? null : <ErrorMessage error={failure} />}
        <Button type="submit" size="lg" className="mt-2 h-11 w-full rounded-[12px] font-semibold" disabled={running}>
          {t("setup.submit")}
        </Button>
      </form>
    </AccountFrame>
  );
}

/**
 * The login; after it the user returns to the page that asked for it.
 *
 * @remarks
 * When the server asks for a second step after the password, the same card asks for it; a reload while the step is
 * pending comes back to it. A step the server ended (it expired, or saw too many wrong codes) returns to the
 * password with the server's sentence. Where the server offers passkeys and the browser has them, a secondary button
 * signs in with a passkey alone, without a login name.
 *
 * The providers the server has turned on come first, one button each; pressing one sends the whole page to the
 * provider, which sends it back here with `?provider=…&problem=…` when it refused, and the reason is shown above
 * the buttons. The password form always stays, because administrators keep their password. When the provider's
 * verified address belongs to an account here (`link-existing`), the person signs in with the password and then
 * lands on Your account to connect the provider.
 *
 * The page that asked for the login is the shell's router state or, from the server, `?next=` in the address
 * ({@link loginTarget}); only paths on this server count. An agent's authorization request that sent a signed-out
 * person here is opened again as a whole page after signing in, so the sign-in of the agent continues.
 *
 * @returns the screen, or a redirect if the user is logged in or the server needs its setup
 */
export function LoginScreen(): ReactElement {
  const { t } = useTranslation();
  const session = useSession();
  const navigate = useNavigate();
  const location = useLocation();
  const returned = readProviderReturn(location.search);
  const options = useResource(adminKeys.signIn, getSignInOptions);
  const providers = (options.data?.methods ?? []).filter((method) => method.kind === "PROVIDER");
  const providerName = providers.find((method) => method.id === returned.provider)?.label ?? t("providerSignIn.theProvider");
  const matched = useMatchedAddress(returned.provider, returned.problem, location.search);
  // An account with the provider's verified address signs in with its password first, then connects the provider.
  const target: LoginTarget = returned.problem === "link-existing" && returned.provider !== null
    ? { path: `/account?connect=${encodeURIComponent(returned.provider)}`, wholePage: false }
    : loginTarget(location.search, (location.state as { next?: string } | null)?.next);
  const next = target.path;
  // A server path is left as a whole page, once, whether the sign-in finished here or the session already had one.
  const left = useRef(false);
  const leaveForTarget = (): void => {
    if (!left.current) {
      left.current = true;
      leaveFor(target.path);
    }
  };
  const signedIn = session.state.kind === "user";
  useEffect(() => {
    if (signedIn && target.wholePage && !left.current) {
      left.current = true;
      leaveFor(target.path);
    }
  }, [signedIn, target.wholePage, target.path]);
  const [leaving, setLeaving] = useState<string | null>(null);
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [ended, setEnded] = useState<string | null>(null);
  const { submit, running, failure } = useSubmit(async () => {
    setEnded(null);
    let reached: "user" | "step";
    try {
      reached = await session.logIn(username, password);
    } catch (reason) {
      // A refused login is the one refusal every user meets; it gets the shell's own words in every language.
      throw reason instanceof ApiError && reason.status === 401 ? new Error(t("login.failed")) : reason;
    }
    setPassword("");
    if (reached !== "step") {
      if (target.wholePage) {
        leaveForTarget();
      } else {
        await navigate(next, { replace: true });
      }
    }
  });

  if (session.state.kind === "loading") {
    return <Loading />;
  }
  if (session.state.kind === "setup") {
    return <Navigate to="/setup" replace />;
  }
  if (session.state.kind === "user") {
    return target.wholePage ? <Loading /> : <Navigate to={next} replace />;
  }
  if (session.state.kind === "step") {
    return <SignInStepCard step={session.state.step} onEnded={setEnded} />;
  }
  return (
    <AccountFrame legalLinks title={t("login.title")} intro={providers.length === 0 ? t("login.intro") : t("providerSignIn.intro")}
      footer={(
        <div className="flex flex-col gap-2">
          <Help label={t("forgot.label")}>
            <ForgotPassword />
          </Help>
          <Help label={t("login.help")}>
            <p>{t("login.noAccount")}</p>
          </Help>
        </div>
      )}>
      {returned.problem === null ? null : (
        <div className="mb-4">
          <ProviderProblemMessage problem={returned.problem} name={providerName} email={matched} />
        </div>
      )}
      {providers.length === 0 ? null : (
        <div className="flex flex-col gap-2">
          <ul aria-label={t("providerSignIn.list")} className="flex flex-col gap-2">
            {providers.map((method) => (
              <li key={method.id}>
                <ProviderButton card icon={method.icon}
                  text={t(leaving === method.id ? "providerSignIn.leaving" : "providerSignIn.button", { name: method.label })}
                  running={leaving === method.id} disabled={leaving !== null} onClick={() => {
                    setLeaving(method.id);
                    // An agent's sign-in that sent the person here continues after the provider's sign-in too.
                    leaveFor(target.wholePage
                      ? `${providerSignInUrl(method.id)}?next=${encodeURIComponent(target.path)}`
                      : providerSignInUrl(method.id));
                  }} />
              </li>
            ))}
          </ul>
          <p className="my-3 flex items-center gap-3 text-caption text-muted-foreground">
            <span aria-hidden className="h-px flex-1 bg-foreground/15" />
            {t("providerSignIn.orPassword")}
            <span aria-hidden className="h-px flex-1 bg-foreground/15" />
          </p>
        </div>
      )}
      <form className="flex flex-col gap-4" onSubmit={submit} noValidate>
        {ended === null ? null : (
          <p role="status" className="flex items-start gap-2 text-[0.8125rem] leading-5 text-pretty text-state-outdated-text">
            <History aria-hidden className="mt-0.5 size-4 shrink-0" />
            {ended}
          </p>
        )}
        <Field id="username" label={t("login.username")} value={username} onChange={setUsername}
          autoComplete="username" />
        <Field id="password" type="password" label={t("login.password")} value={password} onChange={setPassword}
          autoComplete="current-password" />
        {failure === null ? null : <ErrorMessage error={failure} />}
        <Button type="submit" size="lg" className="mt-2 h-11 w-full rounded-[12px] font-semibold" disabled={running}>
          {t("login.submit")}
        </Button>
      </form>
      <PasskeySignIn onSignedIn={() => {
        if (target.wholePage) {
          leaveForTarget();
        } else {
          void navigate(next, { replace: true });
        }
      }} />
    </AccountFrame>
  );
}

/**
 * Signs in with a passkey alone, without a login name, where the server offers passkeys and the browser has them.
 *
 * @remarks
 * The browser shows the passkeys it holds for this server and the person picks one. Closing the browser's dialog is
 * a quiet "canceled", not an error.
 *
 * @param props - what happens once the person is signed in
 * @returns the button, or nothing
 */
function PasskeySignIn({ onSignedIn }: { onSignedIn: () => void }): ReactElement | null {
  const { t } = useTranslation();
  const session = useSession();
  const options = useResource(adminKeys.signIn, getSignInOptions);
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [canceled, setCanceled] = useState(false);
  if (!passkeysSupported() || !(options.data?.methods.some((method) => method.kind === "PASSKEY") ?? false)) {
    return null;
  }
  const signIn = (): void => {
    setFailure(null);
    setCanceled(false);
    setRunning(true);
    (async () => {
      session.signedIn(await signInWithPasskey(await signWithPasskey(await passkeySignInOptions())));
      onSignedIn();
    })().catch((reason: unknown) => {
      if (isCanceled(reason)) {
        setCanceled(true);
      } else {
        setFailure(reason instanceof ApiError && reason.status === 401 && reason.detail === null ? new Error(t("passkeySignIn.failed")) : reason);
      }
    }).finally(() => setRunning(false));
  };
  return (
    <div className="mt-3 flex flex-col gap-3">
      <Button type="button" variant="secondary" size="lg" className="h-11 w-full rounded-[12px]" aria-busy={running} disabled={running} onClick={signIn}>
        <Fingerprint aria-hidden className="size-4" />
        {t("passkeySignIn.button")}
      </Button>
      {canceled ? <p role="status" className="text-[0.8125rem] leading-5 text-muted-foreground">{t("passkeySignIn.canceled")}</p> : null}
      {failure === null ? null : <ErrorMessage error={failure} />}
    </div>
  );
}

/**
 * What a person who forgot their password does: asks for a reset link by email where the server sends email, or is
 * told to ask an administrator where it does not.
 *
 * @remarks
 * The answer after sending is the same whether or not the account exists, as the server's is; it never says whether
 * the name was right.
 *
 * @returns the explanation, and the form when email resets are possible
 */
function ForgotPassword(): ReactElement {
  const { t, i18n } = useTranslation();
  const options = useResource(adminKeys.signIn, getSignInOptions);
  const [login, setLogin] = useState("");
  const [sent, setSent] = useState(false);
  const { submit, running, failure } = useSubmit(async () => {
    await forgotPassword(login.trim(), i18n.language);
    setSent(true);
  });
  if (options.data === undefined) {
    return options.status === "error" ? <p>{t("forgot.byAdmin")}</p> : <Loading />;
  }
  if (!options.data.resetByEmail) {
    return <p>{t("forgot.byAdmin")}</p>;
  }
  if (sent) {
    return <p role="status">{t("forgot.sent")}</p>;
  }
  return (
    <form className="flex flex-col gap-3" onSubmit={submit} noValidate>
      <p>{t("forgot.byEmailIntro")}</p>
      <Field id="forgot-login" label={t("forgot.login")} value={login} onChange={setLogin} autoComplete="username" />
      {failure === null ? null : <ErrorMessage error={failure} />}
      <Button type="submit" variant="secondary" className="h-10 self-start rounded-[10px]" disabled={running || login.trim() === ""}>
        {t("forgot.send")}
      </Button>
    </form>
  );
}
