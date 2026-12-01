// SPDX-FileCopyrightText: Copyright The Thingsboard Authors
// SPDX-License-Identifier: Apache-2.0
package org.thingsboard.server.service.notification;

import org.junit.jupiter.api.Test;
import org.thingsboard.common.util.JacksonUtil;
import org.thingsboard.server.common.data.User;
import org.thingsboard.server.common.data.id.TenantId;
import org.thingsboard.server.common.data.id.UserId;
import org.thingsboard.server.common.data.notification.NotificationDeliveryMethod;
import org.thingsboard.server.common.data.notification.NotificationRequest;
import org.thingsboard.server.common.data.notification.NotificationType;
import org.thingsboard.server.common.data.notification.info.NotificationInfo;
import org.thingsboard.server.common.data.notification.template.DeliveryMethodNotificationTemplate;
import org.thingsboard.server.common.data.notification.template.EmailDeliveryMethodNotificationTemplate;
import org.thingsboard.server.common.data.notification.template.NotificationTemplate;
import org.thingsboard.server.common.data.notification.template.NotificationTemplateConfig;
import org.thingsboard.server.common.data.notification.template.WebDeliveryMethodNotificationTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.thingsboard.server.common.data.notification.NotificationDeliveryMethod.EMAIL;
import static org.thingsboard.server.common.data.notification.NotificationDeliveryMethod.WEB;

/**
 * BlueStar: a recipient gets the notification template in the language of the profile.
 */
public class NotificationProcessingContextTest {

    private final NotificationTemplate dutch = template("Nieuwe waarschuwing",
            web("Waarschuwing ${alarmType}", "${alarmOriginatorLabel}: ${details.measuredValue}"),
            email("Waarschuwing voor ${alarmOriginatorLabel}", "Beste ${recipientFirstName}, ..."));
    private final NotificationTemplate german = template("Nieuwe waarschuwing [de]",
            web("Warnung: ${details.typeLabel_de}", "${alarmOriginatorLabel}: ${details.measuredValue}"),
            email("Warnung für ${alarmOriginatorLabel}", "Guten Tag ${recipientFirstName}, ..."));
    // English has no e-mail text
    private final NotificationTemplate english = template("Nieuwe waarschuwing [en]",
            web("Warning: ${details.typeLabel_en}", "${alarmOriginatorLabel}: ${details.measuredValue}"),
            null);

    @Test
    public void aGermanUserGetsTheGermanTemplate() {
        NotificationProcessingContext ctx = context(Map.of("de", german, "en", english));
        User anna = user("Anna", "de_DE");

        WebDeliveryMethodNotificationTemplate web = ctx.getProcessedTemplate(WEB, anna);
        EmailDeliveryMethodNotificationTemplate email = ctx.getProcessedTemplate(EMAIL, anna);

        assertThat(web.getSubject()).isEqualTo("Warnung: Niedrige Temperatur");
        assertThat(web.getBody()).isEqualTo("Kajüte: -0.1");
        assertThat(email.getSubject()).isEqualTo("Warnung für Kajüte");
        assertThat(email.getBody()).isEqualTo("Guten Tag Anna, ...");
    }

    @Test
    public void eachRecipientOfTheSameNotificationGetsTheirOwnLanguage() {
        NotificationProcessingContext ctx = context(Map.of("de", german, "en", english));

        assertThat(subject(ctx, WEB, user("Anna", "de_DE"))).isEqualTo("Warnung: Niedrige Temperatur");
        assertThat(subject(ctx, WEB, user("John", "en_US"))).isEqualTo("Warning: Low temperature");
        assertThat(subject(ctx, WEB, user("Jan", "nl_NL"))).isEqualTo("Waarschuwing Lage temperatuur");
        // and again, to see that one recipient's language does not stick to the next
        assertThat(subject(ctx, WEB, user("Anna", "de_DE"))).isEqualTo("Warnung: Niedrige Temperatur");
    }

    @Test
    public void aUserWithoutLanguageOrWithAnotherLanguageGetsTheTemplateItself() {
        NotificationProcessingContext ctx = context(Map.of("de", german, "en", english));

        assertThat(subject(ctx, WEB, user("Jan", null))).isEqualTo("Waarschuwing Lage temperatuur");
        assertThat(subject(ctx, WEB, user("Luc", "fr_FR"))).isEqualTo("Waarschuwing Lage temperatuur");
        assertThat(subject(ctx, EMAIL, user("Jan", null))).isEqualTo("Waarschuwing voor Kajüte");
    }

