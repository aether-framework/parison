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
 * "Confirm it is you": the small dialog a sensitive action opens when the server wants a fresh proof of who is at
 * the keyboard, and the guard that retries the action once after it.
 *
 * @packageDocumentation
 */

import { Button, Dialog, ErrorMessage, Input, Label, Loading } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { useEffect, useId, useLayoutEffect, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { useLocation, useNavigate, type Location } from "react-router";

import { ApiError } from "@/api/client";
import { confirmWithProvider, getOwnIdentities, providerKeys, readProviderReturn } from "@/api/providers";
import {
  asksToConfirm,
  confirmIdentity,
  confirmPasskeyOptions,
  confirmWithPasskey,
  getSecurity,
  securityKeys,
  type Security,
} from "@/api/security";
import { useInLiveDemo } from "@/components/demo/liveDemoScope";
import { useResource } from "@/data/resource";
import { isCanceled, passkeysSupported, signWithPasskey } from "@/lib/passkeys";
import { leaveFor } from "@/routes/providers/parts";
import { CodeField, QuietNote } from "@/routes/account/security/parts";

/**
 * Thrown by a guarded action when the person closed "Confirm it is you" without confirming; nothing was changed, so
 * a screen shows nothing for it.
 */
export class NotConfirmed extends Error {
  /**
   * Creates the error.
   */
  constructor() {
    super("The person did not confirm who they are");
    this.name = "NotConfirmed";
  }
}

/**
 * Tells whether a failure is worth showing: neither a closed confirmation nor a canceled passkey.
 *
 * @param error - what an action threw
 * @returns the failure, or `null` when it is a quiet one
 */
export function shownFailure(error: unknown): unknown {
  return error instanceof NotConfirmed || isCanceled(error) ? null : error;
}

/** A way to confirm who is at the keyboard; `provider:<key>` signs in again at a connected provider. */
type Way = "passkey" | "password" | "code" | `provider:${string}`;

/**
 * The ways a person can confirm, in the order they are offered: a passkey is one touch, a password is what everyone
 * knows, a connected provider is a sign-in the person already knows (and the only way for an account without a
 * password), a code needs the phone.
 *
 * @example
 * ```ts
 * confirmWays(security, true, ["keycloak"]); // ["passkey", "password", "provider:keycloak", "code"]
 * ```
 *
 * @param security - how the person signs in
 * @param passkeys - whether this browser can use passkeys
 * @param providers - the keys of the turned-on providers the person connected
 * @returns the ways, the first one shown first
 */
export function confirmWays(security: Pick<Security, "password" | "totp" | "passkeys">, passkeys: boolean, providers: readonly string[] = []): Way[] {
  const ways: Way[] = [];
  if (passkeys && security.passkeys.length > 0) {
    ways.push("passkey");
  }
  if (security.password) {
    ways.push("password");
  }
  for (const key of providers) {
    ways.push(`provider:${key}`);
  }
  if (security.totp.enabled) {
    ways.push("code");
  }
  return ways;
}

/** The answer the dialog gives the guard that opened it. */
interface Pending {
  /** Called once the server accepted the proof. */
  readonly resolve: () => void;
  /** Called when the person closed the dialog. */
  readonly reject: (error: NotConfirmed) => void;
  /** The name under which the screen carries the action on after a confirmation through a provider, if it can. */
  readonly resumeAs: string | null;
}

/** The browser-session entry that remembers, across the trip to a provider, what to carry on with on return. */
const RESUME = "parison.confirm.resume";

/** The query parameters a return from a provider adds, which the page drops once it has read them. */
const RETURN_PARAMETERS = ["confirmed", "connected", "provider", "problem"] as const;

/** What a confirmation through a provider left behind for the page it returns to. */
interface Resume {
  /** The path of the page, without its query. */
  readonly path: string;
  /** The provider key. */
  readonly provider: string;
  /** The provider's name, for the sentence after the return. */
  readonly label: string;
  /** The name of the action to carry on with, or `null` when the screen cannot carry one on. */
  readonly action: string | null;
}

/**
 * The page a sign-in through a provider should come back to: this page, with its query but without what an earlier
 * return added.
 *
 * @example
 * ```ts
 * returnPathOf({ pathname: "/server/people", search: "?filter=invited&confirmed=keycloak" }); // "/server/people?filter=invited"
 * ```
 *
 * @param location - the current location
 * @returns the path with its query, to send as the return path
 */
export function returnPathOf(location: Pick<Location, "pathname" | "search">): string {
  const query = new URLSearchParams(location.search);
  for (const name of RETURN_PARAMETERS) {
    query.delete(name);
  }
  const rest = query.toString();
  return rest === "" ? location.pathname : `${location.pathname}?${rest}`;
}

/**
 * Remembers what to carry on with after the trip to a provider.
 *
 * @param resume - what to remember
 */
function rememberResume(resume: Resume): void {
  try {
    sessionStorage.setItem(RESUME, JSON.stringify(resume));
  } catch {
    // Without storage the page comes back without carrying on; the person starts the action again.
  }
}

/**
 * Reads what a confirmation through a provider left for this page, if the page is the one it returns to; it stays
 * until {@link forgetResume}, so the guard that carries the action on can take it even when another guard of the same
 * page looks first.
 *
 * @param path - the path of the page
 * @param provider - the provider the query names
 * @returns what was left, or `null`
 */
function peekResume(path: string, provider: string): Resume | null {
  try {
    const text = sessionStorage.getItem(RESUME);
    if (text === null) {
      return null;
    }
    const resume = JSON.parse(text) as Resume;
    return resume.path === path && resume.provider === provider ? resume : null;
  } catch {
    return null;
  }
}

/**
 * Forgets what a confirmation through a provider left, once a guard has taken it.
 */
function forgetResume(): void {
  try {
    sessionStorage.removeItem(RESUME);
  } catch {
    // Nothing was stored, so nothing is carried on twice.
  }
}

/**
 * Guards sensitive actions: when the server refuses one with `urn:parison:problem:confirm-identity`, the person
 * confirms who they are and the action runs once more.
 *
 * @remarks
 * Place the returned dialog once in the screen. An action the person does not confirm rejects with
 * {@link NotConfirmed}; {@link shownFailure} turns that into nothing to show. A second refusal after confirming is
 * the action's own failure and is not retried again.
 *
 * Confirming through a connected provider leaves the page for the provider, which sends the person back to this same
 * page with `confirmed=<key>` (or `provider=<key>&problem=<reason>` when it refused). An action guarded with a name
 * (`guard(action, "connect:keycloak")`) is carried on with then: the hook calls `onResume` with the name once, and
 * the screen runs the action again, which now needs no confirmation. Without a name the page says that the person
 * confirmed and may start the change again; Your account says it itself.
 *
 * A page with several guards (Your account has one per section) gives each the names it carries on in `resumes`; the
 * guard whose `resumes` accepts the name takes it, whichever guard looks first. Without `resumes` a guard takes every
 * name.
 *
 * Inside a live demo the guard neither reads nor forgets a return, and remembers nothing for one: the demo's copy of
 * a screen renders on the real page, whose own screen carries the action on.
 *
 * @example
 * ```tsx
 * const { guard, dialog } = useConfirmIdentity({ onResume: (name) => name === "recovery" && renewCodes() });
 * const renewCodes = () => guard(() => newRecoveryCodes(), "recovery").catch((error) => setFailure(shownFailure(error)));
 * return <>{button}{dialog}</>;
 * ```
 *
 * @param options - what the screen carries on with after a confirmation through a provider, by the name its guard
 *   gave, and which names this guard carries on (all of them when absent)
 * @returns the guard and the dialog to render
 */
export function useConfirmIdentity(options: { onResume?: (name: string) => void; resumes?: (name: string) => boolean } = {}): {
  guard: <T>(action: () => Promise<T>, resumeAs?: string) => Promise<T>;
  dialog: ReactElement;
} {
  const { t } = useTranslation();
  const location = useLocation();
  const navigate = useNavigate();
  const inDemo = useInLiveDemo();
  const [pending, setPending] = useState<Pending | null>(null);
  const onResume = useRef(options.onResume);
  const resumes = useRef(options.resumes);
  useLayoutEffect(() => {
    onResume.current = options.onResume;
    resumes.current = options.resumes;
  });

  useEffect(() => {
    if (inDemo) {
      // A copy in a live demo never takes the real page's return, nor forgets it: the real screen carries it on.
      return;
    }
    const returned = readProviderReturn(location.search);
    const provider = returned.confirmed ?? returned.provider;
    if (provider === null) {
      return;
    }
    const resume = peekResume(location.pathname, provider);
    if (resume === null) {
      return;
    }
    if (returned.confirmed !== null && resume.action !== null
      && (onResume.current === undefined || !(resumes.current?.(resume.action) ?? true))) {
      // Another guard of this page carries this action on.
      return;
    }
    forgetResume();
    void navigate({ pathname: location.pathname, search: returnPathOf(location).slice(location.pathname.length), hash: location.hash }, { replace: true });
    if (returned.confirmed === null) {
      // The provider refused; nothing is carried on, and Your account explains the reason itself.
      if (location.pathname !== "/account" && returned.problem !== null) {
        toastStore.show({ kind: "error", message: t(`providerProblems.${returned.problem}`, { name: resume.label }) });
      }
      return;
    }
    if (resume.action !== null && onResume.current !== undefined) {
      onResume.current(resume.action);
    } else if (location.pathname !== "/account") {
      toastStore.show({ kind: "success", message: t("confirmProvider.done", { name: resume.label }) });
    }
    // A return is read once, when the page opens.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const guard = async <T,>(action: () => Promise<T>, resumeAs?: string): Promise<T> => {
    try {
      return await action();
    } catch (reason) {
      if (!asksToConfirm(reason)) {
        throw reason;
      }
    }
    await new Promise<void>((resolve, reject) => setPending({ resolve, reject, resumeAs: resumeAs ?? null }));
    return action();
  };
  const dialog = (
    <ConfirmIdentityDialog
      open={pending !== null}
      resumable={pending?.resumeAs != null && options.onResume !== undefined}
      onProvider={(provider) => {
        if (inDemo) {
          return returnPathOf(location);
        }
        rememberResume({ path: location.pathname, provider: provider.key, label: provider.label,
          action: options.onResume === undefined ? null : (pending?.resumeAs ?? null) });
        return returnPathOf(location);
      }}
      onConfirmed={() => {
        pending?.resolve();
        setPending(null);
      }}
      onClose={() => {
        pending?.reject(new NotConfirmed());
        setPending(null);
      }}
    />
  );
  return { guard, dialog };
}

/**
 * The dialog itself: the first way the person has, with the others one click away.
 *
 * @param props - whether it is open, whether the page carries the action on after a provider, what leaving for a
 *   provider does (it returns the page to come back to), and what confirming and closing do
 * @returns the dialog
 */
function ConfirmIdentityDialog({ open, resumable, onProvider, onConfirmed, onClose }: {
  open: boolean;
  resumable: boolean;
  onProvider: (provider: { key: string; label: string }) => string;
  onConfirmed: () => void;
  onClose: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const security = useResource(open ? securityKeys.me : null, getSecurity);
  const identities = useResource(open ? providerKeys.identities : null, getOwnIdentities);
  // Only a provider that can tell a fresh sign-in, for an account with nothing else to confirm with, counts.
  const connected = (identities.data?.connected ?? []).filter((identity) => identity.enabled && identity.confirms);
  const ways = security.data === undefined ? [] : confirmWays(security.data, passkeysSupported(), connected.map((identity) => identity.provider));
  const providerOf = (candidate: Way | null): { key: string; label: string } | null => {
    if (candidate === null || !candidate.startsWith("provider:")) {
      return null;
    }
    const key = candidate.slice("provider:".length);
    return { key, label: connected.find((identity) => identity.provider === key)?.label ?? key };
  };
  const [chosen, setChosen] = useState<Way | null>(null);
  const [password, setPassword] = useState("");
  const [code, setCode] = useState("");
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [canceled, setCanceled] = useState(false);
  const ceremony = useRef<AbortController | null>(null);
  const way = chosen !== null && ways.includes(chosen) ? chosen : (ways[0] ?? null);
  const provider = providerOf(way);

  const reset = (): void => {
    ceremony.current?.abort();
    ceremony.current = null;
    setChosen(null);
    setPassword("");
    setCode("");
    setFailure(null);
    setCanceled(false);
  };
  const run = (proof: () => Promise<void>): void => {
    setFailure(null);
    setCanceled(false);
    setRunning(true);
    proof().then(() => {
      reset();
      onConfirmed();
    }, (reason: unknown) => {
      if (isCanceled(reason)) {
        setCanceled(true);
      } else {
        setFailure(reason instanceof ApiError && reason.status === 401 && reason.detail === null ? new Error(t("confirmIdentity.wrong")) : reason);
      }
    }).finally(() => setRunning(false));
  };
  const submit = (): void => {
    if (way === "password") {
      run(() => confirmIdentity({ password }));
    } else if (way === "code") {
      run(() => confirmIdentity({ code }));
    } else if (provider !== null) {
      run(async () => {
        leaveFor(await confirmWithProvider(provider.key, onProvider(provider)));
        // The page is leaving for the provider; the dialog stays busy until it has.
        await new Promise<never>(() => undefined);
      });
    } else if (way === "passkey") {
      run(async () => {
        const controller = new AbortController();
        ceremony.current = controller;
        await confirmWithPasskey(await signWithPasskey(await confirmPasskeyOptions(), controller.signal));
      });
    }
  };
  const ready = way === "passkey" || provider !== null || (way === "password" && password !== "") || (way === "code" && code.length === 6);
  const confirmLabel = way === "passkey" ? t("confirmIdentity.usePasskey")
    : provider !== null ? t("confirmProvider.button", { name: provider.label }) : t("confirmIdentity.confirm");

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (!next) {
          reset();
          onClose();
        }
      }}
      title={t("confirmIdentity.title")}
      description={t("confirmIdentity.description")}
      size="sm"
      onSubmit={submit}
      footer={(
        <>
          <Button type="button" variant="tertiary" onClick={() => {
            reset();
            onClose();
          }}>{t("common.cancel")}</Button>
          <Button type="submit" aria-busy={running} disabled={running || !ready}>{confirmLabel}</Button>
        </>
      )}
    >
      <div className="flex flex-col gap-3">
        {security.status === "loading" || identities.status === "loading" ? <Loading /> : null}
        {security.status === "error" ? <ErrorMessage error={security.error} /> : null}
        {way === "password" ? (
          <div className="flex flex-col gap-1.5">
            <Label htmlFor={`${id}-password`} className="text-ui font-medium">{t("confirmIdentity.password")}</Label>
            <Input id={`${id}-password`} type="password" className="h-9 text-ui" autoComplete="current-password" value={password}
              onChange={(event) => setPassword(event.target.value)} />
          </div>
        ) : null}
        {way === "code" ? (
          <CodeField id={`${id}-code`} label={t("factors.code")} value={code} onChange={setCode} kind="totp" size="place" />
        ) : null}
        {way === "passkey" ? <p className="text-ui text-pretty text-text-secondary">{t("confirmIdentity.passkeyText")}</p> : null}
        {provider === null ? null : <p className="text-ui text-pretty text-text-secondary">{t(resumable ? "confirmProvider.textResume" : "confirmProvider.text", { name: provider.label })}</p>}
        {canceled ? <QuietNote>{t("factors.canceled")}</QuietNote> : null}
        {failure === null ? null : <ErrorMessage error={failure} />}
        {ways.length > 1 ? (
          <div className="flex flex-col items-start gap-1">
            {ways.filter((other) => other !== way).map((other) => (
              <button key={other} type="button"
                className="-mx-1 rounded-md px-1 py-0.5 text-start text-ui font-medium text-accent-text outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
                onClick={() => {
                ceremony.current?.abort();
                setChosen(other);
                setFailure(null);
                setCanceled(false);
              }}>
                {other.startsWith("provider:")
                  ? t("confirmProvider.switch", { name: providerOf(other)?.label ?? "" })
                  : t(`confirmIdentity.switch.${other}`)}
              </button>
            ))}
          </div>
        ) : null}
      </div>
    </Dialog>
  );
}
