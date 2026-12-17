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
package de.splatgames.parison.server.content.document.following.persistence;

import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.workspace.activity.service.ActivityRecorder;
import de.splatgames.parison.server.workspace.activity.service.ChangeKind;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Records in the activity that a document followed others, under the person whose change caused it.
 *
 * <p>It writes the rows {@link ActivityRecorder} writes for a save, with the same joining of changes that continue
 * each other, but at once and past JPA: queued in the session they would be written by the commit of the person's own
 * save, where a failure can no longer be undone on its own. The document does not become one of the person's recent
 * documents, since they did not open it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class FollowedActivity {

    /**
     * The database.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Orders the ids of the rows.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the component.
     *
     * @param jdbc  the database
     * @param clock orders the ids of the rows
     * @throws NullPointerException if an argument is {@code null}
     */
    FollowedActivity(@NotNull final NamedParameterJdbcTemplate jdbc, @NotNull final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Records that a document this transaction holds followed others.
     *
     * @param document the document as stored
     * @param cause    who caused it; nothing is recorded if it names nobody
     * @param at       when
     */
    public void followed(@NotNull final DocumentEntity document, @NotNull final Cause cause,
                         @NotNull final Instant at) {
        if (cause.userId() == null) {
            return;
        }
        final MapSqlParameterSource values = cause.agent().bind(new MapSqlParameterSource("document", document.id()))
                .addValue("user", cause.userId()).addValue("at", at.atOffset(ZoneOffset.UTC));
        final List<Change> latest = this.jdbc.query("select id, kind, user_id, changed_at, " + Attribution.COLUMNS
                + " from document_change where document_id = :document order by changed_at desc, id desc "
                + "fetch first 1 rows only", values, Change::of);
        if (!latest.isEmpty() && latest.getFirst().continuedBy(cause, at)) {
            this.jdbc.update("update document_change set changed_at = :at where id = :id",
                    values.addValue("id", latest.getFirst().id()));
            return;
        }
        this.jdbc.update("insert into document_change (id, project_id, document_id, document_name, module_id, "
                + "type_name, user_id, " + Attribution.COLUMNS + ", kind, changed_at, subject, folder_id) values "
                + "(:id, :project, :document, :name, :module, :type, :user, " + Attribution.VALUES + ", :kind, :at, "
                + "'DOCUMENT', :folder)", values.addValue("id", UUID.fromString(OrderedIds.next(this.clock)))
                .addValue("project", document.projectId()).addValue("name", document.name())
                .addValue("module", document.moduleId()).addValue("type", document.typeName())
                .addValue("kind", ChangeKind.UPDATED.name()).addValue("folder", document.folderId()));
    }

    /**
     * The latest change of a document.
     *
     * @param id     its id
     * @param kind   what happened
     * @param userId who did it, or {@code null}
     * @param agent  the agent that did it for them
     * @param at     when
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Change(@NotNull UUID id, @NotNull String kind, @Nullable UUID userId, @NotNull Attribution agent,
                          @NotNull Instant at) {

        /**
         * Reads a row.
         *
         * @param result the result
         * @param number the number of the row
         * @return the change
         * @throws SQLException if a column cannot be read
         */
        @NotNull
        static Change of(@NotNull final ResultSet result, final int number) throws SQLException {
            return new Change(result.getObject("id", UUID.class), result.getString("kind"),
                    result.getObject("user_id", UUID.class), Attribution.read(result),
                    result.getObject("changed_at", OffsetDateTime.class).toInstant());
        }

        /**
         * Tells whether a change continues this one.
         *
         * @param cause who caused it
         * @param then  when
         * @return whether this row moves on instead of a new one
         */
        boolean continuedBy(@NotNull final Cause cause, @NotNull final Instant then) {
            return this.kind.equals(ChangeKind.UPDATED.name()) && Objects.equals(cause.userId(), this.userId)
                    && cause.agent().sameAuthor(this.agent) && !then.isBefore(this.at)
                    && !then.isAfter(this.at.plus(ActivityRecorder.COALESCE_WINDOW));
        }
    }
}