    @Test
    public void aDeliveryMethodTheTranslationLacksFallsBackToTheTemplateItself() {
        NotificationProcessingContext ctx = context(Map.of("de", german, "en", english));
        User john = user("John", "en_US");

        EmailDeliveryMethodNotificationTemplate email = ctx.getProcessedTemplate(EMAIL, john);

        assertThat(email.getSubject()).isEqualTo("Waarschuwing voor Kajüte");
        assertThat(email.getBody()).isEqualTo("Beste John, ...");
    }

    @Test
    public void aDisabledDeliveryMethodOfATranslationIsNotUsed() {
        german.getConfiguration().getDeliveryMethodsTemplates().get(EMAIL).setEnabled(false);
        NotificationProcessingContext ctx = context(Map.of("de", german));

        assertThat(subject(ctx, EMAIL, user("Anna", "de_DE"))).isEqualTo("Waarschuwing voor Kajüte");
        assertThat(subject(ctx, WEB, user("Anna", "de_DE"))).isEqualTo("Warnung: Niedrige Temperatur");
    }

    @Test
    public void withoutTranslationsNothingChanges() {
        for (Map<String, NotificationTemplate> none : new Map[]{null, Map.of()}) {
            NotificationProcessingContext ctx = context(none);

            assertThat(subject(ctx, WEB, user("Anna", "de_DE"))).isEqualTo("Waarschuwing Lage temperatuur");
            assertThat(ctx.<EmailDeliveryMethodNotificationTemplate>getProcessedTemplate(EMAIL, user("Anna", "de_DE")).getBody())
                    .isEqualTo("Beste Anna, ...");
        }
    }

    private static String subject(NotificationProcessingContext ctx, NotificationDeliveryMethod deliveryMethod, User recipient) {
        DeliveryMethodNotificationTemplate template = ctx.getProcessedTemplate(deliveryMethod, recipient);
        return template instanceof WebDeliveryMethodNotificationTemplate web ? web.getSubject()
                : ((EmailDeliveryMethodNotificationTemplate) template).getSubject();
    }

    private NotificationProcessingContext context(Map<String, NotificationTemplate> translations) {
        NotificationInfo alarm = () -> Map.of(
                "alarmType", "Lage temperatuur",
                "alarmOriginatorLabel", "Kajüte",
                "details.measuredValue", "-0.1",
                "details.typeLabel_de", "Niedrige Temperatur",
                "details.typeLabel_en", "Low temperature");
        NotificationRequest request = NotificationRequest.builder().info(alarm).build();
        return NotificationProcessingContext.builder()
                .tenantId(TenantId.SYS_TENANT_ID)
                .request(request)
                .deliveryMethods(Set.of(WEB, EMAIL))
                .template(dutch)
                .translations(translations)
                .build();
    }

    private static NotificationTemplate template(String name, WebDeliveryMethodNotificationTemplate web, EmailDeliveryMethodNotificationTemplate email) {
        Map<NotificationDeliveryMethod, DeliveryMethodNotificationTemplate> templates = new HashMap<>();
        templates.put(WEB, web);
        if (email != null) {
            templates.put(EMAIL, email);
        }
        NotificationTemplateConfig config = new NotificationTemplateConfig();
        config.setDeliveryMethodsTemplates(templates);
        NotificationTemplate template = new NotificationTemplate();
        template.setName(name);
        template.setNotificationType(NotificationType.ALARM);
        template.setConfiguration(config);
        return template;
    }

    private static WebDeliveryMethodNotificationTemplate web(String subject, String body) {
        WebDeliveryMethodNotificationTemplate template = new WebDeliveryMethodNotificationTemplate();
        template.setEnabled(true);
        template.setSubject(subject);
        template.setBody(body);
        template.setAdditionalConfig(JacksonUtil.newObjectNode());
        return template;
    }

    private static EmailDeliveryMethodNotificationTemplate email(String subject, String body) {
        EmailDeliveryMethodNotificationTemplate template = new EmailDeliveryMethodNotificationTemplate();
        template.setEnabled(true);
        template.setSubject(subject);
        template.setBody(body);
        return template;
    }

    private static User user(String firstName, String language) {
        User user = new User(new UserId(UUID.randomUUID()));
        user.setEmail(firstName.toLowerCase() + "@example.com");
        user.setFirstName(firstName);
        user.setLastName("Test");
        if (language != null) {
            user.setAdditionalInfo(JacksonUtil.newObjectNode().put("lang", language));
        }
        return user;
    }

}
