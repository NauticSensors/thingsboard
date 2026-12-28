// SPDX-FileCopyrightText: Copyright The Thingsboard Authors
// SPDX-License-Identifier: Apache-2.0
package org.thingsboard.server.service.security.auth.oauth2;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.util.ReflectionTestUtils;
import org.thingsboard.server.common.data.User;
import org.thingsboard.server.common.data.id.CustomerId;
import org.thingsboard.server.common.data.id.OAuth2ClientId;
import org.thingsboard.server.common.data.id.TenantId;
import org.thingsboard.server.common.data.id.UserId;
import org.thingsboard.server.common.data.oauth2.OAuth2Client;
import org.thingsboard.server.common.data.oauth2.OAuth2MapperConfig;
import org.thingsboard.server.common.data.security.Authority;
import org.thingsboard.server.dao.oauth2.OAuth2User;
import org.thingsboard.server.dao.user.UserService;
import org.thingsboard.server.service.security.model.SecurityUser;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Timeout(20)
public class OAuth2ClientMapperUserLookupTest {

    private static final String EMAIL = "first.login@thingsboard.org";

    private final TenantId tenantId = TenantId.fromUUID(UUID.randomUUID());
    private final UserService userService = mock(UserService.class);
    private final BasicOAuth2ClientMapper mapper = new BasicOAuth2ClientMapper();

    @BeforeEach
    public void before() {
        ReflectionTestUtils.setField(mapper, "userService", userService);
        givenTimeout(5000);
    }

    @AfterEach
    public void after() {
        Thread.interrupted();
    }

    @Test
    public void testKnownUserIsNotDelayed() {
        givenLookups(user(tenantId));

        assertThat(login().getEmail()).isEqualTo(EMAIL);
        verify(userService, times(1)).findUserByEmail(TenantId.SYS_TENANT_ID, EMAIL);
    }

    @Test
    public void testWaitsForUserThatIsStillBeingCreated() {
        givenLookups(null, null, null, user(tenantId));

        SecurityUser securityUser = login();

        assertThat(securityUser.getEmail()).isEqualTo(EMAIL);
        assertThat(securityUser.isEnabled()).isTrue();
        verify(userService, times(4)).findUserByEmail(TenantId.SYS_TENANT_ID, EMAIL);
    }

    @Test
    public void testRefusesUnknownUserAfterTimeout() {
        givenTimeout(600);
        givenLookups((User) null);

        long start = System.nanoTime();
        assertUserNotFound();
        assertThat((System.nanoTime() - start) / 1_000_000).isBetween(600L, 3000L);
    }

    @Test
    public void testZeroTimeoutRefusesUnknownUserAtOnce() {
        givenTimeout(0);
        givenLookups((User) null);

        assertUserNotFound();
        verify(userService, times(1)).findUserByEmail(TenantId.SYS_TENANT_ID, EMAIL);
    }

    @Test
    public void testUserOfAnotherTenantThatAppearsWhileWaitingIsRefused() {
        givenLookups(null, user(TenantId.fromUUID(UUID.randomUUID())));

        assertUserNotFound();
        verify(userService, times(2)).findUserByEmail(TenantId.SYS_TENANT_ID, EMAIL);
    }

    @Test
    public void testInterruptStopsWaiting() {
        givenLookups((User) null);
        Thread.currentThread().interrupt();

        assertUserNotFound();
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        verify(userService, times(1)).findUserByEmail(TenantId.SYS_TENANT_ID, EMAIL);
    }

    private void assertUserNotFound() {
        assertThatThrownBy(this::login).isInstanceOf(UsernameNotFoundException.class).hasMessage("User not found: " + EMAIL);
    }

    private SecurityUser login() {
        OAuth2User oAuth2User = new OAuth2User();
        oAuth2User.setEmail(EMAIL);
        OAuth2Client client = new OAuth2Client(new OAuth2ClientId(UUID.randomUUID()));
        client.setTenantId(tenantId);
        client.setMapperConfig(OAuth2MapperConfig.builder().allowUserCreation(false).build());
        return mapper.getOrCreateSecurityUserFromOAuth2User(oAuth2User, client);
    }

    private void givenTimeout(long timeoutMs) {
        ReflectionTestUtils.setField(mapper, "userLookupTimeoutMs", timeoutMs);
    }

    private void givenLookups(User first, User... next) {
        when(userService.findUserByEmail(TenantId.SYS_TENANT_ID, EMAIL)).thenReturn(first, next);
    }

    private static User user(TenantId tenantId) {
        User user = new User(new UserId(UUID.randomUUID()));
        user.setTenantId(tenantId);
        user.setCustomerId(new CustomerId(UUID.randomUUID()));
        user.setAuthority(Authority.CUSTOMER_USER);
        user.setEmail(EMAIL);
        return user;
    }

}
