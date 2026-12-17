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
package de.splatgames.parison.server.content.document.following;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.write.ContentFollower;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.server.content.document.following.persistence.FollowingStore;
import de.splatgames.parison.server.content.document.service.DocumentProgress;
import de.splatgames.parison.server.content.document.service.DocumentRewriter;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Everything of a pass that runs the code of a module: what an owner says, and what a following document becomes.
 *
 * <p>All of it runs in {@link FollowerCalls}, from decoded input to encoded result, and touches neither the database
 * nor the state of the pass. A failure never leaves this class as an exception; it is logged and part of the answer.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
class FollowerWork {

    /**
     * Logs the failures of modules.
     */
    private static final Logger LOG = LoggerFactory.getLogger(FollowerWork.class);

    /**
     * Calls the modules.
     */
    @NotNull
    private final FollowerCalls calls;

    /**
     * The contributions of the installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Reads and writes content.
     */
    @NotNull
    private final DocumentRewriter rewriter;

    /**
     * Computes the progress and work of what is stored.
     */
    @NotNull
    private final DocumentProgress progress;

    /**
     * Creates the component.
     *
     * @param calls    calls the modules
     * @param registry the contributions of the installed modules
     * @param rewriter reads and writes content
     * @param progress computes the progress and work of what is stored
     */
    FollowerWork(@NotNull final FollowerCalls calls, @NotNull final ModuleRegistry registry,
                 @NotNull final DocumentRewriter rewriter, @NotNull final DocumentProgress progress) {
        this.calls = calls;
        this.registry = registry;
        this.rewriter = rewriter;
        this.progress = progress;
    }

    /**
     * Asks a follower what of an owner matters, and whether that changed.
     *
     * @param <T>       the content type of the following documents
     * @param <P>       what matters
     * @param terms     how long it may take and what is known already
     * @param projectId the project
     * @param enabled   the modules the project uses
     * @param type      the following type
     * @param follower  its follower
     * @param subject   the owner, whose module is at work in the project
     * @return the answer
     */
    @NotNull
    @SuppressWarnings("unchecked")
    <T, P extends Record> Look<P> look(@NotNull final Terms terms, @NotNull final UUID projectId,
                                       @NotNull final Set<ModuleId> enabled, @NotNull final DocumentDefinition<T> type,
                                       @NotNull final ContentFollower<T, P> follower,
                                       @NotNull final Subject subject) {
        final String name = type.type().id();
        final LookedAt from = new LookedAt(name, subject.id, subject.version, enabled);
        final Object known = terms.known(from);
        if (known != null) {
            return (Look<P>) known;
        }
        final OwnerDocument now = subject.now();
        final OwnerDocument before = subject.before();
        Look<P> look;
        try {
            look = this.calls.call(projectId + " " + name, terms.deadline(),
                    () -> this.look(projectId, enabled, name, follower, now, before));
        } catch (final Overdue late) {
            subject.renew();
            look = new Look<>(this.late(terms, late), null);
        }
        if (look.answer() != Answer.UNREAD) {
            terms.keep(from, look, false);
        }
        return look;
    }

    /**
     * Lets one document follow owners.
     *
     * @param <T>       the content type
     * @param terms     how long it may take and what is known already
     * @param projectId the project
     * @param enabled   the modules the project uses
     * @param type      its type
     * @param id        the document
     * @param row       how it is stored
     * @param steps     the steps to take
     * @return what it becomes
     */
    @NotNull
    <T> Followed follow(@NotNull final Terms terms, @NotNull final UUID projectId,
                        @NotNull final Set<ModuleId> enabled, @NotNull final DocumentDefinition<T> type,
                        @NotNull final UUID id, @NotNull final FollowingStore.Row row,
                        @NotNull final List<Step<T, ?>> steps) {
        final Map<UUID, Long> owners = new HashMap<>();
        steps.forEach(step -> owners.put(step.owner(), step.version()));
        final FollowedIn from = new FollowedIn(id, row.version(), owners, enabled);
        if (terms.known(from) instanceof final Followed known) {
            return known;
        }
        Followed followed;
        try {
            followed = this.calls.call(projectId + " " + type.type().id(), terms.deadline(),
                    () -> this.follow(type, id, row, steps));
        } catch (final Overdue late) {
            followed = new Followed(this.late(terms, late), null, null, null, Set.of());
        }
        terms.keep(from, followed, followed.answer() == Answer.CARES);
        return followed;
    }

