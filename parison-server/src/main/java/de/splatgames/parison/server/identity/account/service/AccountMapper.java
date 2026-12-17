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

import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.persistence.ApiTokenEntity;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.service.signin.OneTimeLinks;
import de.splatgames.parison.server.identity.account.service.signin.SignInMethodSource;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Turns stored accounts and tokens into the bodies the account endpoints return.
 *
 * <p>The mapping lives beside the services so that the request and response records stay free of entities and a
 * controller never names one: it passes what a service returns straight to a method here. What the API leaves out
 * is decided here as well: an account is never described with its password hash, a token never with its hash.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AccountViews
 */
public final class AccountMapper {

    /**
     * Prevents instantiation; the class only offers static mappings.
     */
    private AccountMapper() {
    }

    /**
     * Describes an account.
     *
     * @param user the account
     * @return the description
     */
    @NotNull
    public static AccountViews.User user(@NotNull final UserEntity user) {
        return new AccountViews.User(user.username(), user.displayName(), user.email(), user.administrator(),
                user.state() == AccountState.DISABLED, user.state().name(), user.createdAt(), user.lastSignInAt(),
                user.version());
    }

    /**
     * Describes a link that was just created, with its token.
     *
     * @param link the link
     * @return the description
     */
    @NotNull
    public static AccountViews.Link link(@NotNull final OneTimeLinks.CreatedLink link) {
        return new AccountViews.Link(link.purpose().name(), link.url(), link.absolute(), link.expiresAt());
    }

    /**
     * Describes a working link for the page it opens.
     *
     * @param pending the link
     * @param methods the ways to sign in the person may choose
     * @return the description
     */
    @NotNull
    public static AccountViews.PendingLink pending(@NotNull final OneTimeLinks.Pending pending,
                                                   @NotNull final List<SignInMethodSource.Method> methods) {
        return new AccountViews.PendingLink(pending.purpose().name(), userReference(pending.user()),
                pending.creator() == null ? null : userReference(pending.creator()), pending.expiresAt(),
                methods(methods));
    }

    /**
     * Describes ways to sign in.
     *
     * @param methods the methods
     * @return the descriptions, in the same order
     */
    @NotNull
    public static List<AccountViews.SignInMethod> methods(@NotNull final List<SignInMethodSource.Method> methods) {
        return methods.stream().map(method -> new AccountViews.SignInMethod(method.kind(), method.id(),
                method.label(), method.icon())).toList();
    }

    /**
     * Refers to an account, where the API says who did something.
     *
     * @param user the account
     * @return the reference
     */
    @NotNull
    public static AccountViews.UserReference userReference(@NotNull final UserEntity user) {
        return new AccountViews.UserReference(user.username(), user.displayName());
    }

    /**
     * Describes a token, without its text.
     *
     * @param token the token
     * @return the description
     */
    @NotNull
    public static AccountViews.Token token(@NotNull final ApiTokenEntity token) {
        return new AccountViews.Token(token.id(), token.name(), token.tokenPrefix(), token.createdAt(),
                token.lastUsedAt());
    }
}
