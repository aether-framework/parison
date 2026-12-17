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
 * The test sign-in of a provider: the administrator signs in at the provider with their own account, in a window of
 * its own, and sees what the provider told Parison and what a real sign-in would do.
 *
 * @packageDocumentation
 */

import { Button, ErrorMessage, Loading, relativeTime } from "@parison/ui";
import { BadgeCheck, CircleCheck, CircleSlash, FlaskConical, Info, TriangleAlert, UsersRound, type LucideIcon } from "lucide-react";
import { useEffect, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { useLocation } from "react-router";

import {
  providerKeys,
  providerProblemOf,
  readProviderReturn,
  readProviderTest,
  startProviderTest,
  type Provider,
  type ProviderTestResult,
  type TestOutcome,
} from "@/api/providers";
import { invalidate, setResource, useResource } from "@/data/resource";
import { Section } from "@/routes/project/places/parts";
import { leaveFor, ProviderProblemMessage } from "@/routes/providers/parts";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";

/** The channel on which the window of a test tells the provider's page what came back. */
const CHANNEL = "parison.provider-test";

/** The mark the window of a test keeps, so it knows to hand the result over and close. */
const POPUP_MARK = "parison.provider-test.popup";

/** The name of the window a test opens. */
const POPUP_NAME = "parison-provider-test";

/** A result a test window hands over. */
interface Handover {
  /** The provider key. */
  readonly key: string;
  /** What came back. */
  readonly result: ProviderTestResult;
}

/**
 * Tells whether this window was opened for a test, and forgets it.
 *
 * @returns whether it was
 */
function takePopupMark(): boolean {
  try {
    const marked = sessionStorage.getItem(POPUP_MARK) !== null;
    sessionStorage.removeItem(POPUP_MARK);
    return marked;
  } catch {
    return false;
  }
}

/**
 * Opens a channel to the other windows of this server, where the browser has one.
 *
 * @returns the channel, or `null`
 */
function channel(): BroadcastChannel | null {
  return typeof BroadcastChannel === "undefined" ? null : new BroadcastChannel(CHANNEL);
}

/**
 * The page a test window opens first, at `/server/sign-in/<key>?test=start`: it marks the window as the test's,
 * then goes on to the provider. Starting a test is sensitive, so when the administrator's last sign-in is a while
 * ago the window asks them to confirm who they are first.
 *
 * @param props - the provider
 * @returns the page while it leaves
 */
export function TestStart({ provider }: { provider: Provider }): ReactElement {
  const { t } = useTranslation();
  const { guard, dialog } = useConfirmIdentity();
  const [failure, setFailure] = useState<unknown>(null);
  useEffect(() => {
    try {
      sessionStorage.setItem(POPUP_MARK, provider.key);
    } catch {
      // Without storage the window shows the result itself instead of handing it over.
    }
    guard(() => startProviderTest(provider.key)).then((url) => window.location.replace(url), (error: unknown) => {
      const shown = shownFailure(error);
      if (shown === null) {
        window.close();
      }
      setFailure(shown ?? new Error(t("providerTest.notConfirmed")));
    });
    // The window starts its test once, when it opens.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [provider.key]);
  return (
    <div className="flex flex-col items-start gap-3 p-6">
      <p role="status" className="text-ui text-text-secondary">{t("providerTest.opening", { name: provider.label })}</p>
      {failure === null ? <Loading /> : <ErrorMessage error={failure} />}
      {dialog}
    </div>
  );
}

/**
 * The section "Test sign-in": the button that opens the provider in a window of its own, and what came back.
 *
 * @remarks
 * The test opens in a popup at `?test=start` on this server, which goes on to the provider; the provider sends it
 * back to the Sign-in place with `?test=done`, the popup reads the result, hands it to this page over a
 * broadcast channel and closes. Where the browser blocks the popup, the test runs in this tab and the result is read
 * here when it comes back. The server keeps the last result of every provider, so the section shows it whenever the
 * page opens, with who tested and when, until the next test replaces it.
 *
 * @param props - the provider, what happens with a result (the groups it lists help the group mapping), whether
 *   testing is the page's primary action, and the guard that asks the administrator to confirm who they are when a
 *   blocked popup makes the test run in this tab
 * @returns the section
 */
export function TestSection({ provider, onResult, primary = false, guard }: {
  provider: Provider;
  onResult: (result: ProviderTestResult) => void;
  primary?: boolean;
  guard: <T>(action: () => Promise<T>) => Promise<T>;
}): ReactElement {
  const { t } = useTranslation();
  const location = useLocation();
  const returned = readProviderReturn(location.search);
  const testKey = providerKeys.test(provider.key);
  const last = useResource(testKey, () => readProviderTest(provider.key));
  const result = last.data ?? null;
  const [waiting, setWaiting] = useState(false);
  const [handedOver, setHandedOver] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);

  useEffect(() => {
    const listening = channel();
    if (listening === null) {
      return undefined;
    }
    listening.onmessage = (event: MessageEvent<Handover>) => {
      if (event.data.key === provider.key) {
        setResource(providerKeys.test(provider.key), event.data.result);
        setWaiting(false);
      }
    };
    return () => listening.close();
  }, [provider.key]);

  useEffect(() => {
    if (result !== null) {
      onResult(result);
    }
  }, [result, onResult]);

  useEffect(() => {
    if (!returned.testDone) {
      return;
    }
    if (!takePopupMark()) {
      invalidate(providerKeys.test(provider.key));
      return;
    }
    let current = true;
    readProviderTest(provider.key).then((read) => {
      if (!current || read === null) {
        return;
      }
      const telling = channel();
      telling?.postMessage({ key: provider.key, result: read } satisfies Handover);
      telling?.close();
      setHandedOver(true);
      setResource(providerKeys.test(provider.key), read);
      window.close();
    }, (error: unknown) => current && setFailure(error));
    return () => {
      current = false;
    };
  }, [provider.key, location.search, returned.testDone]);

  const start = (): void => {
    setFailure(null);
    const popup = window.open(`/server/sign-in/${encodeURIComponent(provider.key)}?test=start`, POPUP_NAME, "popup,width=520,height=720");
    if (popup === null) {
      guard(() => startProviderTest(provider.key)).then(leaveFor, (error: unknown) => setFailure(shownFailure(error)));
      return;
    }
    setWaiting(true);
  };

  return (
    <Section title={t("providerTest.title")} hint={t("providerTest.hint", { name: provider.label })}>
      {handedOver ? <p role="status" className="text-ui text-text-secondary">{t("providerTest.closing")}</p> : null}
      <div className="flex flex-wrap items-center gap-3">
        <Button variant={primary ? "primary" : "secondary"} onClick={start}>
          <FlaskConical aria-hidden className="size-4" />
          {result === null ? t("providerTest.start") : t("providerTest.again")}
        </Button>
        {waiting ? <p role="status" className="min-w-0 flex-1 basis-64 text-ui text-pretty text-text-secondary">{t("providerTest.waiting", { name: provider.label })}</p> : null}
      </div>
      {waiting || result !== null ? null : <p className="text-caption text-pretty text-muted-foreground">{t("providerTest.popupNote")}</p>}
      {failure === null ? null : <ErrorMessage error={failure} />}
      {last.status === "error" ? <ErrorMessage error={last.error} onRetry={() => invalidate(testKey)} /> : null}
      {result === null ? null : <TestResultView provider={provider} result={result} />}
    </Section>
  );
}

/** The icon and the tone of each outcome: getting in is quiet, a new account is neutral, being refused asks for attention. */
const OUTCOMES: Readonly<Record<TestOutcome, { icon: LucideIcon; tone: string }>> = {
  "signs-in": { icon: CircleCheck, tone: "text-state-done-text" },
  "creates-account": { icon: Info, tone: "text-text-secondary" },
  "link-existing": { icon: Info, tone: "text-text-secondary" },
  unknown: { icon: CircleSlash, tone: "text-state-outdated-text" },
  "not-allowed": { icon: CircleSlash, tone: "text-state-outdated-text" },
  disabled: { icon: CircleSlash, tone: "text-state-outdated-text" },
  removed: { icon: CircleSlash, tone: "text-state-outdated-text" },
};

/**
 * One line of the result: what it is, and what came.
 *
 * @param props - the term and its value
 * @returns the pair
 */
function Received({ term, children }: { term: string; children: ReactNode }): ReactElement {
  return (
    <>
      <dt className="text-text-secondary">{term}</dt>
      <dd className="min-w-0 break-words">{children}</dd>
    </>
  );
}

/**
 * What a test received: first what a real sign-in would do, then the person's name, address (verified or not) and
 * groups, and the machine ids and every claim under Details.
 *
 * @param props - the provider and the result
 * @returns the result
 */
export function TestResultView({ provider, result }: { provider: Provider; result: ProviderTestResult }): ReactElement {
  const { t, i18n } = useTranslation();
  const name = provider.label;
  const discord = provider.type === "DISCORD";
  const outcome = result.outcome === null ? null : OUTCOMES[result.outcome];
  const claims = Object.entries(result.claims);
  return (
    <div className="flex flex-col gap-4 rounded-[10px] border border-border/70 p-4">
      <div className="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
        <h3 className="text-ui font-semibold">{result.problem === null ? t("providerTest.received", { name }) : t("providerTest.refused")}</h3>
        <span className="text-caption text-muted-foreground">
          {t("providerTest.by", { name: result.testedBy, time: relativeTime(result.at, i18n.language) })}
        </span>
      </div>
      {result.problem === null ? null : (
        <ProviderProblemMessage problem={providerProblemOf(result.problem)} name={name} />
      )}
      {outcome === null || result.outcome === null ? null : (
        <p role="status" className={`flex items-start gap-2 text-ui text-pretty ${outcome.tone}`}>
          <outcome.icon aria-hidden className="mt-0.5 size-4 shrink-0" />
          <span className="text-foreground">
            {t(`providerTest.outcome.${result.outcome}`, {
              account: result.account ?? "",
              name,
              unmet: result.unmet === null ? "" : t(`providerTest.unmet.${result.unmet}`),
            })}
          </span>
        </p>
      )}
      {result.problem === null ? (
        <dl className="grid grid-cols-[minmax(6rem,auto)_1fr] gap-x-4 gap-y-2 text-ui">
          {result.name === null ? null : <Received term={t("providerTest.name")}>{result.name}</Received>}
          <Received term={t("providerTest.email")}>
            {result.email === null ? <span className="text-text-secondary">{t("providerTest.noEmail")}</span> : (
              <span className="flex flex-col gap-0.5">
                <span className="flex flex-wrap items-center gap-x-2.5 gap-y-1">
                  <span>{result.email}</span>
                  {result.emailVerified ? (
                    <span className="inline-flex items-center gap-1 text-caption text-state-done-text">
                      <BadgeCheck aria-hidden className="size-3.5" />
                      {t("providerTest.verified")}
                    </span>
                  ) : (
                    <span className="inline-flex items-center gap-1 text-caption text-state-outdated-text">
                      <TriangleAlert aria-hidden className="size-3.5" />
                      {t("providerTest.notVerified")}
                    </span>
                  )}
                </span>
                {result.emailVerified ? null : <span className="text-caption text-muted-foreground">{t("providerTest.notVerifiedHint")}</span>}
              </span>
            )}
          </Received>
          {result.username === null ? null : <Received term={t("providerTest.username")}>{result.username}</Received>}
          {result.tenant === null ? null : <Received term={t("providerTest.tenant")}><code className="font-mono text-ui">{result.tenant}</code></Received>}
          {discord && provider.guildId !== null ? (
            <Received term={t("who.guild")}>{result.member ? t("providerTest.member") : t("providerTest.notMember")}</Received>
          ) : null}
          <Received term={discord ? t("providerTest.roles") : t("providerTest.groups")}>
            {result.groups.length === 0 ? <span className="text-text-secondary">{t("providerTest.noGroups")}</span> : (
              <ul className="flex flex-wrap gap-1.5">
                {result.groups.map((group) => (
                  <li key={group} className="inline-flex items-center gap-1.5 rounded-[7px] border border-foreground/15 bg-foreground/[0.06] px-2 py-0.5 font-medium">
                    <UsersRound aria-hidden className="size-3.5 text-text-secondary" />
                    {group}
                  </li>
                ))}
              </ul>
            )}
          </Received>
        </dl>
      ) : null}
      <details className="text-ui">
        <summary className="w-fit cursor-pointer rounded-md font-medium text-accent-text outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
          {t("providerTest.details")}
        </summary>
        <div className="mt-3 flex flex-col gap-3">
          {result.message === null ? null : <p className="text-pretty text-text-secondary">{t("providerTest.serverSaid", { message: result.message })}</p>}
          <dl className="grid grid-cols-[minmax(6rem,auto)_1fr] gap-x-4 gap-y-1.5">
            {result.issuer === null ? null : <Received term={t("providerTest.issuer")}><code className="font-mono">{result.issuer}</code></Received>}
            {result.subject === null ? null : <Received term={t("providerTest.subject")}><code className="font-mono">{result.subject}</code></Received>}
          </dl>
          {claims.length === 0 ? null : (
            <div className="flex flex-col gap-1.5">
              <h4 className="text-caption font-medium text-text-secondary">{t("providerTest.claims")}</h4>
              <dl className="grid grid-cols-[minmax(6rem,auto)_1fr] gap-x-4 gap-y-1 rounded-[8px] bg-foreground/[0.04] p-3 font-mono text-caption">
                {claims.map(([claim, value]) => (
                  <Received key={claim} term={claim}>{value}</Received>
                ))}
              </dl>
            </div>
          )}
        </div>
      </details>
    </div>
  );
}
