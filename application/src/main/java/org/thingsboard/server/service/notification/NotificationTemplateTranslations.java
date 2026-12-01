// SPDX-FileCopyrightText: Copyright The Thingsboard Authors
// SPDX-License-Identifier: Apache-2.0
package org.thingsboard.server.service.notification;

import com.fasterxml.jackson.databind.JsonNode;
import org.apache.commons.lang3.StringUtils;
import org.thingsboard.server.common.data.User;
import org.thingsboard.server.common.data.notification.targets.NotificationRecipient;
import org.thingsboard.server.common.data.notification.template.NotificationTemplate;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * BlueStar: a notification template in the language of the recipient.
 *
 * A template can have translations: templates of the same notification type whose name is the name of
 * the template followed by a language code between square brackets, for example "New warning [de]".
 * A recipient whose profile language (the user's additionalInfo.lang, for example "de_DE") is that
 * language gets the translation. Everybody else gets the template itself, so a template without
 * translations and a user without a language behave as before.
 */
public final class NotificationTemplateTranslations {

    private static final Pattern TRANSLATION_NAME = Pattern.compile("^(.+) \\[([a-z]{2})]$");

    private NotificationTemplateTranslations() {
    }

    /**
     * The text to search the translations of the template with: every translation has it in its name.
     */
    public static String searchText(NotificationTemplate template) {
        return template.getName() + " [";
    }

    /**
     * The translations of the template among the candidates, by language code ("en", "de").
     */
    public static Map<String, NotificationTemplate> of(NotificationTemplate template, Collection<NotificationTemplate> candidates) {
        Map<String, NotificationTemplate> translations = new HashMap<>();
        if (template == null || StringUtils.isEmpty(template.getName()) || candidates == null) {
            return translations;
        }
        for (NotificationTemplate candidate : candidates) {
            if (candidate == null || candidate.getName() == null || candidate.getConfiguration() == null
                    || candidate.getNotificationType() != template.getNotificationType()) {
                continue;
            }
            Matcher name = TRANSLATION_NAME.matcher(candidate.getName());
            if (name.matches() && name.group(1).equals(template.getName())) {
                translations.put(name.group(2), candidate);
            }
        }
        return translations;
    }

    /**
     * The language code of the recipient ("de" for a profile language "de_DE"), or null when the
     * recipient is not a user or has no language in the profile.
     */
    public static String languageOf(NotificationRecipient recipient) {
        if (!(recipient instanceof User user)) {
            return null;
        }
        JsonNode additionalInfo = user.getAdditionalInfo();
        if (additionalInfo == null || !additionalInfo.hasNonNull("lang")) {
            return null;
        }
        return toLanguageCode(additionalInfo.get("lang").asText());
    }

    /**
     * Only the language part counts: "de", "de_DE" and "de-AT" are all "de".
     */
    static String toLanguageCode(String profileLanguage) {
        if (profileLanguage == null) {
            return null;
        }
        String code = profileLanguage.trim().toLowerCase().split("[-_]", 2)[0];
        return code.isEmpty() ? null : code;
    }

}
