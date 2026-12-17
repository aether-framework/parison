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

package de.splatgames.parison.world.api.effect;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Random changes, overrides and moments over a small set of names, so that they meet often.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RandomEffects {

    static final ObjectMapper JSON = JsonMapper.builder().build();

    static final List<String> IDS = List.of(StableIds.next(), StableIds.next(), StableIds.next());

    static final List<FactKey> FACTS = List.of(FactKey.count("acme.shops:item", "carrot"),
            FactKey.count("acme.shops:item", "seed"), FactKey.of("acme.shops:mood", "mira"),
            FactKey.of("acme.shops:mood", "flynn"));

    private RandomEffects() {
    }

    @NotNull
    static Effect read(@NotNull final String json) {
        return Effect.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree(json)).result().orElseThrow();
    }

    @NotNull
    static WorldMoment moment(@NotNull final Random random) {
        final int minute = random.nextInt(2880);
        final Map<String, Boolean> flags = new LinkedHashMap<>();
        final Map<String, VariableValue> variables = new LinkedHashMap<>();
        for (final String id : IDS) {
            if (random.nextBoolean()) {
                flags.put(id, random.nextBoolean());
            }
            if (random.nextBoolean()) {
                variables.put(id, value(random));
            }
        }
        return WorldMoment.of(new GameTime(random.nextInt(99), minute), new Situation(minute, "mon",
                random.nextBoolean() ? Optional.of("spring") : Optional.empty(), 1 + random.nextInt(28), flags,
                variables, Map.of("acme.weather/sky", "rain")));
    }

    @NotNull
    static VariableValue value(@NotNull final Random random) {
        return switch (random.nextInt(8)) {
            case 0 -> new VariableValue.TextValue("t" + random.nextInt(3));
            case 1 -> new VariableValue.IntegerValue(random.nextBoolean() ? Long.MAX_VALUE : Long.MIN_VALUE);
            case 2 -> new VariableValue.DecimalValue(Double.MAX_VALUE);
            default -> number(random);
        };
    }

    @NotNull
    private static VariableValue number(@NotNull final Random random) {
        return random.nextBoolean() ? new VariableValue.IntegerValue(random.nextInt(21) - 10)
                : new VariableValue.DecimalValue(random.nextInt(21) / 4.0 - 2);
    }

    @NotNull
    static Effect effect(@NotNull final Random random) {
        final String id = IDS.get(random.nextInt(IDS.size()));
        final FactKey fact = FACTS.get(random.nextInt(FACTS.size()));
        return switch (random.nextInt(8)) {
            case 0 -> Effect.flag(FlagRef.of("world-1", id), random.nextBoolean());
            case 1 -> Effect.variable(VariableRef.of("world-1", id), Effect.Change.SET, value(random));
            case 2 -> Effect.variable(VariableRef.of("world-1", id), Effect.Change.ADD, number(random));
            case 3 -> Effect.input("acme.weather/sky", "v" + random.nextInt(3));
            case 4 -> Effect.time(random.nextInt(2880));
            case 5 -> Effect.fact(fact, Effect.Change.SET, fact.counted()
                    ? new VariableValue.IntegerValue(random.nextInt(9)) : value(random));
            case 6 -> Effect.fact(fact, Effect.Change.ADD, fact.counted()
                    ? new VariableValue.IntegerValue(random.nextInt(11) - 5) : number(random));
            default -> read("{\"set\":\"acme-later\",\"what\":[" + random.nextInt(3) + ",{\"deep\":null}]}");
        };
    }

    @NotNull
    static WorldOverride override(@NotNull final Random random) {
        final WorldOverride.Builder builder = WorldOverride.builder();
        if (random.nextBoolean()) {
            builder.minute(random.nextInt(2880));
        }
        if (random.nextBoolean()) {
            builder.weekday(random.nextBoolean() ? "mon" : "tue");
        }
        if (random.nextBoolean()) {
            builder.period(random.nextBoolean() ? "spring" : "fall");
        }
        if (random.nextBoolean()) {
            builder.dayOfPeriod(1 + random.nextInt(28));
        }
        for (final String id : IDS) {
            if (random.nextInt(3) == 0) {
                builder.flag(FlagRef.of("world-1", id), random.nextBoolean());
            }
            if (random.nextInt(3) == 0) {
                builder.variable(VariableRef.of("world-1", id), value(random));
            }
        }
        if (random.nextBoolean()) {
            builder.input("acme.weather/sky", "o" + random.nextInt(3));
        }
        if (random.nextBoolean()) {
            final FactKey fact = FACTS.get(random.nextInt(FACTS.size()));
            builder.fact(fact, fact.counted() ? new VariableValue.IntegerValue(random.nextInt(9)) : value(random));
        }
        return builder.build();
    }
}
