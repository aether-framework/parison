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
 * The account rules: the setup, creating and changing accounts, passwords, API tokens, and who the current user is.
 *
 * <p>{@link de.splatgames.parison.server.identity.account.service.AccountService} applies the rules for accounts and
 * {@link de.splatgames.parison.server.identity.account.service.signin.TokenService} for API tokens.
 * {@link de.splatgames.parison.server.identity.account.service.CurrentUser} resolves the account of the current
 * request, which every controller hands to the services as the acting user, and
 * {@link de.splatgames.parison.server.identity.account.service.AccountMapper} turns stored accounts into response
 * records.
 *
 * <p>The building blocks of signing in and recovering:
 * {@link de.splatgames.parison.server.identity.account.service.signin.PasswordSignIn} checks a password with the
 * {@link de.splatgames.parison.server.identity.account.service.signin.SignInThrottle};
 * {@link de.splatgames.parison.server.identity.account.service.signin.OneTimeLinks} creates and redeems invitation,
 * reset and recovery links; {@link de.splatgames.parison.server.identity.account.service.AdministratorGuard} keeps the
 * last active administrator; {@link de.splatgames.parison.server.identity.account.service.signin.Sessions} ends the
 * sessions of an account. An account is {@linkplain de.splatgames.parison.server.identity.account.service.AccountState
 * invited, active or disabled}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.identity.account.service.AccountService
 * @see de.splatgames.parison.server.identity.account.service.signin.TokenService
 * @see de.splatgames.parison.server.identity.account.service.CurrentUser
 */
package de.splatgames.parison.server.identity.account.service;
