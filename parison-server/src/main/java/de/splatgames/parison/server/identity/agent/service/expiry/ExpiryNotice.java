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

package de.splatgames.parison.server.identity.agent.service.expiry;

import de.splatgames.parison.server.platform.mail.service.MailMessage;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The email that tells a person their agent stops working soon, in the languages Parison's emails are written in:
 * English, German and Japanese.
 *
 * <p>A connection remembers the language of its notice: the first of English, German and Japanese the browser that
 * connected it accepts, or what its person chose later. Without one, the notice is English. The day is written as the
 * language writes a long date, in UTC.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExpiryNotice {

    /**
     * The languages a notice is written in.
     */
    @NotNull
    public static final List<String> LANGUAGES = List.of("en", "de", "ja");

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ExpiryNotice() {
    }

    /**
     * Returns the notice language a tag names.
     *
     * @param tag a BCP 47 tag, or {@code null}
     * @return {@code en}, {@code de} or {@code ja}, or {@code null} if the tag names none of them
     */
    @Nullable
    public static String language(@Nullable final String tag) {
        if (tag == null || tag.isBlank()) {
            return null;
        }
        final String primary = Locale.forLanguageTag(tag.strip()).getLanguage();
        return LANGUAGES.contains(primary) ? primary : null;
    }

    /**
     * Returns the notice language the current request's browser prefers.
     *
     * @return the first of {@link #LANGUAGES} its {@code Accept-Language} header names, or {@code null} outside a
     *         request or if it names none
     */
    @Nullable
    public static String fromRequest() {
        final RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof final ServletRequestAttributes servlet)) {
            return null;
        }
        final HttpServletRequest request = servlet.getRequest();
        final String header = request.getHeader("Accept-Language");
        if (header == null || header.isBlank()) {
            return null;
        }
        try {
            for (final Locale.LanguageRange range : Locale.LanguageRange.parse(header)) {
                final String found = language(range.getRange());
                if (found != null) {
                    return found;
                }
            }
        } catch (final IllegalArgumentException exception) {
            return null;
        }
        return null;
    }

    /**
     * Writes the notice.
     *
     * @param language the notice language, or {@code null} for English
     * @param to       the address
     * @param name     the person's name
     * @param agent    the agent's name
     * @param ends     when the agent stops working at the earliest
     * @param link     the person's agents page, or {@code null} if the server knows no public address
     * @return the email
     */
    @NotNull
    public static MailMessage message(@Nullable final String language,
                                      @NotNull final String to,
                                      @NotNull final String name,
                                      @NotNull final String agent,
                                      @NotNull final Instant ends,
                                      @Nullable final String link) {
        final String chosen = language(language);
        final Locale locale = chosen == null ? Locale.ENGLISH : Locale.forLanguageTag(chosen);
        final String day = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
                .withZone(ZoneOffset.UTC).format(ends);
        return switch (locale.getLanguage()) {
            case "de" -> new MailMessage(to, "Dein Agent „" + agent + "“ hört am " + day + " auf",
                    "Hallo " + name + ",\n\n"
                    + "dein Agent „" + agent + "“ wurde in Parison lange nicht benutzt. Wenn er bis zum " + day
                    + " (UTC) nicht wieder arbeitet, endet seine Verbindung: Danach kann er nichts mehr lesen oder "
                    + "ändern. Du kannst ihn jederzeit neu verbinden.\n"
                    + (link == null ? "" : "\nDeine Agenten: " + link + "\n"));
            case "ja" -> new MailMessage(to, "エージェント「" + agent + "」は " + day + " に停止します",
                    name + " さん\n\n"
                    + "エージェント「" + agent + "」は Parison で長い間使われていません。" + day
                    + "（UTC）までに使われない場合、接続は終了し、それ以降は何も読んだり変更したりできなくなります。"
                    + "いつでも再接続できます。\n"
                    + (link == null ? "" : "\nあなたのエージェント: " + link + "\n"));
            default -> new MailMessage(to, "Your agent \"" + agent + "\" stops working on " + day,
                    "Hello " + name + ",\n\n"
                    + "nobody has used your agent \"" + agent + "\" in Parison for a long time. Unless it works "
                    + "again by " + day + " (UTC), its connection ends and it can no longer read or change anything. "
                    + "You can connect it again at any time.\n"
                    + (link == null ? "" : "\nYour agents: " + link + "\n"));
        };
    }
}
