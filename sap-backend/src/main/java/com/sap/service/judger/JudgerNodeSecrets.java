package com.sap.service.judger;
import com.sap.common.BusinessException;
import com.sap.config.judger.JudgerProperties;
import com.sap.entity.judger.OjNode;
import com.sap.jw.util.AesUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.nio.channels.SeekableByteChannel;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.security.SecureRandom;
import java.util.HexFormat;

@Service @RequiredArgsConstructor
public class JudgerNodeSecrets {
    private final JudgerProperties config;
    private synchronized String key() {
        try {
            Path path=Path.of(config.getNodeKeyFile());
            if (!Files.exists(path)) {
                Files.createDirectories(path.toAbsolutePath().getParent());
                byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);
                try (var channel = createPrivateFile(path)) {
                    var data = java.nio.ByteBuffer.wrap(HexFormat.of().formatHex(bytes)
                            .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                    while (data.hasRemaining()) channel.write(data);
                }
            }
            String value=Files.readString(path).strip();
            if (!value.matches("[0-9a-fA-F]{64}")) throw new IllegalStateException("节点密钥格式错误");
            return value;
        } catch(Exception e) { throw new BusinessException(503,"节点密钥存储不可用"); }
    }
    private static SeekableByteChannel createPrivateFile(Path path) throws java.io.IOException {
        var options = Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        if (Files.getFileAttributeView(path, PosixFileAttributeView.class) != null) {
            return Files.newByteChannel(path, options,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        }
        // Windows 文件创建时即设置访问权限，不让写入的内容继承共享目录的读权限。
        var owner = path.getFileSystem().getUserPrincipalLookupService()
                .lookupPrincipalByName(System.getProperty("user.name"));
        var access = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build();
        FileAttribute<List<AclEntry>> acl = new FileAttribute<>() {
            public String name() { return "acl:acl"; }
            public List<AclEntry> value() { return List.of(access); }
        };
        var channel = Files.newByteChannel(path, options, acl);
        try {
            // Windows 可附加父目录的继承项，写入前显式只保留当前用户。
            Files.getFileAttributeView(path, AclFileAttributeView.class).setAcl(acl.value());
            return channel;
        } catch (java.io.IOException | RuntimeException failure) {
            channel.close();
            Files.deleteIfExists(path);
            throw failure;
        }
    }

    public String encrypt(String token) { return AesUtil.encrypt(key(),token); }
    public String token(OjNode node) {
        try { return Boolean.TRUE.equals(node.getBuiltin()) ? Files.readString(Path.of(config.getTokenFile())).strip() : AesUtil.decrypt(key(),node.getTokenCipher()); }
        catch(Exception e) { throw new BusinessException(503,"节点凭据不可用"); }
    }
}
