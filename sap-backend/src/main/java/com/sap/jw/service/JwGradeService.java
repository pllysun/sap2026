package com.sap.jw.service;

import com.sap.common.BusinessException;
import com.sap.jw.client.JwHttpSession;
import com.sap.jw.config.JwProperties;
import com.sap.jw.parser.GradeParser;
import com.sap.jw.util.JwErrorMessages;
import com.sap.jw.vo.GradeVO;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 成绩服务：抓取并解析学生全部课程成绩。
 */
@Service
public class JwGradeService {

    private static final Logger log = LoggerFactory.getLogger(JwGradeService.class);

    private static final String GRADE_FRAME_PATH = "/jsxsd/kscj/cjcx_frm";
    private static final String CJCX_PATH = "/jsxsd/kscj/cjcx_list";
    /** 旧版路由仅作兼容回退；当前新版由 cjcx_frm + AJAX cjcx_list 提供数据。 */
    private static final List<String> GRADE_PATHS = List.of(
            GRADE_FRAME_PATH,
            "/jsxsd/kscj/cjcx_query",
            CJCX_PATH,
            "/jsxsd/kscj/cjcx_list.do");

    private final JwSessionManager sessionManager;
    private final JwCredentialService credentialService;
    private final GradeParser parser;
    private final JwProperties props;

    public JwGradeService(JwSessionManager sessionManager, JwCredentialService credentialService,
                          GradeParser parser, JwProperties props) {
        this.sessionManager = sessionManager;
        this.credentialService = credentialService;
        this.parser = parser;
        this.props = props;
    }

    public List<GradeVO> getGrades(Long userId, String account) {
        List<GradeVO> grades = fetch(sessionManager.getSession(userId, account));
        // 只有明确返回登录页时才销毁会话；空响应/页面改版不能触发重复 CAS 登录。
        if (grades == null) {
            sessionManager.invalidate(userId, account);
            grades = fetch(sessionManager.getSession(userId, account));
            if (grades == null) {
                throw new BusinessException("教务登录未完成，请稍后重试；若仍失败，请重新绑定教务账号");
            }
        }
        credentialService.markSynced(userId, account);
        return grades;
    }

    /** 返回完整成绩（包括明确的空结果），仅用 null 表示需要重新登录。 */
    private List<GradeVO> fetch(JwHttpSession session) {
        try {
            Map<String, String> headers = navigationHeaders(session);
            String firstNonBlank = "";
            FormSpec query = null;
            for (String path : GRADE_PATHS) {
                var response = session.getFollow(session.getJwglBase() + path, 6, headers);
                if (response.statusCode() != 200) continue;
                String html = new String(response.body(), StandardCharsets.UTF_8);
                if (!html.isBlank() && firstNonBlank.isBlank()) firstNonBlank = html;
                if (path.endsWith("/cjcx_query") || html.contains("kscjQueryForm")) {
                    var form = queryForm(html, session.getJwglBase());
                    if (form != null) query = form;
                }
                // 带学期选项的默认页可能只显示最近一学期。
                if (query == null || query.terms().isEmpty()) {
                    var grades = readHtml(html);
                    if (grades != null) return grades;
                }
            }

            // 新版 cjcx_frm 通过 AJAX GET 加载成绩，POST 同一路径只会得到 0 字节响应。
            var ajaxGrades = fetchAjaxGrades(session, headers);
            if (ajaxGrades != null) return ajaxGrades;

            if (query != null) {
                var formGrades = fetchFormGrades(session, headers, query);
                if (formGrades != null) return formGrades;
            }

            // 当前页面的筛选表单由浏览器 POST 提交；GET 可能返回空响应或只返回页面壳。
            Map<String, String> form = new LinkedHashMap<>();
            form.put("xnxq01id", "");
            form.put("xnxqid", "");
            form.put("kclx", "");
            form.put("kcsx", "");
            form.put("kcxx", "");
            form.put("xsfs", "");
            Map<String, String> postHeaders = new LinkedHashMap<>(headers);
            postHeaders.put("Referer", session.getJwglBase() + CJCX_PATH);
            postHeaders.put("Origin", session.getJwglBase());
            postHeaders.put("X-Requested-With", "XMLHttpRequest");
            for (String path : GRADE_PATHS) {
                String url = session.getJwglBase() + path;
                HttpResponse<String> resp = session.postForm(url, form, postHeaders);
                if (resp == null || resp.statusCode() != 200 || resp.body() == null) continue;
                String html = resp.body();
                var grades = readHtml(html);
                if (grades != null) return grades;
                if (!html.isBlank() && firstNonBlank.isBlank()) firstNonBlank = html;
            }
            // 部分节点在不带分页参数的旧路由上也会返回 JSON，不能将默认首屏误当作全部成绩。
            var fallback = parser.gradePage(firstNonBlank);
            if (fallback != null) {
                if (!fallback.complete()) throw incompleteGrades();
                return fallback.grades();
            }
            if (isLoginPage(firstNonBlank)) return null;
            throw new BusinessException("学校成绩页面格式已更新，暂无法读取，请稍后重试");
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("获取成绩失败：" + JwErrorMessages.userDetail(
                    e, "学校成绩系统暂时异常，请稍后重试"));
        }
    }

