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

import de.splatgames.parison.server.common.security.SecurityConfiguration;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;

/**
 * Gives every Spring test context a password encoder with the server's formats but a cheap PBKDF2.
 *
 * <p>The server hashes passwords with PBKDF2 at 310,000 iterations, which is what makes a stolen hash expensive to
 * attack and costs a fraction of a second for every account the tests create and every sign-in they make. Those hashes
 * took about half of the server tests' time. In tests the encoder of {@link SecurityConfiguration#passwordEncoder()}
 * is replaced by one that stores and checks the same formats under the same names, PBKDF2-HMAC-SHA256 with a 16-byte
 * salt under {@value SecurityConfiguration#PASSWORD_FORMAT} and bcrypt, with {@value #ITERATIONS} iterations. Every
 * code path, the format prefix and the upgrade of a bcrypt hash stay the same; only the work factor differs.
 * {@code PasswordEncoderTest} checks the server's own encoder against Spring Security's parameters.
 *
 * <p>Spring finds this factory through {@code META-INF/spring.factories} of the test resources, so every test context
 * gets the same customizer, and contexts that were equal stay equal for the context cache.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FastPasswordHashing implements ContextCustomizerFactory {

    /**
     * The PBKDF2 iterations of the test encoder.
     */
    static final int ITERATIONS = 1_000;

    /**
     * The name of the bean that {@link SecurityConfiguration#passwordEncoder()} defines.
     */
    private static final String BEAN = "passwordEncoder";

    /**
     * Creates the factory; Spring instantiates it from {@code META-INF/spring.factories}.
     */
    public FastPasswordHashing() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Returns the customizer that swaps the password encoder, for every test class.
     *
     * @param testClass            the test class
     * @param configurationAttributes the context configuration of the test class
     * @return the customizer
     */
    @NotNull
    @Override
    public ContextCustomizer createContextCustomizer(@NotNull final Class<?> testClass,
            @NotNull final List<ContextConfigurationAttributes> configurationAttributes) {
        return new Customizer();
    }

    /**
     * Returns the test encoder: the server's formats with {@value #ITERATIONS} PBKDF2 iterations.
     *
     * @return the encoder
     */
    @NotNull
    static PasswordEncoder encoder() {
        return new DelegatingPasswordEncoder(SecurityConfiguration.PASSWORD_FORMAT, Map.of(
                SecurityConfiguration.PASSWORD_FORMAT, new Pbkdf2PasswordEncoder("", 16, ITERATIONS,
                        Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256),
                "bcrypt", new BCryptPasswordEncoder()));
    }

    /**
     * Registers the post-processor that replaces the password encoder bean. Instances are equal, so the context cache
     * sees no difference between test classes.
     */
    private record Customizer() implements ContextCustomizer {

        /**
         * Adds the post-processor to the context before it is refreshed.
         *
         * @param context      the context
         * @param mergedConfig the merged configuration of the test class
         */
        @Override
        public void customizeContext(@NotNull final ConfigurableApplicationContext context,
                @NotNull final MergedContextConfiguration mergedConfig) {
            context.getBeanFactory().addBeanPostProcessor(new Replacement());
        }
    }

    /**
     * Hands out the test encoder in place of the server's password encoder bean.
     */
    private static final class Replacement implements BeanPostProcessor {

        /**
         * Creates the post-processor.
         */
        Replacement() {
            // There is no state to initialize.
        }

        /**
         * Replaces the password encoder bean, and returns every other bean unchanged.
         *
         * @param bean     the initialized bean
         * @param beanName the name of the bean
         * @return the test encoder for the password encoder bean, otherwise the bean
         */
        @Nullable
        @Override
        public Object postProcessAfterInitialization(@NotNull final Object bean, @NotNull final String beanName) {
            return BEAN.equals(beanName) && bean instanceof PasswordEncoder ? encoder() : bean;
        }
    }
}
