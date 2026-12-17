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
 * Second factors and passkeys: authenticator apps, recovery codes, passkeys, the server's requirement, and the second
 * step of signing in.
 *
 * <p>{@link de.splatgames.parison.server.identity.secondfactor.service.Totp} computes and checks codes after RFC 6238;
 * {@link de.splatgames.parison.server.identity.secondfactor.service.TotpFactor},
 * {@link de.splatgames.parison.server.identity.secondfactor.service.RecoveryCodes} and
 * {@link de.splatgames.parison.server.identity.secondfactor.service.Passkeys} keep one kind of factor each.
 * {@link de.splatgames.parison.server.identity.secondfactor.service.SecondFactors} applies the rules across them and
 * writes the security log; {@link de.splatgames.parison.server.identity.secondfactor.service.SignInSteps} runs every
 * ceremony a browser goes through, and {@link de.splatgames.parison.server.identity.secondfactor.service.BrowserSignIn}
 * signs the browser in with the factors it proved.
 * {@link de.splatgames.parison.server.identity.secondfactor.service.SecondFactorMethods} adds passkeys to the ways to
 * sign in and provides the resets of the host command {@code admin reset-link --clear-2fa}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.identity.secondfactor.service;
