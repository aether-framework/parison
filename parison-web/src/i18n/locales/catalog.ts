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
 * The shape of the interface catalog: the English texts, area by area, with every text widened to `string`.
 *
 * @remarks
 * Each language writes one file per area, typed with the area's catalog below, so a key missing in one area of one
 * language fails the type check in exactly that file.
 *
 * @packageDocumentation
 */

import type { common as enCommon } from "./en/common.ts";
import type { account as enAccount } from "./en/account.ts";
import type { admin as enAdmin } from "./en/admin.ts";
import type { explorer as enExplorer } from "./en/explorer.ts";
import type { frame as enFrame } from "./en/frame.ts";
import type { start as enStart } from "./en/start.ts";
import type { notices as enNotices } from "./en/notices.ts";
import type { places as enPlaces } from "./en/places.ts";
import type { dialogs as enDialogs } from "./en/dialogs.ts";
import type { security as enSecurity } from "./en/security.ts";
import type { providers as enProviders } from "./en/providers.ts";
import type { securityLog as enSecurityLog } from "./en/securityLog.ts";
import type { onboarding as enOnboarding } from "./en/onboarding.ts";
import type { en } from "./en/index.ts";

/**
 * Turns the literal string types of a catalog into `string`, keeping its keys.
 */
type Widen<T> = { [K in keyof T]: T[K] extends string ? string : Widen<T[K]> };

/**
 * The shape of the `common` texts of every language.
 */
export type CommonCatalog = Widen<typeof enCommon>;

/**
 * The shape of the `account` texts of every language.
 */
export type AccountCatalog = Widen<typeof enAccount>;

/**
 * The shape of the `admin` texts of every language: invitations, resets, the Server area and the own account.
 */
export type AdminCatalog = Widen<typeof enAdmin>;

/**
 * The shape of the `explorer` texts of every language.
 */
export type ExplorerCatalog = Widen<typeof enExplorer>;

/**
 * The shape of the `frame` texts of every language.
 */
export type FrameCatalog = Widen<typeof enFrame>;

/**
 * The shape of the `start` texts of every language.
 */
export type StartCatalog = Widen<typeof enStart>;

/**
 * The shape of the `notices` texts of every language.
 */
export type NoticesCatalog = Widen<typeof enNotices>;

/**
 * The shape of the `places` texts of every language.
 */
export type PlacesCatalog = Widen<typeof enPlaces>;

/**
 * The shape of the `dialogs` texts of every language.
 */
export type DialogsCatalog = Widen<typeof enDialogs>;

/**
 * The shape every language catalog has: the keys of the English catalog, each with a text.
 */
export type Catalog = Widen<typeof en>;

/**
 * The shape of the `security` texts of every language: second factors, passkeys and confirming who is at the
 * keyboard.
 */
export type SecurityCatalog = Widen<typeof enSecurity>;

/**
 * The shape of the `providers` texts of every language: signing in through providers, connected accounts and the
 * Sign-in place of the Server area.
 */
export type ProvidersCatalog = Widen<typeof enProviders>;

/**
 * The shape of the `securityLog` texts of every language: the Security log place and one sentence for every kind of
 * entry.
 */
export type SecurityLogCatalog = Widen<typeof enSecurityLog>;

/**
 * The shape of the welcome texts.
 */
export type OnboardingCatalog = Widen<typeof enOnboarding>;
