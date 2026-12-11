package com.sap.service;

import cn.dev33.satoken.stp.StpUtil;
import com.sap.BaseUnitTest;
import com.sap.common.BusinessException;
import com.sap.entity.Term;
import com.sap.entity.User;
import com.sap.mapper.*;
import com.sap.vo.UserVO;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceProfileWorkflowTest extends BaseUnitTest {
    @Mock UserMapper users;
    @Mock SettingMapper settings;
    @Mock com.sap.service.mail.EmailBusinessHooks hooks;
    @Mock UserRoleMapper roles;
    @Mock CacheService cache;
    @Mock TermMapper terms;
    @Mock AppAccessService access;
    @InjectMocks AuthService auth;
    @InjectMocks UserService admin;

    @Test
    void registrationCachesUsersOnlyWhenTheWholeTransactionCommits() {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID());
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        var form = new com.sap.dto.RegisterDTO();
        form.setStudentId("20260201");
        form.setName("同学");
        form.setPassword("local-only");
        tx.executeWithoutResult(status -> {
            auth.register(form);
            status.setRollbackOnly();
        });
        verifyNoInteractions(cache);
        tx.executeWithoutResult(status -> {
            auth.register(form);
            verifyNoInteractions(cache);
        });
        verify(cache).addUser(argThat(user -> "20260201".equals(user.getStudentId())));
    }

    @Test
    void missingStudentIdFailsBeforeCheckingRegistrationRecords() {
        assertEquals(400, assertThrows(BusinessException.class, () -> auth.requireUnregistered(null)).getCode());
        assertEquals(400, assertThrows(BusinessException.class, () -> auth.requireUnregistered(" ")).getCode());
        verifyNoInteractions(users);
    }

    @Test
    void scheduledCleanupRemovesOnlyInactiveAccountCounters() {
        @SuppressWarnings("unchecked")
        var counters = (Map<String, long[]>) org.springframework.test.util.ReflectionTestUtils.getField(auth, "loginAttempts");
        long now = System.currentTimeMillis();
        counters.put("inactive", new long[]{1, 0, now - 86_400_000L});
        counters.put("recent", new long[]{1, 0, now});
        counters.put("pending", new long[]{0, now + 60_000L, now - 86_400_000L});
        auth.purgeLoginAttempts();
        assertEquals(Set.of("recent", "pending"), counters.keySet());
    }

    @Test
    void profileWithNoAssignedRolesUsesConfiguredGuestLevel() {
        when(cache.getUserById(18L)).thenReturn(new User());
        when(roles.selectRoleCodesByUserId(18L)).thenReturn(null);
        when(access.guestAccessLevel()).thenReturn(AppAccessService.BASIC);
        try (var context = mockStatic(StpUtil.class)) {
            context.when(StpUtil::getLoginIdAsLong).thenReturn(18L);
            var response = auth.getCurrentUserLight();
            assertEquals(List.of(), response.get("roles"));
            assertEquals(AppAccessService.BASIC, response.get("appAccessLevel"));
            assertTrue(((List<?>) response.get("identities")).isEmpty());
        }
    }

    @Test
    void lightProfileRestoresMissingCacheAndPreservesTheFullProfileAvatar() {
        var user = new User();
        user.setId(42L);
        user.setUpdatedAt(LocalDateTime.of(2026, 1, 1, 10, 30));
        user.setAvatar("/avatar.png");
        var appointment = new Term();
        appointment.setGrade("2026");
        appointment.setPositionId(5);
        when(users.selectById(42L)).thenReturn(user);
        when(cache.getPositionName(5)).thenReturn("学习委员");
        when(terms.selectList(any())).thenReturn(List.of(appointment));
        when(roles.selectRoleCodesByUserId(42L)).thenReturn(List.of(3));
        try (var context = mockStatic(StpUtil.class)) {
            context.when(StpUtil::getLoginIdAsLong).thenReturn(42L);
            var response = auth.getCurrentUserLight();
            assertNull(((UserVO) response.get("user")).getAvatar());
            assertEquals(user.getUpdatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), response.get("updatedAt"));
            assertEquals(List.of(Map.of("grade", "2026", "positionName", "学习委员")), response.get("identities"));
            assertEquals(AppAccessService.FULL, response.get("appAccessLevel"));
            verify(cache).refreshUsers();
            when(cache.getUserById(42L)).thenReturn(user);
            assertEquals("/avatar.png", ((UserVO) auth.getCurrentUser().get("user")).getAvatar());
            verify(users).selectById(42L);
        }
    }

    @Test
    void malformedProfileFieldsReturnBusinessErrorsAndKeepExistingProfileUntouched() {
        var user = new User();
        user.setNickname("原名字");
        when(users.selectById(8L)).thenReturn(user);
        try (var context = mockStatic(StpUtil.class)) {
            context.when(StpUtil::getLoginIdAsLong).thenReturn(8L);
            for (Map<String, Object> invalid : List.<Map<String, Object>>of(
                    Map.of("avatar", List.of()), Map.of("nickname", 99), Map.of("nickname", "新名字", "gender", "无效"))) {
                assertEquals(400, assertThrows(BusinessException.class, () -> auth.updateProfile(invalid)).getCode());
            }
        }
        assertEquals("原名字", user.getNickname());
        verify(users, never()).updateById(any(User.class));
        verifyNoInteractions(cache);
    }

    @Test
    void invalidStatusAndRoleValuesFailBeforeAnyAccountWrite() {
        when(users.selectById(18L)).thenReturn(new User());
        var changed = new User();
        changed.setStatus(9);
        try (var context = mockStatic(StpUtil.class)) {
            context.when(StpUtil::getRoleList).thenReturn(List.of("0"));
            assertEquals(400, assertThrows(BusinessException.class, () -> admin.updateUser(18L, changed)).getCode());
            for (List<Integer> invalid : List.of(List.of(-1), List.of(3, 5), Arrays.asList(2, null))) {
                assertThrows(BusinessException.class, () -> admin.updateUserRole(18L, invalid));
            }
        }
        verify(users, never()).updateById(any(User.class));
        verifyNoInteractions(cache, roles);
    }

    @Test
    void nicknameOnlyEditPreservesOtherCachedFieldsAndRefreshesProfileTime() {
        var existing = new User();
        existing.setId(18L);
        existing.setQq("1234567");
        existing.setAvatar("old.png");
        existing.setGender(1);
        existing.setStatus(1);
        var previous = LocalDateTime.now().minusDays(1);
        existing.setUpdatedAt(previous);
        when(users.selectById(18L)).thenReturn(existing);
        var changes = new User();
        changes.setNickname("新名字");
        try (var context = mockStatic(StpUtil.class)) {
            context.when(StpUtil::getRoleList).thenReturn(List.of("0"));
            admin.updateUser(18L, changes);
            context.verify(() -> StpUtil.kickout(18L), never());
        }
        verify(cache).updateUser(existing);
        assertEquals("新名字", existing.getNickname());
        assertEquals("1234567", existing.getQq());
        assertEquals(1, existing.getGender());
        assertEquals(1, existing.getStatus());
        assertEquals("old.png", existing.getAvatar());
        assertTrue(existing.getUpdatedAt().isAfter(previous));
    }

    @Test
    void disablingAccountTakesEffectAfterCommittedChangeAndSkipsRolledBackChange() {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID());
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        when(users.selectById(18L)).thenAnswer(call -> {
            var existing = new User();
            existing.setId(18L);
            existing.setStatus(1);
            return existing;
        });
        var disabled = new User();
        disabled.setStatus(0);
        try (var context = mockStatic(StpUtil.class)) {
            context.when(StpUtil::getRoleList).thenReturn(List.of("0"));
            tx.executeWithoutResult(status -> {
                admin.updateUser(18L, disabled);
                status.setRollbackOnly();
            });
            context.verify(() -> StpUtil.kickout(18L), never());
            verifyNoInteractions(cache);
            tx.executeWithoutResult(status -> {
                admin.updateUser(18L, disabled);
                context.verify(() -> StpUtil.kickout(18L), never());
            });
            context.verify(() -> StpUtil.kickout(18L));
            verify(cache).updateUser(argThat(saved -> saved.getStatus() == 0));
        }
    }
}
