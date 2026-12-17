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

package de.splatgames.parison.server.identity.provider.service;

import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.provider.dto.ProviderViews;
import de.splatgames.parison.server.identity.provider.persistence.ProviderTestResultEntity;
import de.splatgames.parison.server.identity.provider.persistence.ProviderTestResultRepository;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderEntity;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderRepository;
import de.splatgames.parison.server.identity.provider.service.signin.ProviderAccounts;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Keeps the last test sign-in of each provider, so every administrator sees it, also after a reload or in another
 * browser.
 *
 * <p>What is kept is what the administrator is shown: the claims the provider sent about the person who tested, as
 * text, and what a real sign-in with that provider account would do. Tokens never reach this class. The claims that
 * only bind a token to its sign-in ({@value #NONCE}, {@code at_hash} and {@code c_hash}) are left out, since they mean
 * nothing once the sign-in is over. A new test of the provider replaces the result; removing the provider removes
 * it. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProviderTest
 */
@Service
public class ProviderTests {

    /**
     * The claim of the nonce, which only ties an ID token to its sign-in.
     */
    private static final String NONCE = "nonce";

    /**
     * The claims that are not kept.
     */
    @NotNull
    private static final Set<String> LEFT_OUT = Set.of(NONCE, "at_hash", "c_hash");

    /**
     * Stores the results.
     */
    @NotNull
    private final ProviderTestResultRepository results;

    /**
     * Names the administrators who tested.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Finds the providers.
     */
    @NotNull
    private final SignInProviderRepository providers;

    /**
     * Creates the service.
     *
     * @param results   stores the results
     * @param users     names the administrators who tested
     * @param providers finds the providers
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProviderTests(@NotNull final ProviderTestResultRepository results,
                         @NotNull final UserRepository users,
                         @NotNull final SignInProviderRepository providers) {
        this.results = Objects.requireNonNull(results, "results");
        this.users = Objects.requireNonNull(users, "users");
        this.providers = Objects.requireNonNull(providers, "providers");
    }

    /**
     * Keeps the result of a test, replacing the provider's earlier one.
     *
     * @param provider the provider
     * @param tester   the administrator who tested
     * @param test     the result
     * @throws NullPointerException if an argument is {@code null}
     */
    @Transactional
    public void keep(@NotNull final SignInProviderEntity provider,
                     @NotNull final UserEntity tester,
                     @NotNull final ProviderTest test) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(tester, "tester");
        Objects.requireNonNull(test, "test");
        this.results.save(new ProviderTestResultEntity(provider.id(), test.at(), tester.id(), tester.displayName(),
                JsonText.write(tree(test))));
    }

    /**
     * Returns the last test of a provider.
     *
     * <p>The caller checks that the reader is an administrator.
     *
     * @param key the provider key
     * @return the result as an administrator sees it, or empty if there is no such provider or it was never tested
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<ProviderViews.TestResult> last(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        return this.providers.findByKey(key).flatMap(provider -> this.results.findById(provider.id()))
                .map(this::view);
    }

    /**
     * Turns a stored result into what an administrator sees.
     *
     * @param stored the stored result
     * @return the view
     */
    @NotNull
    private ProviderViews.TestResult view(@NotNull final ProviderTestResultEntity stored) {
        final JsonNode tree = JsonText.read(stored.result());
        final List<String> groups = new ArrayList<>();
        tree.path("groups").forEach(group -> groups.add(group.asString()));
        final Map<String, String> claims = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> claim : tree.path("claims").properties()) {
            claims.put(claim.getKey(), claim.getValue().asString());
        }
        final String testedBy = stored.testedById() == null ? stored.testedByName()
                : this.users.findById(stored.testedById()).map(UserEntity::displayName)
                        .orElse(stored.testedByName());
        return new ProviderViews.TestResult(stored.testedAt(), testedBy, text(tree, "problem"),
                text(tree, "message"), text(tree, "issuer"), text(tree, "subject"), text(tree, "email"),
                tree.path("emailVerified").asBoolean(false), text(tree, "name"), text(tree, "username"),
                List.copyOf(groups), text(tree, "tenant"), tree.path("member").asBoolean(false),
                text(tree, "outcome"), text(tree, "account"), text(tree, "unmet"), claims);
    }

    /**
     * Writes a result as a JSON tree.
     *
     * @param test the result
     * @return the tree
     */
    @NotNull
    private static ObjectNode tree(@NotNull final ProviderTest test) {
        final ObjectNode tree = JsonNodeFactory.instance.objectNode();
        tree.put("problem", test.problem());
        tree.put("message", test.message());
        final ProviderClaims claims = test.claims();
        if (claims != null) {
            tree.put("issuer", claims.issuer());
            tree.put("subject", claims.subject());
            tree.put("email", claims.email());
            tree.put("emailVerified", claims.emailVerified());
            tree.put("name", claims.name());
            tree.put("username", claims.username());
            final ArrayNode groups = tree.putArray("groups");
            claims.groups().forEach(groups::add);
            tree.put("tenant", claims.tenant());
            tree.put("member", claims.member());
            final ObjectNode all = tree.putObject("claims");
            claims.claims().forEach((name, value) -> {
                if (!LEFT_OUT.contains(name)) {
                    all.put(name, value);
                }
            });
        }
        final ProviderAccounts.Preview preview = test.preview();
        if (preview != null) {
            tree.put("outcome", preview.outcome());
            tree.put("account", preview.username());
            tree.put("unmet", preview.unmet());
        }
        return tree;
    }

    /**
     * Reads a text of a tree.
     *
     * @param tree the tree
     * @param name the property
     * @return the text, or {@code null} if it is absent or null
     */
    @Nullable
    private static String text(@NotNull final JsonNode tree, @NotNull final String name) {
        final JsonNode value = tree.get(name);
        return value == null || value.isNull() ? null : value.asString();
    }
}
