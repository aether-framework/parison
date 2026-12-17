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
 * Signing in with an account and keeping its sessions: passwords and their throttle, one-time links, browser sessions,
 * API tokens and the ways to sign in the server offers.
 *
 * <p>{@link de.splatgames.parison.server.identity.account.service.signin.PasswordSignIn} checks a username and
 * password, slowed down after failures by the
 * {@link de.splatgames.parison.server.identity.account.service.signin.SignInThrottle};
 * {@link de.splatgames.parison.server.identity.account.service.signin.AccountUserDetailsService} gives Spring Security
 * the login data. {@link de.splatgames.parison.server.identity.account.service.signin.OneTimeLinks} creates and redeems
 * invitation, reset and recovery links, whose
 * {@linkplain de.splatgames.parison.server.identity.account.service.signin.LinkPurpose purpose} sets where they lead,
 * and {@link de.splatgames.parison.server.identity.account.service.signin.PasswordResets} sends a reset link on
 * request. {@link de.splatgames.parison.server.identity.account.service.signin.Sessions} ends an account's browser
 * sessions and {@link de.splatgames.parison.server.identity.account.service.signin.OwnSessions} lists and ends the
 * signed-in person's own; {@link de.splatgames.parison.server.identity.account.service.signin.TokenService} handles
 * personal API tokens. {@link de.splatgames.parison.server.identity.account.service.signin.SignInMethods} collects the
 * ways to sign in from every {@link de.splatgames.parison.server.identity.account.service.signin.SignInMethodSource}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.identity.account.service.signin.PasswordSignIn
 * @see de.splatgames.parison.server.identity.account.service.signin.SignInMethods
 */
package de.splatgames.parison.server.identity.account.service.signin;
