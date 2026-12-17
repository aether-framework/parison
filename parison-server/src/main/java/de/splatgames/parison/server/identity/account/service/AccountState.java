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

package de.splatgames.parison.server.identity.account.service;

/**
 * Where an account stands: waiting for its person, in use, or switched off.
 *
 * <p>The names are stored in the database and sent by the API; they never change.
 *
 * <ul>
 *   <li>{@link #INVITED} to {@link #ACTIVE}: the person redeems the invitation and chooses how to sign in.</li>
 *   <li>{@link #INVITED} or {@link #ACTIVE} to {@link #DISABLED}: an administrator disables the account.</li>
 *   <li>{@link #DISABLED} back: enabling returns an account to {@link #ACTIVE} if it can sign in, otherwise to
 *       {@link #INVITED} (see {@link AccountService#update}).</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum AccountState {

    /**
     * The account exists, but its person has not yet chosen how to sign in; it can neither sign in nor act, and only
     * its invitation link leads into it.
     */
    INVITED,

    /**
     * The account is in use: its person signs in, uses API tokens and acts within their roles.
     */
    ACTIVE,

    /**
     * The account is switched off: it cannot sign in, its sessions are ended and its tokens are refused, but its
     * memberships, tokens and name on past changes are kept, so enabling it again restores everything.
     */
    DISABLED
}
