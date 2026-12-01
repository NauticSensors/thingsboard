// SPDX-FileCopyrightText: Copyright The Thingsboard Authors
// SPDX-License-Identifier: Apache-2.0
package org.thingsboard.server.service.notification;

import org.junit.jupiter.api.Test;
import org.thingsboard.common.util.JacksonUtil;
import org.thingsboard.server.common.data.User;
import org.thingsboard.server.common.data.notification.NotificationType;
import org.thingsboard.server.common.data.notification.targets.NotificationRecipient;
import org.thingsboard.server.common.data.notification.template.NotificationTemplate;
import org.thingsboard.server.common.data.notification.template.NotificationTemplateConfig;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class NotificationTemplateTranslationsTest {

    @Test
    public void findsTheTranslationsByTheirName() {
        NotificationTemplate template = template("Nieuwe waarschuwing", NotificationType.ALARM);
        NotificationTemplate german = template("Nieuwe waarschuwing [de]", NotificationType.ALARM);
        NotificationTemplate english = template("Nieuwe waarschuwing [en]", NotificationType.ALARM);

        Map<String, NotificationTemplate> translations = NotificationTemplateTranslations.of(template, List.of(english, german, template));

        assertThat(translations).containsOnlyKeys("de", "en");
        assertThat(translations.get("de")).isSameAs(german);
        assertThat(translations.get("en")).isSameAs(english);
    }

    @Test
    public void ignoresTemplatesThatOnlyLookAlike() {
        NotificationTemplate template = template("Nieuwe waarschuwing", NotificationType.ALARM);
        List<NotificationTemplate> candidates = List.of(
                template("Nieuwe waarschuwing opgeheven [de]", NotificationType.ALARM), // another template's translation
                template("Oude Nieuwe waarschuwing [de]", NotificationType.ALARM),
                template("Nieuwe waarschuwing [DE]", NotificationType.ALARM),
                template("Nieuwe waarschuwing [deu]", NotificationType.ALARM),
                template("Nieuwe waarschuwing[de]", NotificationType.ALARM),
                template("Nieuwe waarschuwing [de] ", NotificationType.ALARM),
                template("Nieuwe waarschuwing [en]", NotificationType.GENERAL)); // same name, other type

        assertThat(NotificationTemplateTranslations.of(template, candidates)).isEmpty();
    }

    @Test
    public void aTemplateWithoutNameHasNoTranslations() {
        NotificationTemplate unnamed = template(null, NotificationType.ALARM);

        assertThat(NotificationTemplateTranslations.of(unnamed, List.of(template("x [de]", NotificationType.ALARM)))).isEmpty();
        assertThat(NotificationTemplateTranslations.of(template("x", NotificationType.ALARM), null)).isEmpty();
    }

    @Test
    public void theSearchTextIsPartOfEveryTranslationName() {
        NotificationTemplate template = template("Nieuw alarm", NotificationType.ALARM);

        assertThat("Nieuw alarm [de]").contains(NotificationTemplateTranslations.searchText(template));
    }

    @Test
    public void readsTheLanguageFromTheProfileOfAUser() {
        assertThat(NotificationTemplateTranslations.languageOf(user("de_DE"))).isEqualTo("de");
        assertThat(NotificationTemplateTranslations.languageOf(user("en_US"))).isEqualTo("en");
        assertThat(NotificationTemplateTranslations.languageOf(user("nl_NL"))).isEqualTo("nl");
        assertThat(NotificationTemplateTranslations.languageOf(user("de"))).isEqualTo("de");
        assertThat(NotificationTemplateTranslations.languageOf(user("de-AT"))).isEqualTo("de");
        assertThat(NotificationTemplateTranslations.languageOf(user(" EN_us "))).isEqualTo("en");
    }

    @Test
    public void aRecipientWithoutLanguageHasNone() {
        User withoutAdditionalInfo = new User();
        User withoutLanguage = new User();
        withoutLanguage.setAdditionalInfo(JacksonUtil.newObjectNode().put("defaultDashboardId", "x"));
        User withNullLanguage = new User();
        withNullLanguage.setAdditionalInfo(JacksonUtil.newObjectNode().putNull("lang"));
        NotificationRecipient notAUser = new NotificationRecipient() {
            @Override
            public Object getId() {
                return "channel";
            }

            @Override
            public String getTitle() {
                return "A Slack channel";
            }
        };

        assertThat(NotificationTemplateTranslations.languageOf(withoutAdditionalInfo)).isNull();
        assertThat(NotificationTemplateTranslations.languageOf(withoutLanguage)).isNull();
        assertThat(NotificationTemplateTranslations.languageOf(withNullLanguage)).isNull();
        assertThat(NotificationTemplateTranslations.languageOf(user(""))).isNull();
        assertThat(NotificationTemplateTranslations.languageOf(notAUser)).isNull();
        assertThat(NotificationTemplateTranslations.languageOf(null)).isNull();
    }

    private static NotificationTemplate template(String name, NotificationType type) {
        NotificationTemplate template = new NotificationTemplate();
        template.setName(name);
        template.setNotificationType(type);
        template.setConfiguration(new NotificationTemplateConfig());
        return template;
    }

    private static User user(String language) {
        User user = new User();
        user.setAdditionalInfo(JacksonUtil.newObjectNode().put("lang", language));
        return user;
    }

}
