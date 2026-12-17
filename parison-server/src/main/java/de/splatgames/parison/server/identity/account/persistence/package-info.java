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
 * The stored accounts, API tokens and one-time links and their repositories.
 *
 * <p>The entities map the tables {@code app_user}, {@code api_token} and {@code account_link}. They are changed only
 * through the account services, which keep the rules; nothing outside the service layer holds one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.identity.account.persistence.UserEntity
 * @see de.splatgames.parison.server.identity.account.persistence.ApiTokenEntity
 * @see de.splatgames.parison.server.identity.account.persistence.AccountLinkEntity
 */
package de.splatgames.parison.server.identity.account.persistence;