    private List<GradeVO> readHtml(String html) {
        var page = parser.htmlPage(html);
        if (page == null) return null;
        if (!page.complete()) throw incompleteGrades();
        return page.grades();
    }

    /** 旧版表单可能预选某一学期。单学期结果不得当作全部成绩，缺任一学期都要中止同步。 */
    private List<GradeVO> fetchFormGrades(JwHttpSession session, Map<String, String> headers, FormSpec form)
            throws Exception {
        Map<String, String> postHeaders = new LinkedHashMap<>(headers);
        postHeaders.put("Referer", session.getJwglBase() + "/jsxsd/kscj/cjcx_query");
        postHeaders.put("Origin", session.getJwglBase());
        postHeaders.put("Cache-Control", "max-age=0");
        postHeaders.put("Sec-Fetch-Dest", "document");
        if (form.values().getOrDefault("kksj", "").isBlank()) {
            var response = session.postForm(form.action(), form.values(), postHeaders);
            if (response != null && response.statusCode() == 200) {
                var all = parser.htmlPage(response.body());
                // 表单提交“全部”后，学校仍可能回到预选的单学期，这时改为逐学期核对。
                if (all != null && all.selectedTerm().isBlank()) {
                    if (!all.complete()) throw incompleteGrades();
                    return all.grades();
                }
            }
        }
        if (form.terms().isEmpty()) return null;

        List<GradeVO> grades = new ArrayList<>();
        for (String term : form.terms()) {
            Map<String, String> values = new LinkedHashMap<>(form.values());
            values.put("kksj", term);
            var response = session.postForm(form.action(), values, postHeaders);
            if (response == null || response.statusCode() != 200) throw incompleteGrades();
            String html = response.body();
            if (html == null || html.isBlank()) {
                String query = "kksj=" + URLEncoder.encode(term, StandardCharsets.UTF_8)
                        + "&kcxz=&kcsx=&xsfs=" + URLEncoder.encode(values.getOrDefault("xsfs", "all"), StandardCharsets.UTF_8)
                        + "&kcmc=&mold=";
                var retry = session.getFollow(form.action() + "?" + query, 4, postHeaders);
                if (retry == null || retry.statusCode() != 200 || retry.body() == null) throw incompleteGrades();
                html = new String(retry.body(), StandardCharsets.UTF_8);
            }
            var page = parser.htmlPage(html);
            if (page == null || !page.complete()) throw incompleteGrades();
            // 空结果没有明细可核对，仍须确认页面的已选学期。
            if (!page.selectedTerm().isBlank() && !term.equals(page.selectedTerm())) throw incompleteGrades();
            for (GradeVO grade : page.grades()) {
                if (grade.getTerm().isBlank()) grade.setTerm(term);
                if (!term.equals(grade.getTerm())) throw incompleteGrades();
                grades.add(grade);
            }
        }
        return grades;
    }

    /** 调用新版成绩页实际使用的 layui AJAX GET 接口，按累计原始条数确认收齐全部记录。 */
    private List<GradeVO> fetchAjaxGrades(JwHttpSession session, Map<String, String> headers) {
        List<GradeVO> grades = new ArrayList<>();
        Map<String, String> ajaxHeaders = new LinkedHashMap<>(headers);
        ajaxHeaders.put("Referer", session.getJwglBase() + GRADE_FRAME_PATH);
        ajaxHeaders.put("Accept", "application/json, text/plain, */*");
        ajaxHeaders.put("X-Requested-With", "XMLHttpRequest");
        ajaxHeaders.put("Sec-Fetch-Dest", "empty");
        ajaxHeaders.put("Sec-Fetch-Mode", "cors");
        ajaxHeaders.put("Sec-Fetch-Site", "same-origin");

        final int pageSize = 200;
        int expected = -1;
        int received = 0;
        var seen = new LinkedHashSet<List<GradeVO>>();
        for (int page = 1; page <= 50; page++) {
            String query = "kksj=&kcxz=&kcsx=&kcmc=&xsfs=all"
                    + "&sfxsbcxq=1&fxkcmc=&zxsbjg=&showRdDelCj=&mold="
                    + "&pageNum=" + page + "&pageSize=" + pageSize;
            try {
                HttpResponse<byte[]> response = session.getFollow(
                        session.getJwglBase() + CJCX_PATH + "?" + query, 4, ajaxHeaders);
                if (response == null) throw incompleteGrades();
                int status = response.statusCode();
                String body = response.body() == null ? "" : new String(response.body(), StandardCharsets.UTF_8).trim();
                // 仅在首次探测未发现分页接口时走旧表单。明确的错误响应不能被旧页面的空表覆盖。
                boolean legacyPage = status == 200 && (body.isEmpty() || body.startsWith("<"));
                if (page == 1 && (status == 404 || status == 405 || legacyPage)) return null;
                if (status != 200) throw incompleteGrades();
                var result = parser.gradePage(body);
                if (result == null) throw incompleteGrades();
                int count = result.total();
                int size = result.rawSize();
                if (size != result.grades().size() || (count >= 0 && expected >= 0 && count != expected)) {
                    throw incompleteGrades();
                }
                if (count >= 0) expected = count;
                if (size > 0 && !seen.add(result.grades())) throw incompleteGrades();
                // 学校报告总数时按原始记录逐行保留，同课同分也可能对应不同考核。
                // 老接口没有总数时，仅略过相邻两页边界完整重复的记录。
                boolean overlap = expected < 0 && !grades.isEmpty() && size > 0
                        && grades.getLast().equals(result.grades().getFirst());
                grades.addAll(overlap ? result.grades().subList(1, size) : result.grades());
                received += size;
                if (expected >= 0) {
                    if (received == expected && grades.size() == expected) return grades;
                    if (received > expected || size == 0) throw incompleteGrades();
                } else if (size == 0) {
                    // 无总数的空页只能结束已有数据的分页，第一页空数组不足以证明成绩为零。
                    if (received == 0) throw incompleteGrades();
                    return grades;
                }
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                log.warn("成绩分页读取失败 page={} type={}", page, e.getClass().getSimpleName());
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                throw incompleteGrades();
            }
        }
        throw incompleteGrades();
    }

