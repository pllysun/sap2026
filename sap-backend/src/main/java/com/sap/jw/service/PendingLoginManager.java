package com.sap.jw.service;

import com.sap.jw.client.PendingCas;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 验证码人工回退的挂起登录池：challengeId → 挂起上下文（会话+账密+CAS要素），TTL 5 分钟。
 */
@Service
public class PendingLoginManager {

    private static final long TTL_MS = 5 * 60 * 1000;

    /** 挂起的一次绑定登录或已有绑定的会话续登。 */
    public static class Entry {
        public final Long userId;
        public final String account;
        public final String rawPassword;
        public final Long reauthenticationBindingId;
        public final PendingCas cas;
        public final long expiresAt;

        Entry(Long userId, String account, String rawPassword, Long reauthenticationBindingId,
              PendingCas cas, long expiresAt) {
            this.userId = userId;
            this.account = account;
            this.rawPassword = rawPassword;
            this.reauthenticationBindingId = reauthenticationBindingId;
            this.cas = cas;
            this.expiresAt = expiresAt;
        }
    }

    private final ConcurrentHashMap<String, Entry> map = new ConcurrentHashMap<>();

    public String put(Long userId, String account, String rawPassword, PendingCas cas) {
        return put(userId, account, rawPassword, null, cas);
    }

    public String putReauthentication(Long userId, String account, long bindingId, PendingCas cas) {
        return put(userId, account, null, bindingId, cas);
    }

    private synchronized String put(Long userId, String account, String rawPassword, Long bindingId, PendingCas cas) {
        purge();
        if (map.size() >= 2000) throw new com.sap.common.BusinessException(429, "学校登录验证较忙，请稍后重试");
        String id = UUID.randomUUID().toString().replace("-", "");
        map.put(id, new Entry(userId, account, rawPassword, bindingId, cas, System.currentTimeMillis() + TTL_MS));
        return id;
    }

    public Entry get(String id) {
        if (id == null) return null;
        Entry e = map.get(id);
        if (e == null) return null;
        if (e.expiresAt < System.currentTimeMillis()) {
            map.remove(id);
            return null;
        }
        return e;
    }

    public void remove(String id) {
        map.remove(id);
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 60000)
    public void purge() {
        long now = System.currentTimeMillis();
        map.entrySet().removeIf(en -> en.getValue().expiresAt < now);
    }
}
