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

package de.splatgames.parison.server.content.archive.persistence;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Tells which ids this server already knows for a document or a folder, so an import keeps an archive's ids only
 * where they cannot be mistaken for something else.
 *
 * <p>An id counts as known if a document or a folder has it, if the activity of any project names it (activity keeps
 * the ids of deleted documents and folders), or if a deletion that can still be undone holds it. Reusing such an id
 * would attach another project's history to the imported entry, or block bringing the deleted one back.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class KnownIds {

    /**
     * The most ids asked for in one query, well below what databases accept as parameters.
     */
    private static final int CHUNK = 500;

    /**
     * Runs the queries.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the repository.
     *
     * @param jdbc runs the queries
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public KnownIds(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Returns the ids among the given ones this server knows.
     *
     * @param ids the ids to ask for
     * @return those that a document, a folder, any project's activity or a deletion that can still be undone uses
     */
    @NotNull
    @Unmodifiable
    public Set<UUID> among(@NotNull final Collection<UUID> ids) {
        final List<UUID> all = new ArrayList<>(ids);
        final Set<UUID> known = new HashSet<>();
        for (int start = 0; start < all.size(); start += CHUNK) {
            final MapSqlParameterSource parameters = new MapSqlParameterSource("ids",
                    all.subList(start, Math.min(all.size(), start + CHUNK)));
            known.addAll(this.jdbc.queryForList("select id from document where id in (:ids) "
                    + "union select id from folder where id in (:ids) "
                    + "union select document_id from document_change where document_id in (:ids) "
                    + "union select folder_id from document_change where folder_id in (:ids) "
                    + "union select from_folder_id from document_change where from_folder_id in (:ids) "
                    + "union select to_folder_id from document_change where to_folder_id in (:ids) "
                    + "union select id from trashed_document where id in (:ids) "
                    + "union select id from trashed_folder where id in (:ids)", parameters, UUID.class));
        }
        return Set.copyOf(known);
    }
}
