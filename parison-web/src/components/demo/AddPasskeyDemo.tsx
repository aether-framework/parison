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
 * The live demo of adding a passkey: the real security section of Your account, against an account that signs in with
 * a password and an authenticator app.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

import { securityKeys, type Security } from "@/api/security";
import { ResourceSandbox } from "@/data/resource";
import { AccountSecurity } from "@/routes/account/security/AccountSecurity";

/**
 * The demo account: a password, an authenticator app for a while, ten recovery codes and no passkey yet.
 */
const DEMO_SECURITY: Security = Object.freeze({
  password: true,
  totp: Object.freeze({ enabled: true, since: "2026-09-14T09:30:00Z" }),
  recoveryCodes: Object.freeze({ left: 10, total: 10, createdAt: "2026-09-14T09:31:00Z" }),
  passkeys: Object.freeze([]),
  passkeysAvailable: true,
  required: false,
  due: null,
  providers: Object.freeze([]),
});

/** The sandbox's data, made once so the section reads the same object on every render. */
const DATA = Object.freeze({ [securityKeys.me]: DEMO_SECURITY });

/**
 * Renders the real security section of Your account on the demo account.
 *
 * @returns the section in a sandbox that reads nothing from the server
 */
export function AddPasskeyDemo(): ReactElement {
  return (
    <ResourceSandbox data={DATA}>
      <div className="p-6">
        <AccountSecurity />
      </div>
    </ResourceSandbox>
  );
}