    /**
     * Says what to do about a call that did not return.
     *
     * @param terms how long it might take
     * @param late  what happened
     * @return {@link Answer#FAILED} if even the background waited in vain, or {@link Answer#LATER}
     */
    @NotNull
    private Answer late(@NotNull final Terms terms, @NotNull final Overdue late) {
        if (late.abandoned() && !terms.writes()) {
            LOG.warn("A follower is left behind: {}", late.getMessage());
            return Answer.FAILED;
        }
        LOG.debug("What follows is put off: {}", late.getMessage());
        return Answer.LATER;
    }

    /**
     * Asks a follower what of an owner matters, on the thread of the call.
     *
     * @param <P>       what matters
     * @param projectId the project
     * @param enabled   the modules the project uses
     * @param type      the id of the following type
     * @param follower  its follower
     * @param now       the owner as it is stored now
     * @param before    the owner before the write, or {@code null} to follow it whatever it said before
     * @return the answer
     */
    @NotNull
    private <P extends Record> Look<P> look(@NotNull final UUID projectId, @NotNull final Set<ModuleId> enabled,
                                            @NotNull final String type, @NotNull final ContentFollower<?, P> follower,
                                            @NotNull final OwnerDocument now, @Nullable final OwnerDocument before) {
        final AtomicBoolean failed = new AtomicBoolean();
        final Extensions extensions = this.registry.extensions(enabled, failure -> {
            LOG.warn("A contribution failed while the content of project {} was followed: {}", projectId, failure);
            failed.set(true);
        });
        final Optional<P> part;
        try {
            part = Objects.requireNonNull(follower.part(now, extensions), "part");
            if (now.failure() != null) {
                throw now.failure();
            }
        } catch (final RuntimeException | LinkageError | AssertionError | StackOverflowError failure) {
            if (now.failure() instanceof Subject.Unread) {
                return new Look<>(Answer.UNREAD, null);
            }
            LOG.warn("Document {} could not be read for {}; its rows there are owed", now.ref().id(), type, failure);
            return new Look<>(Answer.FAILED, null);
        }
        if (failed.get()) {
            return new Look<>(Answer.FAILED, null);
        }
        if (part.isEmpty()) {
            return new Look<>(Answer.PASSES, null);
        }
        if (before != null) {
            try {
                if (follower.part(before, extensions).equals(part) && !failed.get() && before.failure() == null) {
                    return new Look<>(Answer.PASSES, null);
                }
            } catch (final RuntimeException | LinkageError | AssertionError | StackOverflowError unknown) {
                LOG.debug("What document {} said before is not known; it is followed", now.ref().id(), unknown);
            }
        }
        return new Look<>(Answer.CARES, part.get());
    }

    /**
     * Lets one document follow owners, on the thread of the call.
     *
     * @param <T>   the content type
     * @param type  its type
     * @param id    the document
     * @param row   how it is stored
     * @param steps the steps to take
     * @return what it becomes
     */
    @NotNull
    private <T> Followed follow(@NotNull final DocumentDefinition<T> type, @NotNull final UUID id,
                                @NotNull final FollowingStore.Row row, @NotNull final List<Step<T, ?>> steps) {
        final Set<UUID> failed = new HashSet<>();
        try {
            final JsonNode before = this.rewriter.current(type, row.content(), row.dataVersion());
            final JsonNode after = this.after(type, id, this.rewriter.decode(type, before), steps, failed);
            if (after == null || after.equals(before)) {
                return new Followed(Answer.PASSES, null, null, null, failed);
            }
            return new Followed(Answer.CARES, before, after, this.progress.compute(type, after), failed);
        } catch (final RuntimeException | LinkageError | AssertionError | StackOverflowError failure) {
            LOG.warn("Document {} of {} could not follow its owners; its rows are owed", id, type.type().id(), failure);
            return new Followed(Answer.FAILED, null, null, null, failed);
        }
    }

