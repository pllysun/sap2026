package com.sap.jw.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.sap.common.BusinessException;
import com.sap.common.Result;
import com.sap.jw.entity.JwCredential;
import com.sap.jw.service.JwCredentialService;
import com.sap.jw.service.JwGradeShareService;
import com.sap.jw.service.JwGradeShareService.Download;
import com.sap.jw.service.JwGradeShareService.FileInfo;
import com.sap.jw.service.JwGradeShareService.Link;
import com.sap.jw.service.JwGradeShareService.ManagedLink;
import com.sap.jw.service.JwGradeShareService.Owner;
import com.sap.service.AppAccessService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/jw")
public class JwGradeShareController {
    private static final String NO_STORE = "private, no-store";
    private static final String INVALID_LINK = "链接已失效";
    private static final String CSP = "default-src 'none'; script-src 'self'; connect-src 'self';"
            + " form-action 'self'; base-uri 'none'; frame-ancestors 'none'";
    private static final Map<String, MediaType> FORMATS = Map.of(
            "md", MediaType.parseMediaType("text/markdown; charset=UTF-8"),
            "pdf", MediaType.APPLICATION_PDF,
            "xlsx", MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    );

    private final JwGradeShareService shares;
    private final JwCredentialService credentials;
    private final AppAccessService access;

    public JwGradeShareController(JwGradeShareService shares, JwCredentialService credentials,
                                  AppAccessService access) {
        this.shares = shares;
        this.credentials = credentials;
        this.access = access;
    }

    @PostMapping(path = "/grade-shares", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public Result<Link> create(@RequestParam String account, @RequestParam String format,
                               @RequestParam String filename, @RequestParam String scope,
                               HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE);
        Owner owner = requireOwner(account);
        if (!FORMATS.containsKey(format) || scope.isBlank() || scope.length() > 80
                || scope.codePoints().anyMatch(Character::isISOControl)
                || !filename.matches("成绩-[\\p{L}\\p{N}_-]{1,50}\\." + format)) {
            throw new BusinessException(400, "成绩文件信息无效");
        }

        int limit = JwGradeShareService.MAX_FILE_BYTES;
        if (request.getContentLengthLong() > limit) throw fileTooLarge();
        byte[] bytes = request.getInputStream().readNBytes(limit + 1);
        if (bytes.length == 0) throw new BusinessException(400, "成绩文件为空");
        if (bytes.length > limit) throw fileTooLarge();

        // The request body can block while receiving the file. Check the binding again after it arrives.
        if (!owner.equals(requireOwner(account))) throw new BusinessException(403, "教务账号授权已失效");
        return Result.ok(shares.create(owner, filename, format, scope, bytes));
    }

    @GetMapping("/grade-shares")
    public Result<List<ManagedLink>> list(@RequestParam String account, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE);
        return Result.ok(shares.list(requireOwner(account)));
    }

    @DeleteMapping("/grade-shares/{id}")
    public Result<Void> delete(@RequestParam String account, @PathVariable String id) {
        shares.delete(requireOwner(account), id);
        return Result.ok();
    }

    @GetMapping("/grade-share/receive")
    public ResponseEntity<Resource> receive() {
        return publicResponse(HttpStatus.OK)
                .contentType(MediaType.parseMediaType("text/html; charset=UTF-8"))
                .body(new ClassPathResource("grade-share/receive.html"));
    }

    @GetMapping("/grade-share/receive.js")
    public ResponseEntity<Resource> script() {
        return publicResponse(HttpStatus.OK)
                .contentType(MediaType.parseMediaType("text/javascript; charset=UTF-8"))
                .body(new ClassPathResource("grade-share/receive.js"));
    }

    @PostMapping(path = "/grade-share/info", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<FileInfo> info(@RequestParam(defaultValue = "") String token) {
        return shares.info(token)
                .map(info -> publicResponse(HttpStatus.OK).body(info))
                .orElseGet(() -> publicResponse(HttpStatus.GONE).build());
    }

    @PostMapping(path = "/grade-share/download", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<?> download(@RequestParam(defaultValue = "") String token) {
        Download file = shares.download(token).orElse(null);
        if (file == null) {
            return publicResponse(HttpStatus.GONE)
                    .contentType(MediaType.parseMediaType("text/plain; charset=UTF-8"))
                    .body(INVALID_LINK);
        }
        FileInfo info = file.info();
        String disposition = ContentDisposition.attachment()
                .filename(info.filename(), StandardCharsets.UTF_8)
                .build().toString();
        return publicResponse(HttpStatus.OK)
                .header("X-Accel-Buffering", "no")
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                .contentType(FORMATS.get(info.format()))
                .contentLength(info.size())
                .body(file.bytes());
    }

    private Owner requireOwner(String account) {
        long userId = StpUtil.getLoginIdAsLong();
        access.requireFullAccess(userId);
        if (account.isBlank()) throw new BusinessException(400, "未指定教务账号");
        JwCredential binding = credentials.get(userId, account.trim());
        if (binding == null || !Integer.valueOf(1).equals(binding.getStatus())) {
            throw new BusinessException(403, "教务账号授权已失效");
        }
        return new Owner(userId, binding.getJwAccount());
    }

    private static BusinessException fileTooLarge() {
        return new BusinessException(413, "成绩文件超过 5 MiB，仍可保存到手机");
    }

    private static ResponseEntity.BodyBuilder publicResponse(HttpStatus status) {
        return ResponseEntity.status(status)
                .header(HttpHeaders.CACHE_CONTROL, NO_STORE)
                .header("Referrer-Policy", "no-referrer")
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", CSP);
    }
}
