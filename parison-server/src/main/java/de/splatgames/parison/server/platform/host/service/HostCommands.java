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

package de.splatgames.parison.server.platform.host.service;

import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserIdentityRepository;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.AccountService;
import de.splatgames.parison.server.identity.account.service.AccountState;
import de.splatgames.parison.server.identity.account.service.signin.LinkPurpose;
import de.splatgames.parison.server.identity.account.service.signin.OneTimeLinks;
import de.splatgames.parison.server.identity.account.service.signin.Sessions;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventVia;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.service.LocalLoginPolicy;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.io.PrintStream;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The recovery commands run on the server's host: the way back in when nobody can sign in.
 *
 * <ul>
 *   <li>{@code admin reset-link <user> [--clear-2fa]} prints a one-time link into the account, valid for one hour:
 *       a recovery link that sets a new password, or the invitation if the account never accepted one. It ends every
 *       session of the account. With {@code --clear-2fa} it also removes the account's second factors.</li>
 *   <li>{@code admin enable-local-login} lets everyone sign in with a password again, for when a sign-in provider is
 *       broken.</li>
 *   <li>{@code admin grant-admin <user>} makes an account an administrator, enabling it if it is disabled.</li>
 * </ul>
 *
 * <p>Each command runs in one transaction and writes a security log entry {@link SecurityEventKind#HOST_RECOVERY}
 * with the way {@link SecurityEventVia#HOST}, besides the entries of what it changed. Whoever can run a command on
 * the host can read the database anyway, so the commands ask for no password.
 *
 * <p>The component is thread-safe; the commands write their output to the streams they are given.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class HostCommands {

    /**
     * The exit code of a command that did what it was asked.
     */
    public static final int OK = 0;

    /**
     * The exit code of a command that was not understood.
     */
    public static final int USAGE = 64;

    /**
     * The exit code of a command that was understood and could not be done.
     */
    public static final int FAILED = 1;

    /**
     * What the commands are, for the output of {@code admin help} and a command that was not understood.
     */
    public static final String HELP = """
            Recovery commands of Parison, run on the server's host:

              admin reset-link <user> [--clear-2fa]
                  Prints a one-time link (valid for one hour) that lets <user> choose a new password, or the
                  invitation if <user> never accepted one, and ends every session of <user>.
                  --clear-2fa also removes the second factors of <user>.
              admin enable-local-login
                  Lets everyone sign in with a password again, for when a sign-in provider is broken.
              admin grant-admin <user>
                  Makes <user> an administrator, and enables the account if it is disabled.

            With the built-in database, stop the server first; with PostgreSQL the server may keep running.
            """;

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Creates the links.
     */
    @NotNull
    private final OneTimeLinks links;

    /**
     * Ends sessions.
     */
    @NotNull
    private final Sessions sessions;

    /**
     * Changes the local-login policy.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Removes second factors, one per kind.
     */
    @NotNull
    @Unmodifiable
    private final List<SecondFactorReset> secondFactors;

    /**
     * Runs each command in one transaction.
     */
    @NotNull
    private final TransactionTemplate transaction;

    /**
     * Stores the connected provider accounts.
     */
    @NotNull
    private final UserIdentityRepository identities;

    /**
     * Creates the commands.
     *
     * @param users         stores accounts
     * @param links         creates the links
     * @param sessions      ends sessions
     * @param settings      changes the local-login policy
     * @param events        writes the security log
     * @param secondFactors removes second factors, one per kind; may be empty
     * @param transactions  runs each command in one transaction
     * @param identities    stores the connected provider accounts
     * @throws NullPointerException if an argument is {@code null}
     */
    public HostCommands(@NotNull final UserRepository users,
                        @NotNull final OneTimeLinks links,
                        @NotNull final Sessions sessions,
                        @NotNull final ServerSettings settings,
                        @NotNull final SecurityEvents events,
                        @NotNull final List<SecondFactorReset> secondFactors,
                        @NotNull final PlatformTransactionManager transactions,
                        @NotNull final UserIdentityRepository identities) {
        this.identities = Objects.requireNonNull(identities, "identities");
        this.users = Objects.requireNonNull(users, "users");
        this.links = Objects.requireNonNull(links, "links");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.events = Objects.requireNonNull(events, "events");
        this.secondFactors = List.copyOf(secondFactors);
        this.transaction = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
    }

    /**
     * Runs a command.
     *
     * @param args the words after {@code admin}, such as {@code reset-link erik}
     * @param out  receives what the command did
     * @param err  receives why a command was not understood or failed
     * @return {@link #OK}, {@link #USAGE} or {@link #FAILED}
     * @throws NullPointerException if an argument is {@code null}
     */
    public int run(@NotNull final List<String> args, @NotNull final PrintStream out, @NotNull final PrintStream err) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(err, "err");
        final List<String> words = List.copyOf(args);
        final String command = words.isEmpty() ? "help" : words.getFirst();
        return switch (command) {
            case "reset-link" -> {
                final boolean clear = words.contains("--clear-2fa");
                final List<String> names = words.subList(1, words.size()).stream()
                        .filter(word -> !word.equals("--clear-2fa")).toList();
                if (names.size() != 1 || names.getFirst().startsWith("-")) {
                    yield usage(err, "admin reset-link needs exactly one username");
                }
                yield Objects.requireNonNull(this.transaction.execute(status -> this.resetLink(names.getFirst(),
                        clear, out, err)));
            }
            case "enable-local-login" -> words.size() != 1 ? usage(err, "admin enable-local-login takes no arguments")
                    : Objects.requireNonNull(this.transaction.execute(status -> this.enableLocalLogin(out)));
            case "grant-admin" -> words.size() != 2 ? usage(err, "admin grant-admin needs exactly one username")
                    : Objects.requireNonNull(this.transaction.execute(status -> this.grantAdmin(words.get(1), out,
                    err)));
            case "help", "--help", "-h" -> {
                out.print(HELP);
                yield OK;
            }
            default -> usage(err, "There is no command admin " + command);
        };
    }

    /**
     * Prints a recovery or invitation link and ends the account's sessions.
     *
     * @param username the account
     * @param clear    whether to remove the second factors
     * @param out      receives the link
     * @param err      receives a failure
     * @return the exit code
     */
    private int resetLink(@NotNull final String username,
                          final boolean clear,
                          @NotNull final PrintStream out,
                          @NotNull final PrintStream err) {
        final Optional<UserEntity> found = this.users.findByUsername(username);
        if (found.isEmpty()) {
            err.println("There is no user " + username + ".");
            return FAILED;
        }
        final UserEntity user = found.get();
        if (user.state() == AccountState.DISABLED) {
            err.println("The account " + username + " is disabled. Run admin grant-admin " + username
                    + " to enable it as an administrator, or enable it in the interface.");
            return FAILED;
        }
        final LinkPurpose purpose = user.state() == AccountState.INVITED ? LinkPurpose.INVITE : LinkPurpose.RECOVERY;
        final OneTimeLinks.CreatedLink link = this.links.create(user, purpose, null, SecurityEventVia.HOST,
                LinkPurpose.RECOVERY.lifetime());
        final int ended = this.sessions.endAll(user.username());
        this.events.event(SecurityEventKind.HOST_RECOVERY).subject(user).via(SecurityEventVia.HOST)
                .detail("command", clear ? "reset-link --clear-2fa" : "reset-link").detail("endedSessions", ended)
                .record();
        if (ended > 0) {
            this.events.event(SecurityEventKind.SESSIONS_ENDED).subject(user).via(SecurityEventVia.HOST)
                    .detail("endedSessions", ended).record();
        }
        out.println((purpose == LinkPurpose.INVITE ? "Invitation" : "One-time link") + " for "
                + user.displayName() + " (" + user.username() + "), valid until " + link.expiresAt()
                + ", works once:");
        out.println();
        out.println("  " + link.url());
        out.println();
        if (!link.absolute()) {
            out.println("The server's public address is not set: put it in front of the link, for example");
            out.println("http://localhost:8080" + link.url());
        }
        out.println(purpose == LinkPurpose.INVITE ? "Open it in a browser to choose how to sign in."
                : "Open it in a browser and choose a new password.");
        out.println("Sessions ended: " + ended + ".");
        if (clear) {
            this.clearSecondFactors(user, out);
        }
        return OK;
    }

    /**
     * Removes the second factors of an account.
     *
     * @param user the account
     * @param out  receives what was removed
     */
    private void clearSecondFactors(@NotNull final UserEntity user, @NotNull final PrintStream out) {
        if (this.secondFactors.isEmpty()) {
            out.println("This server keeps no second factors, so there were none to remove.");
            return;
        }
        for (final SecondFactorReset reset : this.secondFactors) {
            final int removed = reset.clear(user);
            if (removed > 0) {
                this.events.event(SecurityEventKind.SECOND_FACTOR_REMOVED).subject(user).via(SecurityEventVia.HOST)
                        .detail("factor", reset.factor()).detail("count", removed).record();
            }
            out.println("Second factors removed (" + reset.factor() + "): " + removed + ".");
        }
    }

    /**
     * Lets everyone sign in with a password again.
     *
     * @param out receives what changed
     * @return the exit code
     */
    private int enableLocalLogin(@NotNull final PrintStream out) {
        final boolean changed = this.settings.changeLocalLoginFromHost(LocalLoginPolicy.EVERYONE);
        this.events.event(SecurityEventKind.HOST_RECOVERY).via(SecurityEventVia.HOST)
                .detail("command", "enable-local-login").record();
        out.println(changed ? "Everyone with a password can sign in with it again."
                : "Everyone with a password could already sign in with it; nothing changed.");
        return OK;
    }

    /**
     * Makes an account an administrator, enabling it if it is disabled.
     *
     * @param username the account
     * @param out      receives what changed
     * @param err      receives a failure
     * @return the exit code
     */
    private int grantAdmin(@NotNull final String username,
                           @NotNull final PrintStream out,
                           @NotNull final PrintStream err) {
        final Optional<UserEntity> found = this.users.findByUsername(username);
        if (found.isEmpty()) {
            err.println("There is no user " + username + ".");
            return FAILED;
        }
        final UserEntity user = found.get();
        this.events.event(SecurityEventKind.HOST_RECOVERY).subject(user).via(SecurityEventVia.HOST)
                .detail("command", "grant-admin").record();
        if (user.state() == AccountState.DISABLED) {
            user.changeState(AccountService.enabledState(user, this.identities.existsByUserId(user.id())));
            this.events.event(SecurityEventKind.ACCOUNT_ENABLED).subject(user).via(SecurityEventVia.HOST)
                    .detail("state", user.state()).record();
            out.println("The account " + username + " was disabled and is enabled again.");
        }
        if (user.administrator()) {
            out.println(user.displayName() + " (" + username + ") is an administrator already.");
        } else {
            user.changeAdministrator(true);
            this.events.event(SecurityEventKind.ADMINISTRATOR_GRANTED).subject(user).via(SecurityEventVia.HOST)
                    .record();
            out.println(user.displayName() + " (" + username + ") is an administrator now.");
        }
        this.users.saveAndFlush(user);
        if (user.state() == AccountState.INVITED) {
            out.println("The account has not accepted its invitation yet: run admin reset-link " + username
                    + " to print it.");
        }
        return OK;
    }

    /**
     * Reports a command that was not understood.
     *
     * @param err     receives the report
     * @param problem what was wrong
     * @return {@link #USAGE}
     */
    private static int usage(@NotNull final PrintStream err, @NotNull final String problem) {
        err.println(problem + ".");
        err.println();
        err.print(HELP);
        return USAGE;
    }
}
