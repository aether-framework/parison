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
 * Signing in through a provider: the sign-in itself, the tokens it checks, the Parison accounts it finds or creates,
 * the provider accounts a person connected, and the end of such sign-ins.
 *
 * <p>{@link de.splatgames.parison.server.identity.provider.service.signin.ProviderSignIn} sends the browser to the
 * provider and takes its answer, with the tokens checked by
 * {@link de.splatgames.parison.server.identity.provider.service.signin.ProviderTokens} and the second factor read by
 * {@link de.splatgames.parison.server.identity.provider.service.signin.ProviderSecondFactor}; a refused sign-in is a
 * {@link de.splatgames.parison.server.identity.provider.service.signin.ProviderRefusal}, and the page it returns to is
 * a checked {@link de.splatgames.parison.server.identity.provider.service.signin.ReturnPath}.
 * {@link de.splatgames.parison.server.identity.provider.service.signin.ProviderAccounts} finds, creates and connects
 * the account, and the session it signs in carries a
 * {@link de.splatgames.parison.server.identity.provider.service.signin.ProviderSessionMarker}.
 * {@link de.splatgames.parison.server.identity.provider.service.signin.ProviderMethods} offers the turned-on providers
 * as ways to sign in, {@link de.splatgames.parison.server.identity.provider.service.signin.OwnIdentities} lists the
 * providers a person connected, {@link de.splatgames.parison.server.identity.provider.service.signin.ProviderLogout}
 * ends sign-ins in both directions, and
 * {@link de.splatgames.parison.server.identity.provider.service.signin.IdentityDeparture} removes the connections of a
 * person who leaves.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.identity.provider.service.signin.ProviderSignIn
 * @see de.splatgames.parison.server.identity.provider.service.signin.ProviderAccounts
 */
package de.splatgames.parison.server.identity.provider.service.signin;
