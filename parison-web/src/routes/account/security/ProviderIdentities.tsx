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
 * The section of Your account that lists the provider accounts a person signs in with, and connects or disconnects
 * them.
 *
 * @packageDocumentation
 */

import { Button, ConfirmDialog, ErrorMessage, Loading, relativeTime, type ConfirmDialogRequest } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { CircleCheck, Info } from "lucide-react";
import { useEffect, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { useLocation, useNavigate } from "react-router";

import {
  connectIdentity,
  disconnectIdentity,
  getOwnIdentities,
  providerKeys,
  readProviderReturn,
  type OwnIdentity,
  type ProviderProblem,
} from "@/api/providers";
import { securityKeys } from "@/api/security";
import { useInLiveDemo } from "@/components/demo/liveDemoScope";
import { invalidate, useResource } from "@/data/resource";
import { PlainList, Section } from "@/routes/project/places/parts";
import { leaveFor, ProviderIcon, ProviderProblemMessage } from "@/routes/providers/parts";
import { returnPathOf, shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";

/** What a sign-in through a provider that came back to Your account says, kept after the query is cleared. */
export interface IdentityNotice {
  /** The provider just connected. */
  readonly connected: string | null;
  /** The provider the person just confirmed who they are with. */
  readonly confirmed: string | null;
  /** The provider to connect next, after signing in with the password to an account that has its address. */
  readonly connect: string | null;
  /** Why the connection or confirmation was refused, with its provider. */
  readonly problem: { readonly provider: string | null; readonly reason: ProviderProblem } | null;
}

/**
 * Reads what the query of Your account says about a sign-in through a provider that just came back to it.
 *
 * @example
 * ```ts
 * identityNoticeOf("?connected=keycloak").connected; // "keycloak"
 * identityNoticeOf("?connect=keycloak").connect;     // "keycloak"
 * ```
 *
 * @param search - the query
 * @returns the notice; every field `null` when the query says nothing
 */
export function identityNoticeOf(search: string): IdentityNotice {
  const returned = readProviderReturn(search);
  const connect = new URLSearchParams(search).get("connect");
  return {
    connected: returned.connected,
    confirmed: returned.confirmed,
    connect: connect === null || connect === "" ? null : connect,
    problem: returned.problem === null ? null : { provider: returned.provider, reason: returned.problem },
  };
}

/**
 * Tells whether a notice says anything.
 *
 * @param notice - the notice
 * @returns whether one of its fields is set
 */
function speaks(notice: IdentityNotice): boolean {
  return notice.connected !== null || notice.confirmed !== null || notice.connect !== null || notice.problem !== null;
}

/**
 * "Sign in with another account": the provider accounts the person connected, each with how they are called there
 * and when they last signed in with it, and a button for each provider they may still connect.
 *
 * @remarks
 * Connecting and disconnecting may ask the person to confirm who they are first; a confirmation through a provider
 * comes back here and carries the connection or disconnection on. Connecting leaves the page for the provider, which
 * sends the person back here with `?connected=<key>`, or `?provider=<key>&problem=<reason>` when it refused; the
 * section says so once and clears the query. An account that is the person's only way to sign in cannot
 * be disconnected, and the section says what to do instead of offering it. After a guided linking (the sign-in page
 * sends the person here with `?connect=<key>`) the provider's button is the page's one primary action. With no
 * provider turned on and nothing connected, the section is left out.
 *
 * @returns the section, or nothing
 */
export function ProviderIdentities(): ReactElement | null {
  const { t } = useTranslation();
  const location = useLocation();
  const navigate = useNavigate();
  const identities = useResource(providerKeys.identities, getOwnIdentities);
  // The action a confirmation through a provider asked for, carried on once the accounts are known.
  const resumed = useRef<string | null>(null);
  const { guard, dialog } = useConfirmIdentity({
    onResume: (name) => {
      if (identities.data === undefined) {
        resumed.current = name;
      } else {
        carryOn(name);
      }
    },
    resumes: (name) => name.startsWith("connect:") || name.startsWith("disconnect:"),
  });
  // A copy in a live demo leaves the real page's query to the real section: it neither speaks of it nor clears it.
  const inDemo = useInLiveDemo();
  const [notice] = useState(() => identityNoticeOf(inDemo ? "" : location.search));
  const [running, setRunning] = useState<string | null>(null);
  const [failure, setFailure] = useState<{ key: string; error: unknown } | null>(null);
  const [question, setQuestion] = useState<{ request: ConfirmDialogRequest; identity: OwnIdentity } | null>(null);

  useEffect(() => {
    if (!inDemo && location.search !== "" && speaks(notice)) {
      void navigate({ pathname: location.pathname, hash: location.hash }, { replace: true });
    }
    // The query is read once, when the page opens.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const data = identities.data;
  useEffect(() => {
    const name = resumed.current;
    if (name === null || data === undefined) {
      return;
    }
    resumed.current = null;
    carryOn(name);
    // Runs when the accounts become known, for an action that waited for them.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [data]);
  const labelOf = (key: string | null): string => {
    if (key === null) {
      return t("providerSignIn.theProvider");
    }
    return data?.connected.find((identity) => identity.provider === key)?.label
      ?? data?.available.find((provider) => provider.provider === key)?.label
      ?? t("providerSignIn.theProvider");
  };
  if (data !== undefined && data.connected.length === 0 && data.available.length === 0 && !speaks(notice)) {
    return null;
  }

  function carryOn(name: string): void {
    const [kind, key = ""] = name.split(":", 2);
    if (kind === "connect") {
      connect(key);
    } else if (kind === "disconnect") {
      const identity = identities.data?.connected.find((connected) => connected.provider === key);
      if (identity !== undefined) {
        disconnect(identity);
      }
    }
  }
  function connect(key: string): void {
    setFailure(null);
    setRunning(`connect:${key}`);
    guard(() => connectIdentity(key, returnPathOf(location)), `connect:${key}`).then(leaveFor, (error: unknown) => {
      setRunning(null);
      const shown = shownFailure(error);
      if (shown !== null) {
        setFailure({ key: `connect:${key}`, error: shown });
      }
    });
  }
  function disconnect(identity: OwnIdentity): void {
    setFailure(null);
    setRunning(`disconnect:${identity.provider}`);
    guard(() => disconnectIdentity(identity.provider), `disconnect:${identity.provider}`).then(() => {
      invalidate(providerKeys.identities);
      invalidate(securityKeys.me);
      toastStore.show({ kind: "info", message: t("identities.disconnected", { name: identity.label }) });
    }, (error: unknown) => {
      const shown = shownFailure(error);
      if (shown !== null) {
        setFailure({ key: `disconnect:${identity.provider}`, error: shown });
      }
    }).finally(() => setRunning(null));
  }
  const failed = (key: string): ReactElement | null => (failure?.key === key ? <ErrorMessage error={failure.error} /> : null);
  const busy = running !== null;
  const nudged = notice.connect;

  return (
    <Section title={t("identities.title")} hint={t("identities.hint")}>
      {notice.connected === null ? null : (
        <p role="status" className="flex items-start gap-2 text-ui text-pretty">
          <CircleCheck aria-hidden className="mt-0.5 size-4 shrink-0 text-state-done-text" />
          {t("identities.justConnected", { name: labelOf(notice.connected) })}
        </p>
      )}
      {notice.confirmed === null ? null : (
        <p role="status" className="flex items-start gap-2 text-ui text-pretty">
          <CircleCheck aria-hidden className="mt-0.5 size-4 shrink-0 text-state-done-text" />
          {t("identities.justConfirmed", { name: labelOf(notice.confirmed) })}
        </p>
      )}
      {nudged === null || data?.available.every((provider) => provider.provider !== nudged) === true ? null : (
        <p role="status" className="flex items-start gap-2 text-ui text-pretty">
          <Info aria-hidden className="mt-0.5 size-4 shrink-0 text-text-secondary" />
          {t("identities.connectNow", { name: labelOf(nudged) })}
        </p>
      )}
      {notice.problem === null ? null : <ProviderProblemMessage problem={notice.problem.reason} name={labelOf(notice.problem.provider)} />}
      {identities.status === "loading" ? <Loading /> : null}
      {identities.status === "error" ? <ErrorMessage error={identities.error} onRetry={() => invalidate(providerKeys.identities)} /> : null}
      {data === undefined || (data.connected.length === 0 && data.available.length === 0) ? null : (
        <PlainList>
          {data.connected.map((identity) => (
            <ConnectedRow key={identity.provider} identity={identity} busy={busy} failed={failed(`disconnect:${identity.provider}`)}
              onDisconnect={() => setQuestion({
                identity,
                request: {
                  title: t("identities.disconnectTitle", { name: identity.label }),
                  consequence: t("identities.disconnectText", { name: identity.label }),
                  confirmLabel: t("identities.disconnectConfirm"),
                  destructive: true,
                },
              })} />
          ))}
          {data.available.map((provider) => {
            const key = `connect:${provider.provider}`;
            return (
              <li key={provider.provider} className="flex flex-col gap-2 py-3">
                <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5">
                  <ProviderIcon name={provider.icon} className="size-4 shrink-0 text-text-secondary" />
                  <span className="min-w-0 flex-1 basis-40 text-ui font-medium">{provider.label}</span>
                  <Button variant={nudged === provider.provider ? "primary" : "secondary"} size="sm" className="ms-auto"
                    aria-busy={running === key} disabled={busy} onClick={() => connect(provider.provider)}>
                    {running === key ? t("providerSignIn.leaving", { name: provider.label }) : t("identities.connect", { name: provider.label })}
                  </Button>
                </div>
                {failed(key)}
              </li>
            );
          })}
        </PlainList>
      )}
      {dialog}
      <ConfirmDialog
        request={question?.request ?? null}
        onResolve={(confirmed) => {
          const asked = question;
          setQuestion(null);
          if (confirmed && asked !== null) {
            disconnect(asked.identity);
          }
        }}
      />
    </Section>
  );
}

/**
 * One connected provider account: the provider, how the person is called there, when it was connected and last used,
 * and disconnecting it, or why that is not offered.
 *
 * @param props - the account, whether a change runs, its failure, and what disconnecting does
 * @returns the row
 */
function ConnectedRow({ identity, busy, failed, onDisconnect }: {
  identity: OwnIdentity;
  busy: boolean;
  failed: ReactElement | null;
  onDisconnect: () => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const linked = relativeTime(identity.linkedAt, i18n.language);
  return (
    <li className="flex flex-col gap-2 py-3">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5">
        <ProviderIcon name={identity.icon} className="size-4 shrink-0 text-text-secondary" />
        <div className="flex min-w-0 flex-1 basis-48 flex-col gap-0.5">
          <span className="text-ui font-medium">{identity.label}</span>
          <span className="text-ui text-pretty text-text-secondary">
            {identity.name === null ? t("identities.connected") : t("identities.connectedAs", { name: identity.name })}
          </span>
          <span className="text-caption text-muted-foreground">
            {identity.lastSignInAt === null
              ? t("identities.lineNeverUsed", { linked })
              : t("identities.line", { linked, used: relativeTime(identity.lastSignInAt, i18n.language) })}
          </span>
        </div>
        {identity.onlyWay ? null : (
          <Button variant="destructive-inline" size="sm" className="ms-auto" disabled={busy}
            aria-label={t("identities.disconnectNamed", { name: identity.label })} onClick={onDisconnect}>
            {t("identities.disconnect")}
          </Button>
        )}
      </div>
      <div className="flex flex-col gap-1.5 ps-7">
        {identity.enabled ? null : <p className="text-ui text-pretty text-text-secondary">{t("identities.off")}</p>}
        {identity.onlyWay ? <p className="text-ui text-pretty text-text-secondary">{t("identities.onlyWay")}</p> : null}
        {failed}
      </div>
    </li>
  );
}
