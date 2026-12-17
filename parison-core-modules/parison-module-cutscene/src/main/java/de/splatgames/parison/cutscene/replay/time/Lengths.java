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

package de.splatgames.parison.cutscene.replay.time;

import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.cutscene.replay.fold.Places;
import de.splatgames.parison.cutscene.replay.fold.SceneMoment;
import de.splatgames.parison.cutscene.replay.fold.SceneOutline;
import de.splatgames.parison.cutscene.replay.fold.SceneSetting;
import de.splatgames.parison.cutscene.replay.fold.Standing;
import de.splatgames.parison.cutscene.replay.fold.Thing;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.field.Field;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Says how long a step takes by itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Lengths {

    /**
     * The longest time a step may take, which is a day. Whatever is longer was not meant.
     */
    static final long MAX_MILLIS = 86_400_000L;

    /**
     * The scene and what it is played on.
     */
    @NotNull
    private final SceneSetting setting;

    /**
     * Creates lengths for a scene.
     *
     * @param setting the scene and what it is played on
     */
    Lengths(@NotNull final SceneSetting setting) {
        this.setting = setting;
    }

    /**
     * Returns how long a step takes, without what lies inside it.
     *
     * @param node   the step
     * @param moment the moment it plays in
     * @return its length
     */
    @NotNull
    Length of(@NotNull final SceneOutline.Node node, @NotNull final SceneMoment moment) {
        final Length natural = natural(node, moment);
        final Length length = node.step().length().isEmpty() ? natural : new Length(
                node.step().length().getAsInt(), null, natural.route(), natural.blocked(), false);
        // Compared this way round, so that what is no number is too long as well.
        return length.millis() <= MAX_MILLIS ? length : new Length(0, new Unknown.Because(Unknown.TOO_LONG, node.id()),
                length.route(), length.blocked(), length.usual());
    }

    /**
     * Returns how long a step takes when the person did not say it.
     *
     * @param node   the step
     * @param moment the moment it plays in
     * @return its length
     */
    @NotNull
    private Length natural(@NotNull final SceneOutline.Node node, @NotNull final SceneMoment moment) {
        if (node.isForeign()) {
            return Length.unknown(Unknown.MODULE_OFF, node.id());
        }
        if (node.kind().isEmpty() || node.step().payload().isEmpty()) {
            return Length.unknown(Unknown.CANNOT_TELL, node.id());
        }
        final StepKind kind = node.kind().get();
        final JsonNode data = node.step().payload().get().data();
        final List<String> missing = kind.missing(node.step().payload().get()).stream().map(Field::id).toList();
        if (kind.length().fields().stream().anyMatch(missing::contains)) {
            return Length.unknown(Unknown.NOT_SET, node.id());
        }
        return switch (kind.length().kind()) {
            case INSTANT, MILLIS -> Length.of(kind.length().millis().orElse(0));
            case FIELD -> Length.of(millis(kind, data, kind.length().fields().getFirst()));
            case WAY -> way(node, data, kind.length().fields(), moment);
            case UNTIL_PLAYER -> Length.unknown(Unknown.PLAYER, node.id());
            case UNKNOWN -> Length.unknown(Unknown.CANNOT_TELL, node.id());
        };
    }

    /**
     * Reads a length from a field.
     *
     * @param kind  the kind of the step
     * @param data  the data of the step
     * @param field the id of the field
     * @return the milliseconds; those the field starts with where none are stored, and 0 without any
     */
    private static long millis(@NotNull final StepKind kind, @NotNull final JsonNode data,
                               @NotNull final String field) {
        final JsonNode stored = data.path(field);
        final JsonNode value = stored.isNumber() ? stored : kind.fields().resolved().stream()
                .filter(known -> known.id().equals(field)).findFirst().flatMap(Field::defaultValue)
                .orElse(JsonNodeFactory.instance.missingNode());
        return value != null && value.isNumber() ? whole(value.asDouble()) : 0;
    }

    /**
     * Returns how long somebody walks.
     *
     * @param node   the step
     * @param data   its data
     * @param fields the fields that say who walks, where to and how fast
     * @param moment the moment they start at
     * @return the length with the way
     */
    @NotNull
    private Length way(@NotNull final SceneOutline.Node node, @NotNull final JsonNode data,
                       @NotNull final List<String> fields, @NotNull final SceneMoment moment) {
        final String who = data.path(fields.getFirst()).asString("");
        final Optional<Spot> wanted = Spot.CODEC.parse(JsonNodeOps.INSTANCE, data.path(fields.get(1))).result();
        final Optional<Spot> to = wanted.flatMap(spot -> Places.resolve(this.setting, spot, moment));
        if (!moment.isSure(Thing.person(who)) || (wanted.isPresent() && !Places.isSure(wanted.get(), moment))) {
            return doubted(moment);
        }
        final Standing standing = moment.person(who);
        if (standing.spot().isEmpty() || to.isEmpty()) {
            final Optional<Spot> other = wanted.flatMap(spot -> spot.as(Spot.NEAR))
                    .flatMap(near -> moment.person(near.who()).spot());
            return Length.unknown(standing.spot().isPresent() && other.filter(this::isUnmeasured).isPresent()
                    ? Unknown.MAP_SHAPE : Unknown.CANNOT_TELL, node.id());
        }
        final Optional<Ground.Position> start = this.setting.ground().position(standing.spot().get());
        final Optional<Ground.Position> goal = this.setting.ground().position(to.get());
        if (start.isEmpty() || goal.isEmpty()) {
            return Length.unknown(isUnmeasured(standing.spot().get()) || isUnmeasured(to.get())
                    ? Unknown.MAP_SHAPE : Unknown.NO_MAP, node.id());
        }
        if (!start.get().map().equals(goal.get().map())) {
            return Length.unknown(Unknown.NO_WAY, node.id());
        }
        this.setting.watch().run();
        final Ground.Way way = this.setting.ground().way(start.get(), goal.get(),
                Places.variant(this.setting, moment));
        if (!way.open()) {
            return new Length(0, new Unknown.Because(way.searched() ? Unknown.NO_WAY : Unknown.MAP_SIZE, node.id()),
                    way, way, false);
        }
        final JsonNode told = data.path(fields.get(2));
        final boolean usual = !told.isNumber() || told.asDouble() <= 0;
        final double pace = usual ? this.setting.ground().usualPace(start.get().map()) : told.asDouble();
        return new Length(whole(way.length() / pace * 1_000), null, way, null, usual);
    }

    /**
     * Rounds a time to whole milliseconds.
     *
     * @param millis the time
     * @return the whole milliseconds, 0 for a negative time, and more than the longest one for what is no number
     */
    private static long whole(final double millis) {
        return millis <= MAX_MILLIS ? Math.max(0, Math.round(millis)) : MAX_MILLIS + 1;
    }

    /**
     * Tells whether a place lies on a map whose cells nobody can measure yet.
     *
     * @param spot the place
     * @return whether its map is there, and only its grid is the reason that nobody can walk on it
     */
    private boolean isUnmeasured(@NotNull final Spot spot) {
        return Places.map(spot).filter(map -> this.setting.ground().knows(map)
                && !this.setting.ground().isMeasured(map)).isPresent();
    }

    /**
     * Returns the length of a way whose start an earlier step may have changed.
     *
     * @param moment the moment the walk starts in, with a step nobody can tell the changes of
     * @return no length, with the first such step as the reason
     */
    @NotNull
    private Length doubted(@NotNull final SceneMoment moment) {
        final String step = moment.unsure().iterator().next();
        final boolean off = this.setting.scene().steps().stream().filter(other -> other.id().equals(step))
                .flatMap(other -> other.payload().stream())
                .anyMatch(payload -> this.setting.kinds().kindOf(payload).isEmpty());
        return Length.unknown(off ? Unknown.MODULE_OFF : Unknown.CANNOT_TELL, step);
    }

    /**
     * How long a step takes.
     *
     * @param millis  the milliseconds, 0 where they are not known
     * @param because why they are not known, or {@code null} when they are
     * @param route   the way somebody walks, or {@code null}
     * @param blocked the way that does not get there, or {@code null}
     * @param usual   whether the usual pace was taken because none is told
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Length(long millis, @Nullable Unknown.Because because, @Nullable Ground.Way route,
                  @Nullable Ground.Way blocked, boolean usual) {

        /**
         * Returns a known length.
         *
         * @param millis the milliseconds
         * @return the length
         */
        @NotNull
        private static Length of(final long millis) {
            return new Length(millis, null, null, null, false);
        }

        /**
         * Returns a length nobody knows.
         *
         * @param why  the reason
         * @param step the id of the step it comes from
         * @return the length
         */
        @NotNull
        private static Length unknown(@NotNull final Unknown why, @NotNull final String step) {
            return new Length(0, new Unknown.Because(why, step), null, null, false);
        }
    }
}
