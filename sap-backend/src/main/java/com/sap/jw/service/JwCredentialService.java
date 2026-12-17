package com.sap.jw.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.sap.common.BusinessException;
import com.sap.jw.config.JwProperties;
import com.sap.jw.entity.JwCredential;
import com.sap.jw.mapper.JwCredentialMapper;
import com.sap.jw.util.AesUtil;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 教务账号绑定的持久化：密码 AES 加密后落库。
 * <p>一个会员可绑定多个教务学号，按 (userId, account) 维度操作。</p>
 */
@Service
public class JwCredentialService {

    private final JwCredentialMapper mapper;
    private final JwProperties props;

    public JwCredentialService(JwCredentialMapper mapper, JwProperties props) {
        this.mapper = mapper;
        this.props = props;
    }

    /** 会员名下全部绑定（按绑定先后） */
    public List<JwCredential> listByUser(Long userId) {
        return mapper.selectList(
                new QueryWrapper<JwCredential>().eq("user_id", userId).orderByAsc("id"));
    }

    public JwCredential get(Long userId, String account) {
        return mapper.selectOne(
                new QueryWrapper<JwCredential>().eq("user_id", userId).eq("jw_account", account));
    }

    public boolean isBound(Long userId) {
        return !listByUser(userId).isEmpty();
    }

    /** 默认账号 = 最早绑定的；无则 null。 */
    public String defaultAccount(Long userId) {
        List<JwCredential> list = listByUser(userId);
        return list.isEmpty() ? null : list.get(0).getJwAccount();
    }

    /**
     * 新增或更新某个学号的绑定（密码加密存储）。
     * <p>用原生 UPDATE 先尝试复活/更新：能命中含“逻辑删除”的历史行（{@link #get} 带 deleted=0 过滤查不到它），
     * 0 行才插入。这样既修复了“以前解绑残留的软删行占着唯一索引 uk_user_account → 重绑报‘数据已存在’”的问题，
     * 也避免再次踩坑。</p>
     */
    public void save(Long userId, String account, String rawPassword) {
        String enc = AesUtil.encrypt(props.getAesKey(), rawPassword);
        int affected = mapper.reviveOrUpdate(userId, account, enc);
        if (affected == 0) {
            JwCredential c = new JwCredential();
            c.setUserId(userId);
            c.setJwAccount(account);
            c.setJwPasswordEnc(enc);
            c.setStatus(1);
            mapper.insert(c);
        }
    }

    /** 取解密后的学校密码（仅供登录链路内部使用）。 */
    public String getDecryptedPassword(Long userId, String account) {
        return getDecryptedPassword(required(userId, account));
    }

    /** 解密同一次读取获得的绑定，避免在复核身份时使用另一条绑定的账密。 */
    public String getDecryptedPassword(JwCredential credential) {
        return AesUtil.decrypt(props.getAesKey(), credential.getJwPasswordEnc());
    }

    /**
     * 解密一个由本服务生成的凭据密文。仅供后台任务在内存中短暂使用，绝不向接口返回。
     * 班级课表自动采集配置也使用同一套 AES 密钥，因此解密逻辑集中在这里，避免业务层
     * 直接依赖密钥配置。
     */
    public String decryptEncryptedPassword(String encrypted) {
        if (encrypted == null || encrypted.isBlank()) return null;
        try {
            return AesUtil.decrypt(props.getAesKey(), encrypted);
        } catch (RuntimeException e) {
            throw new BusinessException("教务密码密文已损坏，请重新保存自动采集凭据");
        }
    }

    /** 使用运行时配置的 AES 密钥加密一次性密码，供其它需要同等保护的配置使用。 */
    public String encryptPassword(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) return null;
        return AesUtil.encrypt(props.getAesKey(), rawPassword);
    }

    /**
     * 解绑：物理删除该学号的密文凭据。
     * <p>不走逻辑删除——一是隐私合规（解绑须真正从服务器删除学校密码），
     * 二是软删行会占着唯一索引 uk_user_account 导致同一学号无法重新绑定。</p>
     */
    public void unbind(Long userId, String account) {
        if (account == null || account.isBlank()) return;
        mapper.physicalDelete(userId, account.trim());
    }

    /** 保存教务账号备注；绑定记录天然按 (userId, account) 隔离。空白值表示清除。 */
    public String updateRemark(Long userId, String account, String remark) {
        String cleanAccount = account == null ? null : account.trim();
        JwCredential credential = required(userId, cleanAccount);
        String cleanRemark = remark == null ? null : remark.trim();
        if (cleanRemark != null && cleanRemark.isBlank()) cleanRemark = null;
        if (cleanRemark != null && cleanRemark.length() > 40) {
            throw new BusinessException(400, "备注不能超过 40 个字符");
        }
        credential.setRemark(cleanRemark);
        credential.setUpdatedAt(LocalDateTime.now());
        mapper.updateById(credential);
        return cleanRemark;
    }

    public void markSynced(Long userId, String account) {
        JwCredential c = get(userId, account);
        if (c != null) {
            c.setLastSyncAt(LocalDateTime.now());
            mapper.updateById(c);
        }
    }

    private JwCredential required(Long userId, String account) {
        if (account == null || account.isBlank()) throw new BusinessException("未指定教务账号");
        JwCredential c = get(userId, account);
        if (c == null) throw new BusinessException("尚未绑定该教务账号");
        return c;
    }
}
