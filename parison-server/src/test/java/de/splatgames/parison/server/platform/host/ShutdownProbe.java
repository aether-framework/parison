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

package de.splatgames.parison.server.platform.host;

import de.splatgames.parison.server.ParisonServerApplication;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;

/**
 * A server started in a process of its own by {@link ShutdownDurabilityTest}, on the database the server uses when
 * nothing is configured: the H2 file below {@code ./data} of its working directory.
 *
 * <p>Once the server runs, the probe commits the setting {@value #BEFORE} and then creates the file {@value #READY}
 * in the working directory. When the server is told to stop, the probe takes a connection and begins a transaction,
 * works for {@link #LATE_WORK}, and only then writes and commits the setting {@value #DURING}: the way a request that
 * was running when the stop began, and that the graceful shutdown waits for, still writes and commits. Both settings
 * must be in the database after the process has ended.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ShutdownProbe {

    /**
     * The setting committed while the server runs.
     */
    static final String BEFORE = "probe.before";

    /**
     * The setting committed after the stop began.
     */
    static final String DURING = "probe.during";

    /**
     * The file the probe creates once {@value #BEFORE} is committed.
     */
    static final String READY = "probe.ready";

    /**
     * How long the transaction that began after the stop works before it writes {@value #DURING}.
     */
    private static final Duration LATE_WORK = Duration.ofSeconds(1);

    /**
     * Not instantiated; the probe is a program.
     */
    private ShutdownProbe() {
    }

    /**
     * Starts the server with the given arguments, commits {@value #BEFORE}, announces readiness and returns; the
     * server keeps running until the process is told to stop.
     *
     * @param args the server's command-line arguments
     * @throws SQLException         when the first setting cannot be committed
     * @throws IOException          when the ready file cannot be created
     * @throws InterruptedException when the first write is interrupted
     */
    public static void main(@NotNull final String[] args) throws SQLException, IOException, InterruptedException {
        final SpringApplication application = new SpringApplication(ParisonServerApplication.class);
        application.addListeners((ApplicationListener<ContextClosedEvent>) ShutdownProbe::lateWork);
        final ConfigurableApplicationContext context = application.run(args);
        write(context.getBean(DataSource.class), BEFORE, Duration.ZERO);
        Files.createFile(Path.of(READY));
    }

    /**
     * Works on after the stop began, holding a connection the way a running request holds one, and then commits
     * {@value #DURING}; a failure is printed, so the missing setting comes with its cause in the probe's output.
     *
     * @param event the closing of the server's context
     */
    private static void lateWork(@NotNull final ContextClosedEvent event) {
        try {
            write(event.getApplicationContext().getBean(DataSource.class), DURING, LATE_WORK);
            System.out.println("probe: committed " + DURING);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            System.out.println("probe: interrupted before committing " + DURING);
        } catch (final SQLException | RuntimeException e) {
            System.out.println("probe: could not commit " + DURING + ": " + e);
        }
    }

    /**
     * Commits one server setting in a transaction of its own.
     *
     * @param dataSource the server's data source
     * @param name       the name of the setting
     * @param work       how long the transaction works, holding its connection, before it writes and commits
     * @throws SQLException         when the setting cannot be committed
     * @throws InterruptedException when the work is interrupted
     */
    private static void write(@NotNull final DataSource dataSource, @NotNull final String name,
                              @NotNull final Duration work) throws SQLException, InterruptedException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement insert = connection.prepareStatement(
                     "INSERT INTO server_setting (name, setting_value, updated_at) VALUES (?, ?, CURRENT_TIMESTAMP)")) {
            connection.setAutoCommit(false);
            Thread.sleep(work);
            insert.setString(1, name);
            insert.setString(2, "written");
            insert.executeUpdate();
            connection.commit();
        }
    }
}