    /**
     * Takes the steps of a document, leaving out those that fail.
     *
     * @param <T>     the content type
     * @param type    its type
     * @param id      the document
     * @param content its content
     * @param steps   the steps
     * @param failed  receives the owners whose steps fail
     * @return the content to store, or {@code null} if it is in step already
     * @throws RuntimeException if the follower's comparison or codec fails even step by step
     */
    @Nullable
    private <T> JsonNode after(@NotNull final DocumentDefinition<T> type, @NotNull final UUID id,
                               @NotNull final T content, @NotNull final List<Step<T, ?>> steps,
                               @NotNull final Set<UUID> failed) {
        T followed = this.take(type, id, content, steps, steps.size() == 1, failed);
        if (followed.equals(content)) {
            return null;
        }
        try {
            return this.rewriter.encode(type, followed);
        } catch (final RuntimeException | LinkageError | AssertionError | StackOverflowError unfit) {
            // One owner's rows do not fit; the others still get theirs.
            LOG.debug("The rows of {} do not encode together; they are tried one by one", id, unfit);
            followed = this.take(type, id, content, steps, true, failed);
            return followed.equals(content) ? null : this.rewriter.encode(type, followed);
        }
    }

    /**
     * Takes steps one after the other; an owner whose step fails is left out and the next one goes on from before it.
     *
     * @param <T>     the content type
     * @param type    the type of the document
     * @param id      the document
     * @param content its content
     * @param steps   the steps
     * @param encode  whether each result must encode to be kept
     * @param failed  receives the owners whose steps fail
     * @return the content in step
     */
    @NotNull
    private <T> T take(@NotNull final DocumentDefinition<T> type, @NotNull final UUID id, @NotNull final T content,
                       @NotNull final List<Step<T, ?>> steps, final boolean encode, @NotNull final Set<UUID> failed) {
        T now = content;
        for (final Step<T, ?> step : steps) {
            try {
                final T next = step.take(now);
                if (encode) {
                    this.rewriter.encode(type, next);
                }
                now = next;
            } catch (final RuntimeException | LinkageError | AssertionError | StackOverflowError failure) {
                LOG.warn("Document {} of {} failed to follow {}; its rows are owed", id, type.type().id(),
                        step.owner(), failure);
                failed.add(step.owner());
            }
        }
        return now;
    }

    /**
     * How a call of a module went.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Answer {

        /**
         * There is something to follow, or to store.
         */
        CARES,

        /**
         * There is nothing to do.
         */
        PASSES,

        /**
         * The owner's content is needed first.
         */
        UNREAD,

        /**
         * It failed, and trying again shortly would not help.
         */
        FAILED,

        /**
         * There was no time for it.
         */
        LATER
    }

    /**
     * What a follower says about an owner.
     *
     * @param <P>    what matters
     * @param answer how it went
     * @param part   what matters, or {@code null} unless the answer is {@link Answer#CARES}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Look<P extends Record>(@NotNull Answer answer, @Nullable P part) {
    }

    /**
     * What a following document becomes.
     *
     * @param answer   how it went
     * @param before   its content until now in the current data version, or {@code null} unless it changed
     * @param after    its new content, or {@code null} unless it changed
     * @param measured its new progress and work, or {@code null} unless it changed
     * @param failed   the owners whose steps failed and are left out of it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Followed(@NotNull Answer answer, @Nullable JsonNode before, @Nullable JsonNode after,
                    @Nullable DocumentProgress.Computed measured, @NotNull Set<UUID> failed) {
    }

    /**
     * What every document of a following type does for one owner.
     *
     * @param <T>      the content type of the following document
     * @param <P>      what of the owner matters
     * @param owner    the owner
     * @param version  the version of the owner
     * @param follower the follower
     * @param part     what of the owner matters
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Step<T, P extends Record>(@NotNull UUID owner, long version, @NotNull ContentFollower<T, P> follower,
                                     @NotNull P part) {

        /**
         * Follows the owner.
         *
         * @param content the content
         * @return the content in step
         * @throws NullPointerException if the follower returned nothing
         */
        @NotNull
        T take(@NotNull final T content) {
            return Objects.requireNonNull(this.follower.follow(content, DocumentRef.of(this.owner.toString()),
                    this.part), "follower result");
        }
    }

    /**
     * What an answer about an owner was worked out from.
     *
     * @param type    the following type
     * @param owner   the owner
     * @param version the version of the owner
     * @param enabled the modules the project used
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LookedAt(@NotNull String type, @NotNull UUID owner, long version,
                            @NotNull Set<ModuleId> enabled) {
    }

    /**
     * What the new content of a document was worked out from.
     *
     * @param id      the document
     * @param version its version
     * @param owners  the owners it followed, with their versions
     * @param enabled the modules the project used
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FollowedIn(@NotNull UUID id, long version, @NotNull Map<UUID, Long> owners,
                              @NotNull Set<ModuleId> enabled) {
    }
}
