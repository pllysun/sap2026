package com.sap.service;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sap.common.BusinessException;
import com.sap.common.PageResult;
import com.sap.controller.AppFeedbackController;
import com.sap.dto.FeedbackCommentCreateDTO;
import com.sap.dto.FeedbackIssueCreateDTO;
import com.sap.entity.AppFeedbackComment;
import com.sap.entity.AppFeedbackIssue;
import com.sap.entity.User;
import com.sap.mapper.AppFeedbackCommentMapper;
import com.sap.mapper.AppFeedbackIssueMapper;
import com.sap.mapper.UserMapper;
import com.sap.service.mail.EmailBusinessHooks;
import com.sap.vo.AdminFeedbackIssueVO;
import com.sap.vo.AppFeedbackSummaryVO;
import com.sap.vo.FeedbackIssueVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AppFeedbackWorkflowTest {
    private final AppFeedbackIssueMapper issues = mock(AppFeedbackIssueMapper.class);
    private final AppFeedbackCommentMapper comments = mock(AppFeedbackCommentMapper.class);
    private final UserMapper users = mock(UserMapper.class);
    private final StatsService stats = mock(StatsService.class);
    private final CosService cos = mock(CosService.class);
    private final EmailBusinessHooks hooks = mock(EmailBusinessHooks.class);
    private final AppFeedbackService service = new AppFeedbackService(issues, comments, users, stats, mock(AppVersionService.class), cos);
    private final AppFeedbackController controller = new AppFeedbackController(service, mock(AppAccessService.class));
    private final AppFeedbackIssue issue = new AppFeedbackIssue();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "emailHooks", hooks);
        issue.setId(1L);
        issue.setReporterId(10L);
        issue.setCategory("FEATURE");
        issue.setStatus("CLOSED");
        issue.setClosedBy(0L);
        issue.setImageUrls("old broken record");
        when(issues.selectForUpdate(1L)).thenReturn(issue);
        when(issues.selectById(1L)).thenReturn(issue);
    }

    @Test
    @SuppressWarnings("unchecked")
    void adminGetsContactInfoFromSingleBatchAndMayClarifyClosedIssue() {
        var reporter = new User();
        reporter.setId(10L);
        reporter.setStudentId("2026001");
        reporter.setQq("1234567");
        var admin = new User();
        admin.setId(8L);
        admin.setStudentId(AppFeedbackService.MAINTAINER_STUDENT_ID);
        when(users.selectBatchIds(any())).thenReturn(List.of(reporter));
        when(users.selectById(8L)).thenReturn(admin);
        when(users.selectById(10L)).thenReturn(reporter);
        var page = new Page<AppFeedbackIssue>(1, 20, 1);
        page.setRecords(List.of(issue));
        when(issues.selectPage(any(Page.class), any(Wrapper.class))).thenReturn(page);
        when(stats.scheduleUsage(7)).thenReturn(new ScheduleUsageService.Summary(7, 12, 11, LocalDate.now(), List.of(), List.of()));
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(8L);
            login.when(StpUtil::getRoleList).thenReturn(List.of("legacy", "1"));
            var rows = (PageResult<AdminFeedbackIssueVO>) controller.adminList(0, 150, "", "FEATURE", null, false).getData();
            assertEquals(1, rows.getCurrent());
            assertEquals(100, rows.getSize());
            assertEquals("1234567", rows.getRecords().getFirst().getReporterQq());
            verify(users).selectBatchIds(any());
            var adminRow = (AdminFeedbackIssueVO) controller.adminDetail(1L).getData();
            assertEquals("2026001", adminRow.getReporterAccount());
            var detail = (FeedbackIssueVO) controller.detail(1L).getData();
            assertEquals(FeedbackIssueVO.class, detail.getClass());
            assertFalse(detail.isCanComment());
            assertEquals("系统", detail.getClosedByName());
            assertTrue(detail.getImages().isEmpty());
            var userRows = (PageResult<FeedbackIssueVO>) controller.list(1, 20, "CLOSED", "FEATURE", "", true).getData();
            assertEquals(FeedbackIssueVO.class, userRows.getRecords().getFirst().getClass());
            var comment = new FeedbackCommentCreateDTO();
            assertThrows(BusinessException.class, () -> controller.adminComment(1L, comment));
            comment.setContent("  下一个版本已修复  ");
            assertThrows(BusinessException.class, () -> service.comment(8L, true, 1L, comment));
            controller.adminComment(1L, comment);
            verify(users).selectById(8L);
            verify(hooks).issueReplied(eq(issue), argThat(c -> Boolean.TRUE.equals(c.getAdminReply())
                    && "下一个版本已修复".equals(c.getContent())), same(admin));
            assertEquals("CLOSED", issue.getStatus());
            var summary = (AppFeedbackSummaryVO) controller.summary(7).getData();
            assertEquals(12L, summary.getScheduleUsers());
        }
    }

    @Test
    void invalidFeedbackNeverPersistsAndConcurrentDeleteReportsNotFound() {
        var dto = new FeedbackIssueCreateDTO();
        assertThrows(BusinessException.class, () -> service.create(10L, true, dto));
        dto.setTitle("请改进选课页面");
        assertThrows(BusinessException.class, () -> service.create(10L, true, dto));
        dto.setContent("希望可以直接看到课程对应的学分。");
        for (String image : List.of("", "invalid url", "x".repeat(1025))) {
            dto.setImages(List.of(image));
            assertThrows(BusinessException.class, () -> service.create(10L, true, dto));
        }
        dto.setImages(List.of());
        when(users.lockActiveUserById(10L)).thenReturn(null);
        assertEquals(404, assertThrows(BusinessException.class, () -> service.create(10L, true, dto)).getCode());
        verify(issues, never()).insert(any(AppFeedbackIssue.class));
        assertThrows(BusinessException.class, () -> service.changeStatus(8L, 1L, ""));
        assertThrows(BusinessException.class, () -> service.changeStatus(8L, 1L, "unknown"));
        assertEquals(404, assertThrows(BusinessException.class, () -> service.deleteIssue(1L)).getCode());
    }

    @Test
    void rejectsUnsupportedFiltersAndMissingRowsBeforeWritingFeedback() {
        assertThrows(BusinessException.class, () -> service.list(10L, false, 1, 20, "OPEN", "unknown", "", false));
        assertThrows(BusinessException.class, () -> service.detail(10L, false, 87L));
        assertThrows(BusinessException.class, () -> service.deleteIssue(87L));
        var draft = new FeedbackIssueCreateDTO();
        draft.setTitle("课表周次错误");
        draft.setContent("周视图和月视图的周次对不上。");
        draft.setImages(java.util.Collections.nCopies(5, "https://files.example.org/a.png"));
        assertThrows(BusinessException.class, () -> service.create(10L, false, draft));
        verify(issues, never()).insert(any(AppFeedbackIssue.class));
        verify(comments, never()).hardDeleteByIssueId(any());
    }

    @Test
    void emptyOversizeAndMismatchedPhotosFailBeforeUpload() {
        var large = mock(MultipartFile.class);
        when(large.getSize()).thenReturn(8L * 1024 * 1024 + 1);
        byte[] jpeg = {-1, -40, -1, 0};
        for (MultipartFile invalid : List.of(large, new MockMultipartFile("empty", new byte[0]),
                new MockMultipartFile("files", "screen.png", "image/png", jpeg),
                new MockMultipartFile("files", "screen.png", "image/jpg", jpeg))) {
            assertEquals(400, assertThrows(BusinessException.class,
                    () -> service.uploadImages(10L, false, new MultipartFile[]{invalid})).getCode());
        }
        assertThrows(BusinessException.class, () -> service.uploadImages(10L, true, new MultipartFile[5]));
        assertThrows(BusinessException.class, () -> service.uploadImages(10L, true, new MultipartFile[0]));
        verifyNoInteractions(cos);
        var photo = new MockMultipartFile("files", "photo.jpg", "image/jpg", jpeg);
        assertThrows(BusinessException.class, () -> service.uploadImages(10L, true, new MultipartFile[]{photo}));
        verify(cos).upload(photo);
    }

    @Test
    void validatesTheEntireBatchBeforeUploadingAndDeduplicatesReturnedPhotoUrls() throws Exception {
        var jpg = new MockMultipartFile("files", "photo.jpeg", "image/jpeg", new byte[]{-1,-40,-1,0});
        var gif = new MockMultipartFile("files", "animation.gif", "image/gif", "GIF89a000000".getBytes());
        var webp = new MockMultipartFile("files", "screen.webp", "image/webp", "RIFF0000WEBP".getBytes());
        var broken = mock(MultipartFile.class);
        when(broken.getContentType()).thenReturn("image/jpeg");
        when(broken.getInputStream()).thenThrow(new IOException("read failed"));
        for (MultipartFile invalid : List.of(broken, new MockMultipartFile("files", "a.txt", "text/plain", new byte[]{1}))) {
            assertThrows(BusinessException.class, () -> service.uploadImages(10L, true, new MultipartFile[]{jpg, invalid}));
        }
        verifyNoInteractions(cos);
        when(cos.isOwnedPublicHost("files.example.org")).thenReturn(true);
        when(cos.upload(any())).thenAnswer(call -> Map.of("url", "https://files.example.org/" + call.getArgument(0, MultipartFile.class).getOriginalFilename()));
        var urls = service.uploadImages(10L, true, new MultipartFile[]{jpg, gif, webp, jpg});
        assertEquals(List.of("https://files.example.org/photo.jpeg", "https://files.example.org/animation.gif",
                "https://files.example.org/screen.webp"), urls);
    }
}
