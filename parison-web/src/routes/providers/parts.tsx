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
 * The pieces every page of signing in through providers shares: the sentence for a refused sign-in, the provider's
 * button, its labels by key, and leaving the shell for the provider.
 *
 * @packageDocumentation
 */

import { Button, cn, ErrorMessage } from "@parison/ui";
import { CircleSlash, Info } from "lucide-react";
import { createElement, useEffect, useMemo, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { adminKeys, getSignInOptions } from "@/api/admin";
import { readMatchedAddress, type ProviderProblem } from "@/api/providers";
import { useResource } from "@/data/resource";
import { providerIcon } from "@/lib/providerIcons";

/**
 * The drawn icon of a sign-in button's icon name, hidden from assistive technology, since the button's words name it.
 *
 * @param props - the icon name the server sent, and the classes
 * @returns the icon
 */
export function ProviderIcon({ name, className }: { name: string | null | undefined; className?: string }): ReactElement {
  return createElement(providerIcon(name), { "aria-hidden": true, className });
}

/**
 * Sends the whole page to an address, such as a provider's sign-in; a function of its own so tests can replace it.
 *
 * @param url - the address
 */
export function leaveFor(url: string): void {
  window.location.assign(url);
}

/**
 * Returns the labels of the turned-on providers by key, from what the sign-in page offers, so a page that only knows
 * a key can name the provider as people know it.
 *
 * @returns a function from a key to its label; a key of no turned-on provider stays as it is
 */
export function useProviderLabels(): (key: string) => string {
  const options = useResource(adminKeys.signIn, getSignInOptions);
  return useMemo(() => {
    const labels = new Map((options.data?.methods ?? []).filter((method) => method.kind === "PROVIDER").map((method) => [method.id, method.label]));
    return (key: string) => labels.get(key) ?? key;
  }, [options.data]);
}

/**
 * The reads of matched addresses, by provider and query: the server hands an address out once, so a page that
 * renders twice reads it once.
 */
const matchedReads = new Map<string, Promise<string | null>>();

/**
 * Reads, once per return, the verified address of a sign-in that came back with `link-existing`, so the person
 * learns which of their accounts has it.
 *
 * @remarks
 * Only the browser that signed in at the provider is told the address, and only once; every other return reads
 * nothing.
 *
 * @param provider - the provider key the return names, or `null`
 * @param problem - the reason the return names, or `null`
 * @param search - the query of the return, which tells one return from the next
 * @returns the address, or `null` while it is read or when there is none
 */
export function useMatchedAddress(provider: string | null, problem: ProviderProblem | null, search: string): string | null {
  const [email, setEmail] = useState<string | null>(null);
  useEffect(() => {
    if (provider === null || problem !== "link-existing") {
      return undefined;
    }
    const id = `${provider}${search}`;
    let read = matchedReads.get(id);
    if (read === undefined) {
      read = readMatchedAddress(provider).catch(() => null);
      matchedReads.set(id, read);
    }
    let current = true;
    void read.then((found) => current && setEmail(found));
    return () => {
      current = false;
    };
  }, [provider, problem, search]);
  return email;
}

/**
 * The sentence for a sign-in through a provider that came back refused: what happened and what to do.
 *
 * @remarks
 * A canceled sign-in is a quiet line, since nothing went wrong; the guided linking of an existing account is advice,
 * not an error, and names the matched address when the person's own browser was told it; every other reason is a
 * problem.
 *
 * @param props - the reason, the provider's name, and for `link-existing` the matched address if known
 * @returns the message
 */
export function ProviderProblemMessage({ problem, name, email = null }: { problem: ProviderProblem; name: string; email?: string | null }): ReactElement {
  const { t } = useTranslation();
  const sentence = problem === "link-existing" && email !== null
    ? t("providerSignIn.matched", { name, email })
    : t(`providerProblems.${problem}`, { name });
  if (problem === "canceled") {
    return (
      <p role="status" className="flex items-start gap-2 text-ui text-pretty text-text-secondary">
        <CircleSlash aria-hidden className="mt-0.5 size-4 shrink-0" />
        {sentence}
      </p>
    );
  }
  if (problem === "link-existing") {
    return (
      <p role="status" className="flex items-start gap-2 rounded-[10px] bg-foreground/[0.05] px-3 py-2.5 text-ui text-pretty">
        <Info aria-hidden className="mt-0.5 size-4 shrink-0 text-text-secondary" />
        {sentence}
      </p>
    );
  }
  return <ErrorMessage error={new Error(sentence)} />;
}

/**
 * The button of one provider, "Sign in with Studio Keycloak", with the icon its administrator chose.
 *
 * @param props - the provider's icon name, the button's words, what pressing does, whether it runs or is disabled,
 *   and whether it sits on the sign-in card
 * @returns the button
 */
export function ProviderButton({ icon, text, onClick, running = false, card = false, disabled = false }: {
  icon: string | null | undefined;
  text: string;
  onClick: () => void;
  running?: boolean;
  card?: boolean;
  disabled?: boolean;
}): ReactElement {
  return (
    <Button type="button" variant="secondary" size={card ? "lg" : "default"} aria-busy={running} disabled={running || disabled}
      className={cn(card && "h-11 w-full rounded-[12px]")} onClick={onClick}>
      <ProviderIcon name={icon} className="size-4" />
      {text}
    </Button>
  );
}