    private static BusinessException incompleteGrades() {
        return new BusinessException("成绩数据未完整返回，请稍后重新同步");
    }

    private record FormSpec(String action, Map<String, String> values, List<String> terms) {}

    private static FormSpec queryForm(String html, String base) {
        try {
            Document doc = Jsoup.parse(html);
            Element form = doc.selectFirst("form#kscjQueryForm");
            if (form == null) form = doc.select("form").stream()
                    .filter(e -> e.attr("action").contains("cjcx"))
                    .findFirst().orElse(null);
            if (form == null) return null;
            String action = form.attr("abs:action");
            if (action.isBlank()) {
                String declared = form.attr("action").trim();
                // 页面脚本在点击查询时才把 action 动态设为该路径，HTML 本身常为空。
                action = declared.isBlank()
                        ? base + CJCX_PATH
                        : java.net.URI.create(base).resolve(declared).toString();
            }
            Map<String, String> values = new LinkedHashMap<>();
            for (Element select : form.select("select[name]")) {
                // “最近一次”会隐藏正考或补考。只在表单实际提供“全部”时覆盖该筛选项。
                Element selected = "xsfs".equals(select.attr("name")) ? select.selectFirst("option[value=all]") : null;
                if (selected == null) selected = select.selectFirst("option[selected]");
                if (selected == null) selected = select.selectFirst("option");
                if (selected != null) values.put(select.attr("name"), selected.attr("value"));
            }
            for (Element input : form.select("input[name]")) {
                String name = input.attr("name").trim();
                String type = input.attr("type").trim().toLowerCase(Locale.ROOT);
                if (name.isBlank() || type.equals("button") || type.equals("submit") || type.equals("reset")
                        || type.equals("file") || ((type.equals("checkbox") || type.equals("radio"))
                        && !input.hasAttr("checked"))) continue;
                values.putIfAbsent(name, input.attr("value"));
            }
            var terms = form.select("select[name=kksj] option").stream()
                    .map(option -> option.attr("value").trim())
                    .filter(term -> term.matches("\\d{4}-\\d{4}-\\d"))
                    .distinct().toList();
            return new FormSpec(action, values, terms);
        } catch (Exception ignored) {
            return null;
        }
    }

    /** 成绩页同课表页一样由框架导航进入；新版 WebVPN 对无导航头的请求可能返回空响应。 */
    private static java.util.Map<String, String> navigationHeaders(JwHttpSession session) {
        String base = session.getJwglBase();
        java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();
        headers.put("Referer", base + "/jsxsd/framework/xsMainV.htmlx");
        headers.put("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8");
        headers.put("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
        headers.put("Upgrade-Insecure-Requests", "1");
        headers.put("Sec-Fetch-Dest", "document");
        headers.put("Sec-Fetch-Mode", "navigate");
        headers.put("Sec-Fetch-Site", "same-origin");
        headers.put("Sec-Fetch-User", "?1");
        return headers;
    }

    private static boolean isLoginPage(String html) {
        if (html == null) return false;
        String lower = html.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("name=\"loginform\"") || lower.contains("id=\"logindiv\"")
                || lower.contains("/jsxsd/xk/logintoxk") || lower.contains("欢迎登录教务系统");
    }
}
