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

package de.splatgames.parison.server.content.document.persistence;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Tells whether the server has ever known a document of an id, so a creation that arrives again makes nothing.
 *
 * <p>A document is known while it exists in any project, while it lies in the trash, and after it left the trash for
 * good: every creation is recorded in the activity, which keeps the ids of documents that are gone for as long as
 * their project exists.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class KnownDocuments {

    /**
     * Counts the places that name a document id; each part is answered by an index.
     */
    private static final String PLACES = "select (select count(*) from document where id = :id) "
            + "+ (select count(*) from document_change where document_id = :id)";

    /**
     * Runs the query.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the repository.
     *
     * @param jdbc runs the query
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public KnownDocuments(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Tells whether a document of an id exists, lies in the trash or ever existed.
     *
     * @param id the document id
     * @return {@code true} if the id was used
     */
    public boolean contains(@NotNull final UUID id) {
        final Long places = this.jdbc.queryForObject(PLACES, new MapSqlParameterSource("id", id), Long.class);
        return places != null && places > 0;
    }
}
