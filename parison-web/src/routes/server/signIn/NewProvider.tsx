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
 * "Add a sign-in method", at `/server/sign-in/new`: the kind of provider, the button, the addresses to paste into the
 * provider, and what the provider gave back.
 *
 * @packageDocumentation
 */

import { Button, ErrorMessage, Input, Loading } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { LogIn } from "lucide-react";
import { useEffect, useId, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { useNavigate } from "react-router";

import { adminKeys } from "@/api/admin";
import {
  createProvider,
  getProviderAddresses,
  keyFromLabel,
  PROVIDER_KEY,
  PROVIDER_TYPES,
  providerKeys,
  type NewProvider,
  type ProviderType,
} from "@/api/providers";
import { invalidate, useResource } from "@/data/resource";
import { PlacePage } from "@/routes/project/places/parts";
import { AddressList, ConnectionFields, Field, linesOf, NO_CONNECTION, StepHeading, TYPE_ICONS, type ConnectionValues } from "@/routes/server/signIn/fields";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";
import { UnsavedChanges, useUnsaved } from "@/routes/server/signIn/unsaved";
import { ChoiceCards } from "@/routes/account/security/parts";

/**
 * Returns a value once it has stopped changing for a moment, so a field that is typed into asks the server once.
 *
 * @param value - the value
 * @param delay - how long it has to stay, in milliseconds
 * @returns the settled value
 */
function useSettled<T>(value: T, delay: number): T {
  const [settled, setSettled] = useState(value);
  useEffect(() => {
    const timer = setTimeout(() => setSettled(value), delay);
    return () => clearTimeout(timer);
  }, [value, delay]);
  return settled;
}

/**
 * Builds the request that sets up a provider from the form.
 *
 * @param type - the kind of provider
 * @param key - the key
 * @param label - the button text as typed
 * @param connection - the connection fields as typed
 * @returns the request
 */
export function newProviderOf(type: ProviderType, key: string, label: string, connection: ConnectionValues): NewProvider {
  const issuer = connection.issuer.trim();
  const secret = connection.clientSecret.trim();
  const tenant = connection.tenant.trim();
  const tenants = linesOf(connection.allowedTenants);
  return {
    type,
    key,
    clientId: connection.clientId.trim(),
    ...(label.trim() === "" ? {} : { label: label.trim() }),
    ...(issuer === "" ? {} : { issuer }),
    ...(secret === "" ? {} : { clientSecret: secret }),
    ...(type === "ENTRA" && tenant !== "" ? { tenant } : {}),
    ...(type === "ENTRA" && tenants.length > 0 ? { allowedTenants: tenants } : {}),
  };
}

/**
 * The setup of a new provider, one step after the other on one page: what people sign in with, the button and its
 * address name, the addresses to paste into the provider, and the values the provider gave back.
 *
 * @remarks
 * The address name follows the button text until the administrator changes it, since the addresses contain it and it
 * cannot change once saved. The addresses are asked of the server as the name settles. Saving stores the provider
 * turned off and admitting only people who already have an account, and opens its page, where it is tested, limited
 * and turned on. For OpenID Connect the server reads the discovery document when saving, so a wrong issuer is said
 * here. Cancel goes back to the sign-in methods; leaving with anything typed asks first, as a provider's page does.
 *
 * @returns the place
 */
export function NewProviderScreen(): ReactElement {
  return (
    <UnsavedChanges>
      <NewProviderSteps />
    </UnsavedChanges>
  );
}

/**
 * The steps of {@link NewProviderScreen}, inside the guard that asks before unsaved values are left.
 *
 * @returns the place
 */
function NewProviderSteps(): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const navigate = useNavigate();
  const [type, setType] = useState<ProviderType | null>(null);
  const [label, setLabel] = useState("");
  const [typedKey, setTypedKey] = useState<string | null>(null);
  const [connection, setConnection] = useState<ConnectionValues>(NO_CONNECTION);
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [created, setCreated] = useState<string | null>(null);
  const { guard, dialog } = useConfirmIdentity();
  // Once saved, nothing is left unsaved, so opening the new provider's page does not ask.
  const dirty = created === null && type !== null
    && (label !== "" || typedKey !== null || JSON.stringify(connection) !== JSON.stringify(NO_CONNECTION));
  useUnsaved(t("newProvider.unsavedName"), dirty);
  useEffect(() => {
    if (created !== null) {
      void navigate(`/server/sign-in/${encodeURIComponent(created)}`, { replace: true });
    }
  }, [created, navigate]);

  const placeholder = type === null ? "" : t(`newProvider.labelPlaceholder.${type}`);
  const key = typedKey ?? (keyFromLabel(label) || (type ?? "").toLowerCase());
  const keyValid = PROVIDER_KEY.test(key);
  const settledKey = useSettled(key, 300);
  const addresses = useResource(type !== null && PROVIDER_KEY.test(settledKey) ? `/api/v1/server/sign-in/addresses?key=${settledKey}&type=${type}` : null,
    () => getProviderAddresses(settledKey, type ?? "OIDC"));
  const target = type === null ? "" : t(`newProvider.targets.${type}`);
  const complete = type !== null && keyValid && connection.clientId.trim() !== "" && (type !== "OIDC" || connection.issuer.trim() !== "");

  const save = (event: FormEvent): void => {
    event.preventDefault();
    if (type === null || !complete) {
      return;
    }
    setFailure(null);
    setRunning(true);
    guard(() => createProvider(newProviderOf(type, key, label, connection))).then((created) => {
      invalidate(providerKeys.all);
      invalidate(adminKeys.signIn);
      toastStore.show({ kind: "success", message: t("newProvider.created", { name: created.label }) });
      setCreated(created.key);
    }, (error: unknown) => {
      setFailure(shownFailure(error));
      setRunning(false);
    });
  };

  return (
    <PlacePage icon={LogIn} title={t("newProvider.title")} purpose={t("newProvider.purpose")}>
      <section aria-labelledby={`${id}-type`} className="flex flex-col gap-3">
        <StepHeading number={1} id={`${id}-type`}>{t("newProvider.typeStep")}</StepHeading>
        <div className="max-w-xl">
          <ChoiceCards label={t("newProvider.typeStep")} value={type} onChange={(chosen) => {
            setType(chosen);
            setConnection(NO_CONNECTION);
          }}
            choices={PROVIDER_TYPES.map((candidate) => ({
              value: candidate,
              icon: TYPE_ICONS[candidate],
              name: t(`serverSignIn.typeNames.${candidate}`),
              text: t(`serverSignIn.typeTexts.${candidate}`),
            }))} />
        </div>
      </section>
      {type === null ? null : (
        <form className="flex flex-col gap-8" onSubmit={save} noValidate>
          <section aria-labelledby={`${id}-name`} className="flex flex-col gap-3">
            <StepHeading number={2} id={`${id}-name`}>{t("newProvider.nameStep")}</StepHeading>
            <div className="flex max-w-xl flex-col gap-3">
              <Field id={`${id}-label`} label={t("newProvider.label")} hint={t("newProvider.labelHint")}>
                <Input id={`${id}-label`} className="h-9 text-ui" maxLength={60} placeholder={placeholder} value={label}
                  aria-describedby={`${id}-label-hint`} onChange={(event) => setLabel(event.target.value)} />
              </Field>
              {typedKey === null && keyValid ? (
                <p className="flex flex-wrap items-baseline gap-x-2 text-caption text-muted-foreground">
                  <span>{t("newProvider.keyLine")} <code className="font-mono text-text-secondary">{key}</code></span>
                  <button type="button" className="rounded-md font-medium text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
                    onClick={() => setTypedKey(key)}>
                    {t("newProvider.keyChange")}
                  </button>
                </p>
              ) : (
                <div className="sm:max-w-64">
                  <Field id={`${id}-key`} label={t("newProvider.key")} hint={keyValid ? t("newProvider.keyHint") : t("newProvider.keyInvalid")}>
                    <Input id={`${id}-key`} className="h-9 font-mono text-ui" spellCheck={false} autoComplete="off" maxLength={64} value={key}
                      aria-invalid={!keyValid} aria-describedby={`${id}-key-hint`} onChange={(event) => setTypedKey(event.target.value.toLowerCase())} />
                  </Field>
                </div>
              )}
            </div>
          </section>
          <section aria-labelledby={`${id}-addresses`} className="flex flex-col gap-3">
            <div className="flex flex-col gap-1">
              <StepHeading number={3} id={`${id}-addresses`}>{t("newProvider.addressesStep", { target })}</StepHeading>
              <p className="text-ui text-pretty text-text-secondary">{t("newProvider.addressesHint")}</p>
            </div>
            {addresses.data === undefined
              ? (addresses.status === "error" ? <ErrorMessage error={addresses.error} /> : keyValid ? <Loading /> : null)
              : <AddressList addresses={addresses.data} type={type} />}
          </section>
          <section aria-labelledby={`${id}-connect`} className="flex flex-col gap-3">
            <StepHeading number={4} id={`${id}-connect`}>{t("newProvider.connectStep", { target })}</StepHeading>
            <div className="max-w-xl">
              <ConnectionFields key={type} type={type} id={`${id}-connection`} values={connection} onChange={setConnection} />
            </div>
            {failure === null ? null : <ErrorMessage error={failure} />}
            <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5">
              <Button type="submit" aria-busy={running} disabled={running || !complete}
                aria-describedby={complete ? undefined : `${id}-incomplete`}>
                {t("newProvider.save")}
              </Button>
              <Button type="button" variant="tertiary" onClick={() => void navigate("/server/sign-in")}>
                {t("common.cancel")}
              </Button>
              {complete ? null : (
                <span id={`${id}-incomplete`} className="min-w-0 flex-1 basis-48 text-caption text-pretty text-muted-foreground">
                  {t("newProvider.incomplete")}
                </span>
              )}
            </div>
          </section>
        </form>
      )}
      {dialog}
    </PlacePage>
  );
}
