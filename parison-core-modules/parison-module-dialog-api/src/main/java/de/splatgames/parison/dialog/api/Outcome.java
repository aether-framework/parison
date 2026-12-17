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

package de.splatgames.parison.dialog.api;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One way a node with other nodes inside can go, such as an answer or a case. The nodes inside name it by its id.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Outcome {

    /**
     * The id, unique in the node.
     */
    @NotNull
    private final String id;

    /**
     * When it can be taken.
     */
    @NotNull
    private final Condition when;

    /**
     * What changes when it is taken.
     */
    @NotNull
    @Unmodifiable
    private final List<Effect> changes;

    /**
     * The name of the text it is offered with, or {@code null}.
     */
    @Nullable
    private final String text;

    /**
     * What the conversation calls it in the list, or {@code null}.
     */
    @Nullable
    private final LocalizedText title;

    /**
     * Creates an outcome.
     *
     * @param id      the id
     * @param when    when it can be taken
     * @param changes what changes when it is taken
     * @param text    the name of the text it is offered with, or {@code null}
     * @param title   what the conversation calls it in the list, or {@code null}
     */
    private Outcome(@NotNull final String id, @NotNull final Condition when,
                    @NotNull final List<Effect> changes, @Nullable final String text,
                    @Nullable final LocalizedText title) {
        this.id = id;
        this.when = when;
        this.changes = changes;
        this.text = text;
        this.title = title;
    }

    /**
     * Returns an outcome that can always be taken and changes nothing by itself.
     *
     * @param id the id, unique in the node and stable
     * @return the outcome
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Outcome of(@NotNull final String id) {
        return new Outcome(Objects.requireNonNull(id, "id"), Condition.ALWAYS, List.of(), null, null);
    }

    /**
     * Returns this outcome under a condition.
     *
     * @param condition the condition
     * @return the copy
     * @throws NullPointerException if {@code condition} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public Outcome when(@NotNull final Condition condition) {
        return new Outcome(this.id, Objects.requireNonNull(condition, "condition"), this.changes, this.text,
                this.title);
    }

    /**
     * Returns this outcome with other changes.
     *
     * @param happens what changes when it is taken, before the first node inside
     * @return the copy
     * @throws NullPointerException if the list or a change is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public Outcome changes(@NotNull final List<Effect> happens) {
        return new Outcome(this.id, this.when, List.copyOf(happens), this.text, this.title);
    }

    /**
     * Returns this outcome, offered to the player with a text.
     *
     * @param slot the name of one of the node's texts
     * @return the copy
     * @throws NullPointerException if {@code slot} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public Outcome text(@NotNull final String slot) {
        return new Outcome(this.id, this.when, this.changes, Objects.requireNonNull(slot, "slot"),
                this.title);
    }

    /**
     * Returns this outcome with a title, which stands above the nodes inside it, such as "If the item is there".
     * Without one the list shows no more than that the nodes lie inside.
     *
     * @param heading the title
     * @return the copy
     * @throws NullPointerException if {@code heading} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public Outcome title(@NotNull final LocalizedText heading) {
        return new Outcome(this.id, this.when, this.changes, this.text, Objects.requireNonNull(heading, "heading"));
    }

    /**
     * Returns the id.
     *
     * @return the id, unique in the node
     */
    @NotNull
    public String id() {
        return this.id;
    }

    /**
     * Returns when it can be taken.
     *
     * @return the condition; {@link Condition#ALWAYS} for none
     */
    @NotNull
    public Condition when() {
        return this.when;
    }

    /**
     * Returns what changes when it is taken.
     *
     * @return the changes, in order
     */
    @NotNull
    @Unmodifiable
    public List<Effect> changes() {
        return this.changes;
    }

    /**
     * Returns the text it is offered with.
     *
     * @return the name of one of the node's texts, or empty if the player does not see it
     */
    @NotNull
    public Optional<String> text() {
        return Optional.ofNullable(this.text);
    }

    /**
     * Returns the title.
     *
     * @return what stands above the nodes inside, or empty if it has none
     */
    @NotNull
    public Optional<LocalizedText> title() {
        return Optional.ofNullable(this.title);
    }
}
