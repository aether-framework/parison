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


package de.splatgames.parison.npc.inherit;

import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.relation.Relation;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.social.Social;
import de.splatgames.parison.translation.api.StringRef;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * One value of {@link CharacterValues} that is inherited on its own: present means the character's own value, empty
 * means inherited. A list or a map is one slot and is inherited whole.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum Slot {

    /**
     * The name, a text.
     */
    NAME("name"),

    /**
     * The description, a text.
     */
    DESCRIPTION("description"),

    /**
     * The role, a key of the cast.
     */
    ROLE("role"),

    /**
     * The homes, a list.
     */
    HOMES("homes"),

    /**
     * The appearance, one value.
     */
    APPEARANCE("appearance"),

    /**
     * The portraits by expression, a map.
     */
    PORTRAITS("portraits"),

    /**
     * The schedule, one value.
     */
    SCHEDULE("schedule"),

    /**
     * The relations, a list.
     */
    RELATIONS("relations"),

    /**
     * The social values, one value.
     */
    SOCIAL("social"),

    /**
     * The walk speed, a number.
     */
    WALK_SPEED("walkSpeed");

    /**
     * The name of the value in the stored form.
     */
    @NotNull
    private final String key;

    /**
     * Creates a slot.
     *
     * @param key the name in the stored form
     */
    Slot(@NotNull final String key) {
        this.key = key;
    }

    /**
     * Returns the name of the value in the stored form, the property under {@code values}.
     *
     * @return the name, such as {@code walkSpeed}
     */
    @NotNull
    public String key() {
        return this.key;
    }

    /**
     * Reads the slot's value.
     *
     * @param values the values
     * @return the value, or empty where it is inherited
     * @throws NullPointerException if {@code values} is {@code null}
     */
    @NotNull
    public Optional<?> of(@NotNull final CharacterValues values) {
        Objects.requireNonNull(values, "values");
        return switch (this) {
            case NAME -> values.name();
            case DESCRIPTION -> values.description();
            case ROLE -> values.role();
            case HOMES -> values.homes();
            case APPEARANCE -> values.appearance();
            case PORTRAITS -> values.portraits();
            case SCHEDULE -> values.schedule();
            case RELATIONS -> values.relations();
            case SOCIAL -> values.social();
            case WALK_SPEED -> values.walkSpeed();
        };
    }

    /**
     * Returns the values with this slot's value replaced.
     *
     * @param values the values
     * @param value  the new value, of the type {@link #of(CharacterValues)} reads for this slot, or empty to inherit it
     * @return the values with the slot changed and every other slot as it was
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the new value breaks a rule of {@link CharacterValues}
     */
    @NotNull
    @SuppressWarnings("unchecked")
    public CharacterValues with(@NotNull final CharacterValues values, @NotNull final Optional<?> value) {
        Objects.requireNonNull(value, "value");
        return new CharacterValues((Optional<StringRef>) this.pick(NAME, values, value),
                (Optional<StringRef>) this.pick(DESCRIPTION, values, value),
                (Optional<String>) this.pick(ROLE, values, value),
                (Optional<List<Home>>) this.pick(HOMES, values, value),
                (Optional<Appearance>) this.pick(APPEARANCE, values, value),
                (Optional<Map<String, AssetRef>>) this.pick(PORTRAITS, values, value),
                (Optional<Schedule>) this.pick(SCHEDULE, values, value),
                (Optional<List<Relation>>) this.pick(RELATIONS, values, value),
                (Optional<Social>) this.pick(SOCIAL, values, value),
                (Optional<Double>) this.pick(WALK_SPEED, values, value));
    }

    /**
     * Picks a slot's value for {@link #with}: the new value for this slot, the present one for every other.
     *
     * @param slot   the slot to fill
     * @param values the present values
     * @param value  the new value of this slot
     * @return the value the slot gets
     */
    @NotNull
    private Optional<?> pick(@NotNull final Slot slot, @NotNull final CharacterValues values,
                             @NotNull final Optional<?> value) {
        return slot == this ? value : slot.of(values);
    }
}
