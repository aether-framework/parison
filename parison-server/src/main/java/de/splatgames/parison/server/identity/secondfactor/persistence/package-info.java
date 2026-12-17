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
 * The stored second factors: authenticator apps, recovery codes, and when an account was first asked for one.
 *
 * <p>The entities map the tables {@code totp_secret}, {@code recovery_code} and {@code second_factor_due}. Passkeys
 * live in the tables {@code user_entities} and {@code user_credentials}, which Spring Security's WebAuthn JDBC
 * repositories read and write directly; they have no entity here. Only the second-factor services change any of them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.identity.secondfactor.persistence.TotpSecretEntity
 * @see de.splatgames.parison.server.identity.secondfactor.persistence.RecoveryCodeEntity
 * @see de.splatgames.parison.server.identity.secondfactor.persistence.SecondFactorDueEntity
 */
package de.splatgames.parison.server.identity.secondfactor.persistence;
