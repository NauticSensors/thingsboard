// SPDX-FileCopyrightText: Copyright The Thingsboard Authors
// SPDX-License-Identifier: Apache-2.0
package org.thingsboard.server.service.notification.channels;

import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.MessagingErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.thingsboard.rule.engine.api.notification.FirebaseService;
import org.thingsboard.server.common.data.User;
import org.thingsboard.server.common.data.id.TenantId;
import org.thingsboard.server.common.data.id.UserId;
import org.thingsboard.server.common.data.mobile.MobileSessionInfo;
import org.thingsboard.server.common.data.notification.NotificationRequest;
import org.thingsboard.server.common.data.notification.NotificationType;
import org.thingsboard.server.common.data.notification.settings.MobileAppNotificationDeliveryMethodConfig;
import org.thingsboard.server.common.data.notification.template.MobileAppDeliveryMethodNotificationTemplate;
import org.thingsboard.server.dao.notification.NotificationService;
import org.thingsboard.server.dao.notification.NotificationSettingsService;
import org.thingsboard.server.dao.user.UserService;
import org.thingsboard.server.service.notification.NotificationProcessingContext;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.thingsboard.server.common.data.notification.NotificationDeliveryMethod.MOBILE_APP;

@ExtendWith(MockitoExtension.class)
class MobileAppNotificationChannelTest {

    private static final String CREDENTIALS = "testCredentials";

    @Mock
    private FirebaseService firebaseService;
    @Mock
    private UserService userService;
    @Mock
    private NotificationService notificationService;
    @Mock
    private NotificationSettingsService notificationSettingsService;
    @Mock
    private NotificationProcessingContext ctx;

    private final TenantId tenantId = TenantId.fromUUID(UUID.randomUUID());
    private final User recipient = new User(new UserId(UUID.randomUUID()));
    private final MobileAppDeliveryMethodNotificationTemplate template = new MobileAppDeliveryMethodNotificationTemplate();
    private MobileAppNotificationChannel channel;

    @BeforeEach
    void setUp() {
        channel = new MobileAppNotificationChannel(firebaseService, userService, notificationService, notificationSettingsService);
        recipient.setTenantId(tenantId);
        template.setSubject("Title");
        template.setBody("Message");

        MobileAppNotificationDeliveryMethodConfig config = new MobileAppNotificationDeliveryMethodConfig();
        config.setFirebaseServiceAccountCredentials(CREDENTIALS);
        when(ctx.getRequest()).thenReturn(new NotificationRequest());
        when(ctx.getTenantId()).thenReturn(tenantId);
        when(ctx.getNotificationType()).thenReturn(NotificationType.GENERAL);
        when(ctx.<MobileAppNotificationDeliveryMethodConfig>getDeliveryMethodConfig(MOBILE_APP)).thenReturn(config);
    }

    @Test
    void phoneThatFailsDoesNotKeepTheNotificationFromTheOthers() throws Exception {
        givenPhones("first", "failing", "last");
        givenError("failing", MessagingErrorCode.THIRD_PARTY_AUTH_ERROR, "401");

        assertThatThrownBy(() -> channel.sendNotification(recipient, template, ctx))
                .hasMessage("Failed to send message via FCM: 401")
                .hasCauseInstanceOf(FirebaseMessagingException.class);

        verifySent("first");
        verifySent("failing");
        verifySent("last");
        verify(userService, never()).removeMobileSession(any(), any());
    }

    @Test
    void phoneThatIsGoneIsRemovedAndIsNoFailure() throws Exception {
        givenPhones("gone", "last");
        givenError("gone", MessagingErrorCode.UNREGISTERED, "404");

        assertThatNoException().isThrownBy(() -> channel.sendNotification(recipient, template, ctx));

        verifySent("last");
        verify(userService).removeMobileSession(tenantId, "gone");
    }

    @Test
    void failureIsReportedWhenTheOtherPhonesAreGone() throws Exception {
        givenPhones("failing", "gone");
        givenError("failing", MessagingErrorCode.THIRD_PARTY_AUTH_ERROR, "401");
        givenError("gone", MessagingErrorCode.UNREGISTERED, "404");

        assertThatThrownBy(() -> channel.sendNotification(recipient, template, ctx))
                .hasMessage("Failed to send message via FCM: 401");

        verify(userService).removeMobileSession(tenantId, "gone");
        verify(userService, never()).removeMobileSession(tenantId, "failing");
    }

    @Test
    void userWithOnlyPhonesThatAreGoneDoesNotUseTheApp() throws Exception {
        givenPhones("gone");
        givenError("gone", MessagingErrorCode.UNREGISTERED, "404");

        assertThatThrownBy(() -> channel.sendNotification(recipient, template, ctx))
                .hasMessage("User doesn't use the mobile app");
    }

    private void givenPhones(String... tokens) {
        Map<String, MobileSessionInfo> sessions = new LinkedHashMap<>();
        for (String token : tokens) {
            sessions.put(token, new MobileSessionInfo());
        }
        when(userService.findMobileSessions(tenantId, recipient.getId())).thenReturn(sessions);
    }

    private void givenError(String token, MessagingErrorCode code, String message) throws Exception {
        FirebaseMessagingException error = mock(FirebaseMessagingException.class);
        when(error.getMessagingErrorCode()).thenReturn(code);
        when(error.getMessage()).thenReturn(message);
        lenient().doThrow(error).when(firebaseService).sendMessage(any(), anyString(), eq(token), anyString(), anyString(), anyMap(), anyInt());
    }

    private void verifySent(String token) throws Exception {
        verify(firebaseService).sendMessage(eq(tenantId), eq(CREDENTIALS), eq(token), eq("Title"), eq("Message"), anyMap(), eq(0));
    }

}
