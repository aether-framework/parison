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

package de.splatgames.parison.server.identity.securitylog.service;

import de.splatgames.parison.server.common.actor.AgentCarrier;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.securitylog.dto.SecurityEventViews;
import de.splatgames.parison.server.identity.securitylog.persistence.SecurityEventEntity;
import de.splatgames.parison.server.identity.securitylog.persistence.SecurityEventRepository;
import jakarta.persistence.criteria.Predicate;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Writes and reads the security log.
 *
 * <h2>Writing</h2>
 * <p>Code that signs somebody in, changes an account, creates a link or changes a setting writes an entry with
 * {@link #event(SecurityEventKind)}: it names the {@linkplain SecurityEventKind kind}, the actor and the subject, adds
 * short details, and ends with {@link Entry#record()} or {@link Entry#recordAlone()}.
 *
 * <pre>{@code
 * events.event(SecurityEventKind.ACCOUNT_DISABLED).actor(administrator).subject(user)
 *         .detail("endedSessions", ended).record();
 * }</pre>
 *
 * <ul>
 *   <li>{@link Entry#record()} joins the caller's transaction, so the entry is kept exactly when the change is. Use it
 *       for everything that happened.</li>
 *   <li>{@link Entry#recordAlone()} writes the entry in a transaction of its own, so it is kept even when the caller
 *       then throws and rolls back. Use it for refusals: a failed sign-in, a refused link, the last-administrator
 *       protection.</li>
 * </ul>
 *
 * <p>Inside a request the entry takes the request's network address and user agent, and its way
 * ({@link SecurityEventVia#BROWSER} or {@link SecurityEventVia#API_TOKEN}) from the request's authentication; outside
 * one it is {@link SecurityEventVia#SERVER}. {@link Entry#via(SecurityEventVia)} overrides the way, which the host
 * commands do with {@link SecurityEventVia#HOST}.
 *
 * <p><strong>Never pass a secret</strong> as a detail: no password, token, code, link or key. Details are names,
 * counts, states and roles. A detail name is a camelCase word; a value longer than {@value #MAX_DETAIL_LENGTH}
 * characters is cut.
 *
 * <h2>Reading</h2>
 * <p>{@link #page} returns the log newest first, filtered by person, kinds and time, for server administrators only.
 *
 * <p>The service is thread-safe; an {@link Entry} belongs to the thread that started it and is used once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SecurityEventKind
 */
@Service
public class SecurityEvents {

    /**
     * The largest number of characters of a detail value; longer values are cut.
     */
    public static final int MAX_DETAIL_LENGTH = 200;

    /**
     * The largest number of entries of a page.
     */
    public static final int MAX_PAGE = 200;

    /**
     * The number of entries of a page when the request names none.
     */
    public static final int DEFAULT_PAGE = 50;

    /**
     * The largest number of characters of a stored user agent.
     */
    private static final int MAX_USER_AGENT = 256;

    /**
     * The largest number of characters of a stored network address.
     */
    private static final int MAX_ADDRESS = 64;

    /**
     * The form of a detail name.
     */
    private static final Pattern DETAIL_NAME = Pattern.compile("[a-z][A-Za-z0-9]{0,31}");

    /**
     * Stores the entries.
     */
    @NotNull
    private final SecurityEventRepository repository;

    /**
     * Names the accounts of a page by their display names.
     */
    @NotNull
    private final UserRepository users;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Runs a write in the caller's transaction, or in a new one without.
     */
    @NotNull
    private final TransactionTemplate joined;

    /**
     * Runs a write in a transaction of its own.
     */
    @NotNull
    private final TransactionTemplate alone;

    /**
     * Creates the service.
     *
     * @param repository   stores the entries
     * @param users        names the accounts of a page
     * @param clock        the source of timestamps
     * @param transactions runs the writes
     * @throws NullPointerException if an argument is {@code null}
     */
    public SecurityEvents(@NotNull final SecurityEventRepository repository,
                          @NotNull final UserRepository users,
                          @NotNull final Clock clock,
                          @NotNull final PlatformTransactionManager transactions) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.users = Objects.requireNonNull(users, "users");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.joined = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.alone = new TransactionTemplate(transactions);
        this.alone.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Starts an entry.
     *
     * @param kind what happened
     * @return the entry, to complete and record
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    public Entry event(@NotNull final SecurityEventKind kind) {
        return new Entry(Objects.requireNonNull(kind, "kind"));
    }

    /**
     * Returns through what the current thread's work arrived, as an entry started now would record it.
     *
     * @return {@link SecurityEventVia#BROWSER} or {@link SecurityEventVia#API_TOKEN} inside a request,
     *         {@link SecurityEventVia#SERVER} outside one
     */
    @NotNull
    public SecurityEventVia currentVia() {
        return new Entry(SecurityEventKind.SETTINGS_CHANGED).requestVia;
    }

    /**
     * Returns a page of the log, newest first.
     *
     * @param viewer the user asking
     * @param filter which entries to return
     * @return the page
     * @throws ApiException with status 403 if {@code viewer} is no active administrator
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public SecurityEventViews.Page page(@NotNull final UserEntity viewer, @NotNull final Filter filter) {
        if (!viewer.active() || !viewer.administrator()) {
            throw ApiException.forbidden("Only administrators read the security log");
        }
        Objects.requireNonNull(filter, "filter");
        final Specification<SecurityEventEntity> specification = this.specification(filter);
        final List<SecurityEventEntity> found = this.repository.findAll(specification,
                PageRequest.of(0, filter.limit() + 1, Sort.by(Sort.Direction.DESC, "id"))).getContent();
        final boolean more = found.size() > filter.limit();
        final List<SecurityEventEntity> page = more ? found.subList(0, filter.limit()) : found;
        final Set<UUID> ids = new HashSet<>();
        for (final SecurityEventEntity entry : page) {
            if (entry.actorId() != null) {
                ids.add(entry.actorId());
            }
            if (entry.subjectId() != null) {
                ids.add(entry.subjectId());
            }
        }
        final Map<UUID, String> names = this.users.findAllById(ids).stream()
                .collect(Collectors.toMap(UserEntity::id, UserEntity::displayName));
        final List<SecurityEventViews.Event> events = page.stream().map(entry -> view(entry, names)).toList();
        return new SecurityEventViews.Page(events, more ? page.getLast().id() : null);
    }

    /**
     * Builds the query of a filter.
     *
     * @param filter the filter
     * @return the specification
     */
    @NotNull
    private Specification<SecurityEventEntity> specification(@NotNull final Filter filter) {
        final Optional<UUID> personId = filter.person() == null ? Optional.empty()
                : this.users.findByUsername(filter.person()).map(UserEntity::id);
        return (root, query, builder) -> {
            final List<Predicate> predicates = new ArrayList<>();
            if (filter.person() != null) {
                predicates.add(personId.map(id -> builder.or(builder.equal(root.get("actorId"), id),
                        builder.equal(root.get("subjectId"), id))).orElseGet(() -> builder.or(
                        builder.equal(root.get("actorUsername"), filter.person()),
                        builder.equal(root.get("subjectUsername"), filter.person()))));
            }
            if (!filter.kinds().isEmpty()) {
                predicates.add(root.get("kind").in(filter.kinds().stream().map(Enum::name).toList()));
            }
            if (filter.since() != null) {
                predicates.add(builder.greaterThan(root.get("occurredAt"), filter.since()));
            }
            if (filter.until() != null) {
                predicates.add(builder.lessThanOrEqualTo(root.get("occurredAt"), filter.until()));
            }
            if (filter.before() != null) {
                predicates.add(builder.lessThan(root.get("id"), filter.before()));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }

    /**
     * Describes an entry.
     *
     * @param entry the entry
     * @param names the current display names of the named accounts, by id
     * @return the description
     */
    @NotNull
    private static SecurityEventViews.Event view(@NotNull final SecurityEventEntity entry,
                                                 @NotNull final Map<UUID, String> names) {
        final Map<String, String> details = new LinkedHashMap<>();
        final JsonNode tree = JsonText.read(entry.details());
        for (final Map.Entry<String, JsonNode> property : tree.properties()) {
            details.put(property.getKey(), property.getValue().asString());
        }
        return new SecurityEventViews.Event(entry.id(), entry.occurredAt(), entry.kind(), entry.via(),
                person(entry.actorUsername(), entry.actorId(), names),
                person(entry.subjectUsername(), entry.subjectId(), names), entry.address(), entry.userAgent(),
                Collections.unmodifiableMap(details));
    }

    /**
     * Describes a person named in an entry.
     *
     * @param username the username stored with the entry, or {@code null}
     * @param id       the account id stored with the entry, or {@code null}
     * @param names    the current display names by id
     * @return the person, or {@code null} if the entry names none
     */
    @Nullable
    private static SecurityEventViews.Person person(@Nullable final String username,
                                                    @Nullable final UUID id,
                                                    @NotNull final Map<UUID, String> names) {
        if (username == null) {
            return null;
        }
        return new SecurityEventViews.Person(username, id == null ? null : names.get(id));
    }

    /**
     * Stores an entry.
     *
     * @param entry the completed entry
     * @param own   whether to write it in a transaction of its own
     */
    private void write(@NotNull final Entry entry, final boolean own) {
        final ObjectNode details = JsonNodeFactory.instance.objectNode();
        entry.details.forEach(details::put);
        final SecurityEventEntity stored = new SecurityEventEntity(this.clock.instant(), entry.kind.name(),
                entry.via().name(), entry.actor == null ? null : entry.actor.id(),
                entry.actor == null ? null : entry.actor.username(), entry.subject == null ? null : entry.subject.id(),
                entry.subject == null ? null : entry.subject.username(), entry.address, entry.userAgent,
                JsonText.write(details));
        (own ? this.alone : this.joined).executeWithoutResult(status -> this.repository.save(stored));
    }

    /**
     * Cuts a text to a length.
     *
     * @param text      the text, or {@code null}
     * @param maxLength the largest length
     * @return the text, cut, or {@code null}
     */
    @Nullable
    private static String cut(@Nullable final String text, final int maxLength) {
        if (text == null) {
            return null;
        }
        final String printable = text.replaceAll("\\p{Cntrl}", " ");
        return printable.length() <= maxLength ? printable : printable.substring(0, maxLength);
    }

    /**
     * Which entries a page returns. Every filter is optional; together they must all match.
     *
     * @param person the username of a person who acted or whom the entry concerns, or {@code null} for everyone; an
     *               existing account is matched by its id, a username no account has by the stored username
     * @param kinds  the kinds to return, or empty for every kind
     * @param since  only entries after this time, or {@code null}
     * @param until  only entries at or before this time, or {@code null}
     * @param before only entries numbered below this one, the {@code next} of the previous page, or {@code null}
     * @param limit  the largest number of entries, 1 to {@value SecurityEvents#MAX_PAGE}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Filter(@Nullable String person,
                         @NotNull @Unmodifiable Set<SecurityEventKind> kinds,
                         @Nullable Instant since,
                         @Nullable Instant until,
                         @Nullable Long before,
                         int limit) {

        /**
         * Checks the filter and copies the kinds.
         *
         * @throws NullPointerException     if {@code kinds} is or contains {@code null}
         * @throws IllegalArgumentException if {@code limit} is outside 1 to {@value SecurityEvents#MAX_PAGE}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Filter {
            kinds = Set.copyOf(kinds);
            if (limit < 1 || limit > MAX_PAGE) {
                throw new IllegalArgumentException("The limit " + limit + " is outside 1 to " + MAX_PAGE);
            }
        }
    }

    /**
     * An entry being written: started by {@link #event}, completed with the actor, the subject and details, and
     * ended by {@link #record()} or {@link #recordAlone()}.
     *
     * <p>An entry is not thread-safe and is recorded once; it captures the request it was started in.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public final class Entry {

        /**
         * What happened.
         */
        @NotNull
        private final SecurityEventKind kind;

        /**
         * The details by name, in the order they were added.
         */
        @NotNull
        private final Map<String, String> details = new LinkedHashMap<>();

        /**
         * The network address of the request, or {@code null}.
         */
        @Nullable
        private final String address;

        /**
         * The user agent of the request, or {@code null}.
         */
        @Nullable
        private final String userAgent;

        /**
         * The way taken from the request, or {@link SecurityEventVia#SERVER} outside one.
         */
        @NotNull
        private final SecurityEventVia requestVia;

        /**
         * The way set by {@link #via(SecurityEventVia)}, or {@code null}.
         */
        @Nullable
        private SecurityEventVia overriddenVia;

        /**
         * Who acted, or {@code null}.
         */
        @Nullable
        private UserEntity actor;

        /**
         * Whom it concerns, or {@code null}.
         */
        @Nullable
        private UserEntity subject;

        /**
         * Whether the entry was recorded.
         */
        private boolean recorded;

        /**
         * Starts an entry and captures the current request.
         *
         * @param kind what happened
         */
        private Entry(@NotNull final SecurityEventKind kind) {
            this.kind = kind;
            final RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
            if (attributes instanceof final ServletRequestAttributes servlet) {
                final HttpServletRequest request = servlet.getRequest();
                this.address = cut(request.getRemoteAddr(), MAX_ADDRESS);
                this.userAgent = cut(request.getHeader("User-Agent"), MAX_USER_AGENT);
                final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
                this.requestVia = authentication instanceof AgentCarrier ? SecurityEventVia.AGENT
                        : authentication != null && authentication.getDetails() instanceof CurrentUser.ApiTokenDetails
                        ? SecurityEventVia.API_TOKEN : SecurityEventVia.BROWSER;
            } else {
                this.address = null;
                this.userAgent = null;
                this.requestVia = SecurityEventVia.SERVER;
            }
        }

        /**
         * Names who acted.
         *
         * @param who the acting account, or {@code null} if nobody signed in acted
         * @return this entry
         */
        @NotNull
        public Entry actor(@Nullable final UserEntity who) {
            this.actor = who;
            return this;
        }

        /**
         * Names whose account it concerns.
         *
         * @param whom the account, or {@code null} if it concerns none
         * @return this entry
         */
        @NotNull
        public Entry subject(@Nullable final UserEntity whom) {
            this.subject = whom;
            return this;
        }

        /**
         * Names the same account as actor and subject, for what somebody did to their own account.
         *
         * @param self the account
         * @return this entry
         * @throws NullPointerException if {@code self} is {@code null}
         */
        @NotNull
        public Entry self(@NotNull final UserEntity self) {
            Objects.requireNonNull(self, "self");
            this.actor = self;
            this.subject = self;
            return this;
        }

        /**
         * Adds a detail; never a secret.
         *
         * @param name  the detail's name, a camelCase word
         * @param value the value, written with {@code toString} and cut to {@value SecurityEvents#MAX_DETAIL_LENGTH}
         *              characters, or {@code null} to add nothing
         * @return this entry
         * @throws IllegalArgumentException if {@code name} is not a camelCase word of at most 32 characters
         * @throws NullPointerException     if {@code name} is {@code null}
         */
        @NotNull
        public Entry detail(@NotNull final String name, @Nullable final Object value) {
            if (!DETAIL_NAME.matcher(Objects.requireNonNull(name, "name")).matches()) {
                throw new IllegalArgumentException("The detail name " + name + " is not a camelCase word");
            }
            if (value != null) {
                this.details.put(name, Objects.requireNonNull(cut(value.toString(), MAX_DETAIL_LENGTH)));
            }
            return this;
        }

        /**
         * Sets through what it happened, instead of what the request says.
         *
         * @param way the way, for example {@link SecurityEventVia#HOST}
         * @return this entry
         * @throws NullPointerException if {@code way} is {@code null}
         */
        @NotNull
        public Entry via(@NotNull final SecurityEventVia way) {
            this.overriddenVia = Objects.requireNonNull(way, "way");
            return this;
        }

        /**
         * Writes the entry in the caller's transaction, so it is kept exactly when the caller's change is.
         *
         * @throws IllegalStateException if the entry was recorded already
         */
        public void record() {
            this.finish();
            SecurityEvents.this.write(this, false);
        }

        /**
         * Writes the entry in a transaction of its own, so it is kept even if the caller's transaction rolls back.
         *
         * @throws IllegalStateException if the entry was recorded already
         */
        public void recordAlone() {
            this.finish();
            SecurityEvents.this.write(this, true);
        }

        /**
         * Returns through what it happened.
         *
         * @return the way
         */
        @NotNull
        private SecurityEventVia via() {
            return this.overriddenVia == null ? this.requestVia : this.overriddenVia;
        }

        /**
         * Marks the entry recorded.
         *
         * @throws IllegalStateException if it was recorded already
         */
        private void finish() {
            if (this.recorded) {
                throw new IllegalStateException("The security event " + this.kind + " was recorded already");
            }
            this.recorded = true;
        }
    }
}
