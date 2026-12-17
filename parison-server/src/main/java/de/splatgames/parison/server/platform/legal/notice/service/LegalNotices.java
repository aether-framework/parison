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
package de.splatgames.parison.server.platform.legal.notice.service;

import de.splatgames.parison.server.platform.legal.notice.dto.LicenseText;
import de.splatgames.parison.server.platform.legal.notice.dto.NoticeText;
import de.splatgames.parison.server.platform.legal.notice.dto.NoticesOverview;
import de.splatgames.parison.server.platform.legal.notice.dto.ParisonNotices;
import de.splatgames.parison.server.platform.legal.notice.dto.SecurityInformation;
import de.splatgames.parison.server.platform.system.service.SystemVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The legal notices of the running server: the notices of the third-party software it ships and Parison's own fixed
 * notices, read once at start-up from the bundle the build writes into the server jar.
 *
 * <p>The build fails when it cannot account for a shipped component, so the bundle is always there in a built
 * server; a server without it, or with a bundle of another format, does not start. A development build that skipped
 * the web build marks its bundle partial, which {@link #overview()} reports.
 *
 * <p>The fixed texts are written in English, German and Japanese; any other language, or none, gets English.
 *
 * <p>The service is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class LegalNotices {

    /**
     * The class-path resource the build writes the bundle to.
     */
    public static final String RESOURCE = "META-INF/parison/legal/notices.json";

    /**
     * The version of the bundle format this server reads.
     */
    static final int FORMAT_VERSION = 1;

    /**
     * The languages the fixed texts are written in, the first being the one used for any other language.
     */
    public static final List<String> LANGUAGES = List.of("en", "de", "ja");

    /**
     * The path of the machine-readable security contact.
     */
    public static final String SECURITY_TXT_PATH = "/.well-known/security.txt";

    /**
     * How long a served {@code security.txt} stays valid; RFC 9116 asks for less than a year.
     */
    static final Duration SECURITY_TXT_VALIDITY = Duration.ofDays(180);

    /**
     * The reader of the bundle; fields a newer build adds are ignored.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    /**
     * The bundle.
     */
    @NotNull
    private final NoticesBundle bundle;

    /**
     * The version of the running server.
     */
    @NotNull
    private final String version;

    /**
     * The license texts by key.
     */
    @NotNull
    private final Map<String, LicenseText> licenses;

    /**
     * The notice texts by key.
     */
    @NotNull
    private final Map<String, NoticeText> notices;

    /**
     * The overview, computed once.
     */
    @NotNull
    private final NoticesOverview overview;

    /**
     * Reads the bundle from the class path.
     *
     * @param buildProperties the build information, absent when the server runs without a Maven build
     * @throws IllegalStateException if the bundle is missing, unreadable or of another format
     */
    @Autowired
    public LegalNotices(@NotNull final ObjectProvider<BuildProperties> buildProperties) {
        this(read(Objects.requireNonNull(LegalNotices.class.getClassLoader(), "classLoader")),
                SystemVersion.of(Objects.requireNonNull(buildProperties, "buildProperties").getIfAvailable()));
    }

    /**
     * Creates the service from a bundle that was already read.
     *
     * @param bundle  the bundle
     * @param version the version of the running server
     * @throws IllegalStateException if Parison's license text is not among the bundle's texts
     */
    LegalNotices(@NotNull final NoticesBundle bundle, @NotNull final String version) {
        this.bundle = Objects.requireNonNull(bundle, "bundle");
        this.version = Objects.requireNonNull(version, "version");
        final Map<String, LicenseText> licenseMap = new LinkedHashMap<>();
        for (final LicenseText license : bundle.licenses()) {
            licenseMap.put(license.key(), license);
        }
        final Map<String, NoticeText> noticeMap = new LinkedHashMap<>();
        for (final NoticeText notice : bundle.notices()) {
            noticeMap.put(notice.key(), notice);
        }
        if (!licenseMap.containsKey(bundle.parison().licenseKey())) {
            throw new IllegalStateException("The legal notices lack Parison's own license text");
        }
        this.licenses = Map.copyOf(licenseMap);
        this.notices = Map.copyOf(noticeMap);
        this.overview = new NoticesOverview(bundle.partial(), bundle.partialReasons(), bundle.counts(),
                bundle.components(), bundle.licenses().stream().map(LicenseText::summary).toList(),
                bundle.notices().stream().map(NoticeText::summary).toList());
    }

    /**
     * Reads the bundle resource.
     *
     * @param loader the class loader to read it from
     * @return the bundle
     * @throws IllegalStateException if the bundle is missing, unreadable or of another format
     */
    @NotNull
    static NoticesBundle read(@NotNull final ClassLoader loader) {
        try (InputStream in = loader.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("The legal notices " + RESOURCE + " are missing from the class "
                        + "path; they are written by the build of parison-server (scripts/legal/collect.mjs)");
            }
            return parse(in);
        } catch (final IOException e) {
            throw new UncheckedIOException("Could not read the legal notices " + RESOURCE, e);
        }
    }

    /**
     * Parses a bundle.
     *
     * @param in the JSON of the bundle
     * @return the bundle
     * @throws IllegalStateException if the JSON is not a bundle of the supported format
     */
    @NotNull
    static NoticesBundle parse(@NotNull final InputStream in) {
        final NoticesBundle parsed;
        try {
            parsed = MAPPER.readValue(Objects.requireNonNull(in, "in"), NoticesBundle.class);
        } catch (final JacksonException e) {
            throw new IllegalStateException("The legal notices " + RESOURCE + " are not a valid bundle", e);
        }
        if (parsed.formatVersion() != FORMAT_VERSION) {
            throw new IllegalStateException("The legal notices " + RESOURCE + " have format version "
                    + parsed.formatVersion() + ", this server reads version " + FORMAT_VERSION);
        }
        return parsed;
    }

    /**
     * Returns the notices of the third-party software without the texts.
     *
     * @return the overview
     */
    @NotNull
    public NoticesOverview overview() {
        return this.overview;
    }

    /**
     * Returns one license text.
     *
     * @param key the key of the text
     * @return the text, empty if no text has the key
     */
    @NotNull
    public Optional<LicenseText> license(@NotNull final String key) {
        return Optional.ofNullable(this.licenses.get(Objects.requireNonNull(key, "key")));
    }

    /**
     * Returns one notice text.
     *
     * @param key the key of the text
     * @return the text, empty if no text has the key
     */
    @NotNull
    public Optional<NoticeText> notice(@NotNull final String key) {
        return Optional.ofNullable(this.notices.get(Objects.requireNonNull(key, "key")));
    }

    /**
     * Returns Parison's own notices.
     *
     * @param requested the requested language, {@code null} for the default
     * @return the notices in the requested language, or in English when it is not one of {@link #LANGUAGES}
     */
    @NotNull
    public ParisonNotices parison(@Nullable final String requested) {
        final String language = language(requested);
        final NoticesBundle.Parison own = this.bundle.parison();
        final LicenseText license = this.licenses.get(own.licenseKey());
        return new ParisonNotices(language, own.name(), own.publisher(), this.version, own.license(),
                own.copyright(), own.licenseKey(), Objects.requireNonNull(license, "license").text(), own.notice(),
                this.text("about", language), this.text("scope", language), this.text("thirdParty", language),
                this.text("artwork", language),
                own.trademarks().stream().map((mark) -> localized(mark, language)).toList());
    }

    /**
     * Returns how to report a vulnerability in Parison.
     *
     * @param requested the requested language, {@code null} for the default
     * @return the information in the requested language, or in English when it is not one of {@link #LANGUAGES}
     */
    @NotNull
    public SecurityInformation security(@Nullable final String requested) {
        final String language = language(requested);
        final NoticesBundle.Parison own = this.bundle.parison();
        return new SecurityInformation(language, own.securityContact(), own.publisher(), this.version,
                this.text("security", language), SECURITY_TXT_PATH);
    }

    /**
     * Returns the machine-readable security contact (RFC 9116) as served at {@value #SECURITY_TXT_PATH}.
     *
     * @param now the current time; the file expires {@link #SECURITY_TXT_VALIDITY} after the start of its day
     * @return the file's text, lines ending in a line feed
     */
    @NotNull
    public String securityTxt(@NotNull final Instant now) {
        final NoticesBundle.Parison own = this.bundle.parison();
        final Instant expires = Objects.requireNonNull(now, "now").truncatedTo(ChronoUnit.DAYS)
                .plus(SECURITY_TXT_VALIDITY);
        return "# " + own.name() + ", published by " + own.publisher() + ".\n"
                + "# This contact is for vulnerabilities in " + own.name() + " itself. Questions about this server,\n"
                + "# its accounts or its data go to the people who run it.\n"
                + "Contact: mailto:" + own.securityContact() + "\n"
                + "Expires: " + DateTimeFormatter.ISO_INSTANT.format(expires) + "\n"
                + "Preferred-Languages: " + String.join(", ", LANGUAGES) + "\n";
    }

    /**
     * Picks the language of the fixed texts.
     *
     * @param requested the requested language or language tag, for example {@code de} or {@code ja-JP}; may be
     *                  {@code null}
     * @return the requested language if the texts are written in it, else English
     */
    @NotNull
    static String language(@Nullable final String requested) {
        if (requested == null || requested.isBlank()) {
            return LANGUAGES.getFirst();
        }
        final String primary = requested.strip().split("[-_]", 2)[0].toLowerCase(Locale.ROOT);
        return LANGUAGES.contains(primary) ? primary : LANGUAGES.getFirst();
    }

    /**
     * Returns one fixed text in a language.
     *
     * @param section  the section, for example {@code scope}
     * @param language one of {@link #LANGUAGES}
     * @return the text, in English if the section lacks the language
     * @throws IllegalStateException if the bundle lacks the section
     */
    @NotNull
    private String text(@NotNull final String section, @NotNull final String language) {
        final Map<String, String> texts = this.bundle.parison().texts().get(section);
        if (texts == null) {
            throw new IllegalStateException("The legal notices lack the section " + section);
        }
        return localized(texts, language);
    }

    /**
     * Returns the text of a language from a text written in several.
     *
     * @param texts    the text by language
     * @param language one of {@link #LANGUAGES}
     * @return the text in the language, else in English, else an empty string
     */
    @NotNull
    private static String localized(@NotNull final Map<String, String> texts, @NotNull final String language) {
        final String text = texts.get(language);
        if (text != null) {
            return text;
        }
        return texts.getOrDefault(LANGUAGES.getFirst(), "");
    }
}
