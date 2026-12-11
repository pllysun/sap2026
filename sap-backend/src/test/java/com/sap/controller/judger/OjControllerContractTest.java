package com.sap.controller.judger;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sap.dto.judger.*;
import com.sap.service.judger.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OjControllerContractTest {
    @Test
    void learningAndSolutionResponsesArePrivateAndScopedToTheCurrentUser() {
        var learning = mock(OjLearningService.class);
        var plans = new OjLearningController(learning);
        var solutions = mock(OjSolutionService.class);
        var editor = new OjSolutionAdminController(solutions);
        var viewer = new OjSolutionController(solutions);
        var action = new LearningAction();
        action.setAction("BOOKMARK");
        action.setProblemId(2L);
        action.setBookmarked(true);
        var document = new ProblemSolutionDocument();
        document.setProblemSlug("sample");
        when(learning.overview(8L)).thenReturn(Map.of("version",1L));
        when(learning.update(8L,action)).thenReturn(Map.of("version",2L));
        when(solutions.library(2L,8L)).thenReturn(Map.of("unlocked",true));
        when(solutions.inSet(3L,4L,8L)).thenReturn(Map.of("unlocked",false));
        when(solutions.admin(2L)).thenReturn(Map.of("document",document));
        when(solutions.save(2L,document)).thenReturn(Map.of("saved",true));
        when(solutions.importDocuments(List.of(document))).thenReturn(Map.of("imported",1));
        try (var auth = mockStatic(StpUtil.class)) {
            auth.when(StpUtil::getLoginIdAsLong).thenReturn(8L);
            var read = new MockHttpServletResponse();
            var write = new MockHttpServletResponse();
            var inLibrary = new MockHttpServletResponse();
            var inSet = new MockHttpServletResponse();
            assertEquals(Map.of("version",1L),plans.overview(read).getData());
            assertEquals(Map.of("version",2L),plans.update(action,write).getData());
            assertEquals(Map.of("unlocked",true),viewer.library(2L,inLibrary).getData());
            assertEquals(Map.of("unlocked",false),viewer.inSet(3L,4L,inSet).getData());
            for (var response : List.of(read,write,inLibrary,inSet)) {
                assertEquals("private, no-store",response.getHeader("Cache-Control"));
                assertEquals("sap-token",response.getHeader("Vary"));
            }
            var admin = new MockHttpServletResponse();
            assertEquals(Map.of("document",document),editor.detail(2L,admin).getData());
            assertEquals("private, no-store",admin.getHeader("Cache-Control"));
            assertEquals(Map.of("saved",true),editor.save(2L,document).getData());
            assertEquals(Map.of("imported",1),editor.batch(List.of(document)).getData());
        }
    }

    @Test
    void nodeManagementForwardsTheSelectedNodeAndConvertsCapacityReportsToJson() {
        var nodes = mock(JudgerNodes.class);
        var json = new ObjectMapper();
        var admin = new OjNodeController(nodes);
        var reports = new OjNodeHeartbeatController(nodes,json);
        var request = new NodeRequest();
        request.setName("fixture");
        when(nodes.overview()).thenReturn(Map.of("capacity",4));
        when(nodes.save(null,request)).thenReturn(Map.of("id",5L));
        when(nodes.save(5L,request)).thenReturn(Map.of("name","fixture"));
        when(nodes.control(5L,"stop")).thenReturn(Map.of("enabled",false));
        assertEquals(Map.of("capacity",4),admin.list().getData());
        assertEquals(Map.of("id",5L),admin.create(request).getData());
        assertEquals(Map.of("name","fixture"),admin.update(5L,request).getData());
        assertEquals(Map.of("enabled",false),admin.control(5L,"stop").getData());
        var sample = Map.<String,Object>of("freeSlots",3);
        assertEquals(200,reports.heartbeat(5L,null,sample).getCode());
        verify(nodes).heartbeat(5L,null,json.valueToTree(sample));
        assertEquals(200,admin.delete(5L).getCode());
        verify(nodes).delete(5L);
    }
}
