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
 * Sign-in through providers: OpenID Connect providers such as Keycloak and Authentik, Microsoft Entra ID and
 * Discord. It sets providers up, runs their sign-in, connects provider accounts to Parison accounts, keeps teams in
 * step with provider groups, and ends sign-ins when a provider asks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.identity.provider.service.signin.ProviderSignIn
 * @see de.splatgames.parison.server.identity.provider.service.Providers
 * @see de.splatgames.parison.server.identity.provider.service.signin.ProviderAccounts
 */
package de.splatgames.parison.server.identity.provider.service;
