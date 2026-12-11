package com.sap.service.judger;

import com.fasterxml.jackson.databind.JsonNode;
import com.sap.common.BusinessException;
import com.sap.dto.judger.NodeRequest;
import com.sap.entity.judger.OjNode;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Exercise node lifecycle using in-memory transport, with no judge processes. */
class JudgerNodeLifecycleTest {
    private final JudgerNodesTest fixture = new JudgerNodesTest();

    @BeforeEach
    void setup() {
        fixture.setup();
    }

    @AfterEach
    void close() {
        fixture.teardown();
    }

    private JsonNode status(String state) {
        return fixture.json.valueToTree(Map.of("protocol",1,"state",state,"runtimeId",fixture.config.getRuntimeId(),
                "capacity",2,"freeSlots",2,"cpuCores",8,"error",false));
    }

    @Test
    void startupCreatesOneBuiltinAndReconcilesStoppedState() {
        var pool = fixture.pool;
        pool.initialize();
        var created = ArgumentCaptor.forClass(OjNode.class);
        verify(fixture.mapper).insert(created.capture());
        var builtin = created.getValue();
        assertTrue(builtin.getBuiltin());
        assertEquals(1,builtin.getMaxConcurrency());
        builtin.setId(7L);
        fixture.rows.add(builtin);
        when(fixture.transport.request(eq(builtin),eq("GET"),eq("/status"),isNull(),eq(3),isNull()))
                .thenReturn(status("STOPPED"));
        when(fixture.transport.request(eq(builtin),eq("POST"),eq("/start"),any(),eq(3),isNull()))
                .thenReturn(status("RUNNING"));
        pool.refresh(builtin);
        assertEquals("RUNNING",pool.view(builtin).get("state"));
        assertEquals(1,pool.freeSlots());
        assertEquals(8,pool.view(builtin).get("cpuCores"));
        assertEquals(false,pool.view(builtin).get("error"));
        assertThrows(BusinessException.class,() -> pool.delete(7L));
        var update = new NodeRequest();
        update.setName("内置");
        update.setEndpoint(builtin.getEndpoint());
        update.setMaxConcurrency(2);
        assertThrows(BusinessException.class,() -> pool.save(7L,update));
        update.setMaxConcurrency(1);
        assertEquals("内置",pool.save(7L,update).get("name"));
        when(fixture.mapper.selectCount(any())).thenReturn(1L);
        pool.initialize();
        verify(fixture.mapper,times(1)).insert(any(OjNode.class));
        verify(fixture.transport,timeout(2000).atLeast(3)).request(eq(builtin),eq("GET"),eq("/status"),isNull(),eq(3),isNull());
    }

    @Test
    void manageIndependentNodeAndPreserveStopUntilExplicitRestart() {
        var pool = fixture.pool;
        var request = new NodeRequest();
        request.setName(" 样例 ");
        request.setEndpoint("http://10.0.0.2:5051/");
        request.setMaxConcurrency(2);
        assertThrows(BusinessException.class,() -> pool.save(null,request));
        request.setToken("a".repeat(32));
        when(fixture.mapper.insert(any(OjNode.class))).thenAnswer(call -> {
            var node = call.<OjNode>getArgument(0);
            node.setId(3L);
            fixture.rows.add(node);
            return 1;
        });
        when(fixture.transport.request(any(),eq("GET"),eq("/status"),isNull(),eq(3),isNull()))
                .thenReturn(status("RUNNING"));
        when(fixture.transport.request(any(),eq("POST"),eq("/stop"),any(),anyInt(),isNull()))
                .thenReturn(status("STOPPED"));
        when(fixture.transport.request(any(),eq("POST"),eq("/start"),any(),anyInt(),isNull()))
                .thenReturn(status("RUNNING"));
        var view = pool.save(null,request);
        assertEquals("样例",view.get("name"));
        assertEquals("http://10.0.0.2:5051",view.get("endpoint"));
        assertEquals(2,pool.freeSlots());
        assertThrows(BusinessException.class,() -> pool.delete(3L));
        assertThrows(BusinessException.class,() -> pool.save(3L,request));
        assertEquals(false,pool.control(3L,"stop").get("enabled"));
        assertEquals("STOPPED",pool.control(3L,"refresh").get("state"));
        request.setToken(null);
        request.setMaxConcurrency(1);
        assertEquals(1,pool.save(3L,request).get("maxConcurrency"));
        assertEquals(0,pool.freeSlots());
        assertEquals(true,pool.control(3L,"start").get("enabled"));
        assertEquals(1,pool.freeSlots());
        pool.control(3L,"stop");
        pool.delete(3L);
        verify(fixture.mapper).deleteById(3L);
        assertThrows(BusinessException.class,() -> pool.control(3L,"unknown"));
        assertThrows(BusinessException.class,() -> pool.delete(999L));
    }
}
