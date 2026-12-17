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

package de.splatgames.parison.server.testing;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.support.DefaultSingletonBeanRegistry;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Points every server the tests start at a fresh PostgreSQL database instead of an in-memory H2 database, when the
 * tests run on PostgreSQL.
 *
 * <p>Spring finds this post-processor through {@code META-INF/spring.factories} of the test resources, so it sees every
 * application the test JVM starts: the contexts of {@code @SpringBootTest} classes and servers a test starts itself.
 * Without {@value TestPostgres#DATABASE_PROPERTY}{@code =postgresql} it does nothing.
 *
 * <p>An application whose {@code spring.datasource.url} names an H2 in-memory database gets a database of
 * {@link TestPostgres} in its place, created from the migrated template. The H2 name decides the database, so the
 * sharing rules of H2 hold: the same name in the same JVM is the same database. A URL with {@code DB_CLOSE_DELAY=-1}
 * keeps its database until the JVM ends, as H2 keeps it; without, the database is dropped when the last application
 * that uses it closes. H2 file databases stay on H2: the tests that use them test the built-in database itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PostgresTestDatabases implements EnvironmentPostProcessor, Ordered {

    /**
     * The prefix of an H2 in-memory URL.
     */
    private static final String H2_MEMORY = "jdbc:h2:mem:";

    /**
     * Creates the post-processor; Spring instantiates it from {@code META-INF/spring.factories}.
     */
    public PostgresTestDatabases() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Runs after the configuration files are loaded, so the URL they and the test properties set is known.
     *
     * @return the lowest precedence
     */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    /**
     * Replaces an H2 in-memory URL with a PostgreSQL database, and drops that database with the application if H2
     * would have dropped it.
     *
     * @param environment the application's environment
     * @param application the application
     */
    @Override
    public void postProcessEnvironment(@NotNull final ConfigurableEnvironment environment,
            @NotNull final SpringApplication application) {
        if (!TestPostgres.enabled()) {
            return;
        }
        final String url = environment.getProperty("spring.datasource.url");
        if (url == null || !url.startsWith(H2_MEMORY)) {
            return;
        }
        final String[] parts = url.substring(H2_MEMORY.length()).split(";");
        final boolean dropOnClose = Arrays.stream(parts).skip(1)
                .noneMatch(setting -> setting.strip().toUpperCase(Locale.ROOT).equals("DB_CLOSE_DELAY=-1"));
        final List<String> migrations = Arrays.stream(environment.getProperty("spring.flyway.locations",
                String[].class, new String[] {"classpath:db/migration"}))
                .map(location -> location.replace("{vendor}", "postgresql")).toList();
        final TestPostgres server = TestPostgres.get(migrations);
        final String database = server.acquire(parts[0], dropOnClose);
        environment.getPropertySources().addFirst(new MapPropertySource("parisonTestPostgres", Map.of(
                "spring.datasource.url", server.url(database),
                "spring.datasource.username", TestPostgres.USER,
                "spring.datasource.password", server.password())));
        if (dropOnClose) {
            application.addListeners(new DropOnClose(server, database));
        }
    }

    /**
     * Drops a database when its application closes, after the application's connection pool is closed.
     *
     * @param server   the server the database lives on
     * @param database the database name
     */
    private record DropOnClose(@NotNull TestPostgres server, @NotNull String database)
            implements ApplicationListener<ApplicationPreparedEvent> {

        /**
         * Registers the drop as the first disposable bean of the prepared context: a context destroys its beans in
         * the reverse order of registration, so the drop runs after the data source is closed.
         *
         * @param event the event of the prepared context
         */
        @Override
        public void onApplicationEvent(@NotNull final ApplicationPreparedEvent event) {
            if (event.getApplicationContext().getBeanFactory() instanceof final DefaultSingletonBeanRegistry beans) {
                beans.registerDisposableBean("parisonTestPostgresDrop",
                        () -> this.server.release(this.database));
            }
        }
    }
}
