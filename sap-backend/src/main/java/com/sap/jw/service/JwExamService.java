package com.sap.jw.service;

import com.sap.common.BusinessException;
import com.sap.jw.client.JwHttpSession;
import com.sap.jw.config.JwProperties;
import com.sap.jw.parser.ExamParser;
import com.sap.jw.util.JwErrorMessages;
import com.sap.jw.vo.ExamVO;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import org.jsoup.Jsoup;

/**
 * 考试安排服务：按学期抓取并解析考试安排。
 */
@Service
public class JwExamService {

    private static final String LIST_PATH = "/jsxsd/xsks/xsksap_list";
    private static final String QUERY_PATH = "/jsxsd/xsks/xsksap_query";
    private final JwSessionManager sessionManager;
    private final JwCredentialService credentialService;
    private final ExamParser parser;
    private final JwProperties props;

    public JwExamService(JwSessionManager sessionManager, JwCredentialService credentialService,
                         ExamParser parser, JwProperties props) {
        this.sessionManager = sessionManager;
        this.credentialService = credentialService;
        this.parser = parser;
        this.props = props;
    }

    /** 获取指定学期考试安排；term 为空时取考试查询页默认学期。 */
    public List<ExamVO> getExams(Long userId, String account, String term) {
        JwHttpSession session = sessionManager.getSession(userId, account);
        String t = (term == null || term.isBlank()) ? defaultTerm(session) : term.trim();

        String html = fetchList(session, t);
        if (!hasTable(html)) {
            sessionManager.invalidate(userId, account);
            session = sessionManager.getSession(userId, account);
            if (t.isBlank()) t = defaultTerm(session);
            html = fetchList(session, t);
        }
        if (!hasTable(html)) {
            throw new BusinessException("获取考试安排失败，请稍后重试");
        }
        var exams = parser.parse(html);
        credentialService.markSynced(userId, account);
        return exams;
    }

    private static boolean hasTable(String html) {
        return html != null && Jsoup.parse(html).selectFirst("table#dataList") != null;
    }

    private String fetchList(JwHttpSession session, String term) {
        try {
            return session.postForm(session.getJwglBase() + LIST_PATH,
                    Map.of("xnxqid", term == null ? "" : term, "xqlb", "")).body();
        } catch (Exception e) {
            throw new BusinessException("获取考试安排失败：" + JwErrorMessages.userDetail(
                    e, "学校考试系统暂时异常，请稍后重试"));
        }
    }

    private String defaultTerm(JwHttpSession session) {
        try {
            String html = session.get(session.getJwglBase() + QUERY_PATH).body();
            var doc = Jsoup.parse(html);
            var term = doc.selectFirst("select[name=xnxqid] option[selected][value]");
            if (term == null) term = doc.selectFirst("option[selected][value]");
            return term == null ? "" : term.attr("value").trim();
        } catch (Exception e) {
            return "";
        }
    }
}
