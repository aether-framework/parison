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

package de.splatgames.parison.server.identity.profile.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Merges a change into a namespace's preferences and keeps when each setting last changed, so a change written late
 * never undoes a newer change of the same setting.
 *
 * <h2>Merging</h2>
 * A change is a JSON merge patch: a key with {@code null} removes the key, any other value sets it. With {@code deep},
 * as for a document's preferences, an object merges into an object (RFC 7396), so two devices that change different
 * settings of one preference keep both changes; where there is no object yet, it merges into an empty one, so a
 * {@code null} inside it removes and is never stored. Without it, as for project preferences, a key's value is
 * replaced.
 *
 * <h2>When settings changed</h2>
 * Each setting the change writes is a path: the keys from the namespace's object down to the value, joined by
 * {@code /}. The merge keeps the time of each path's last change. A value of the change whose time is older than the
 * last change of its path, of a path above it or of a path below it is left out; the change's other values still
 * apply. Times older than {@link #KEPT} are forgotten, as no client writes a change that old.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PreferenceMerge {

    /**
     * How long the time of a setting's last change is kept.
     */
    static final Duration KEPT = Duration.ofHours(1);

    /**
     * Creates no instance; the class holds static methods only.
     */
    private PreferenceMerge() {
        // Static methods only.
    }

    /**
     * Merges a change into preferences, leaving out values older than the last change of their setting.
     *
     * @param target  the preferences, changed in place
     * @param patch   the change, a JSON object
     * @param deep    whether objects merge into objects
     * @param changes the time of each path's last change in epoch milliseconds, changed in place
     * @param at      when the change was made, in epoch milliseconds
     * @param now     the time now, in epoch milliseconds
     */
    static void apply(@NotNull final ObjectNode target,
                      @NotNull final JsonNode patch,
                      final boolean deep,
                      @NotNull final ObjectNode changes,
                      final long at,
                      final long now) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(patch, "patch");
        Objects.requireNonNull(changes, "changes");
        final List<String> old = new ArrayList<>();
        for (final Map.Entry<String, JsonNode> entry : changes.properties()) {
            if (!entry.getValue().isNumber() || entry.getValue().longValue() < now - KEPT.toMillis()) {
                old.add(entry.getKey());
            }
        }
        old.forEach(changes::remove);
        merge(target, patch, deep, changes, at, "");
    }

    /**
     * Merges one object of a change into one object of the preferences.
     *
     * @param target  the object of the preferences
     * @param patch   the object of the change
     * @param deep    whether objects merge into objects
     * @param changes the times of the paths' last changes
     * @param at      when the change was made
     * @param prefix  the path of the objects, empty at the top
     */
    private static void merge(@NotNull final ObjectNode target,
                              @NotNull final JsonNode patch,
                              final boolean deep,
                              @NotNull final ObjectNode changes,
                              final long at,
                              @NotNull final String prefix) {
        for (final Map.Entry<String, JsonNode> entry : patch.properties()) {
            final String key = entry.getKey();
            final JsonNode value = entry.getValue();
            final String path = prefix + "/" + key.replace("~", "~0").replace("/", "~1");
            final JsonNode old = target.get(key);
            if (deep && value.isObject() && old != null && old.isObject()) {
                merge((ObjectNode) old, value, true, changes, at, path);
                continue;
            }
            if (at < latest(changes, path)) {
                continue;
            }
            final List<String> below = new ArrayList<>();
            for (final String recorded : changes.propertyNames()) {
                if (recorded.startsWith(path + "/")) {
                    below.add(recorded);
                }
            }
            below.forEach(changes::remove);
            if (deep && value.isObject() && !value.isEmpty()) {
                // An object where none is yet merges into an empty one, so its nulls remove and are never stored, and
                // each of its values gets its own time.
                merge(target.putObject(key), value, true, changes, at, path);
                continue;
            }
            if (value.isNull()) {
                target.remove(key);
            } else {
                target.set(key, value);
            }
            changes.put(path, at);
        }
    }

    /**
     * Returns the time of the last change of a path, of a path above it or of a path below it.
     *
     * @param changes the times of the paths' last changes
     * @param path    the path
     * @return the latest of those times, or {@link Long#MIN_VALUE} when none was kept
     */
    private static long latest(@NotNull final ObjectNode changes, @NotNull final String path) {
        long latest = Long.MIN_VALUE;
        for (final Map.Entry<String, JsonNode> entry : changes.properties()) {
            final String recorded = entry.getKey();
            if (recorded.equals(path) || path.startsWith(recorded + "/") || recorded.startsWith(path + "/")) {
                latest = Math.max(latest, entry.getValue().longValue());
            }
        }
        return latest;
    }
}
