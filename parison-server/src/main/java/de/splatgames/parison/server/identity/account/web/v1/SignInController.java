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

package de.splatgames.parison.server.identity.account.web.v1;

import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.service.AccountMapper;
import de.splatgames.parison.server.identity.account.service.signin.PasswordResets;
import de.splatgames.parison.server.identity.account.service.signin.SignInMethods;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells the sign-in page what it offers, at {@code /api/v1/sign-in}.
 *
 * <p>Nobody is signed in when the page asks, so the endpoint is open to everyone; it names no account. The
 * controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignInMethods
 */
@Tag(name = "Session")
@RestController
@RequestMapping(path = "/api/v1/sign-in", produces = MediaType.APPLICATION_JSON_VALUE)
public class SignInController {

    /**
     * Names the ways to sign in.
     */
    @NotNull
    private final SignInMethods methods;

    /**
     * Tells whether reset links can be emailed.
     */
    @NotNull
    private final PasswordResets resets;

    /**
     * Creates the controller.
     *
     * @param methods names the ways to sign in
     * @param resets  tells whether reset links can be emailed
     * @throws NullPointerException if an argument is {@code null}
     */
    public SignInController(@NotNull final SignInMethods methods, @NotNull final PasswordResets resets) {
        this.methods = Objects.requireNonNull(methods, "methods");
        this.resets = Objects.requireNonNull(resets, "resets");
    }

    /**
     * Returns what the sign-in page offers.
     *
     * @param csrf the request's CSRF token, which this call puts into the {@code XSRF-TOKEN} cookie
     * @return the ways to sign in, and whether a forgotten password can be reset by email
     */
    @NotNull
    @Operation(summary = "Tells what the sign-in page offers", description = "The ways to sign in, and whether a "
            + "forgotten password can be reset by email from the sign-in page. Also sets the XSRF-TOKEN cookie.")
    @ApiResponse(responseCode = "200", description = "What the sign-in page offers.")
    @GetMapping
    public AccountViews.SignInOptions options(@NotNull final CsrfToken csrf) {
        csrf.getToken();
        return new AccountViews.SignInOptions(AccountMapper.methods(this.methods.offered()), this.resets.byEmail());
    }
}
