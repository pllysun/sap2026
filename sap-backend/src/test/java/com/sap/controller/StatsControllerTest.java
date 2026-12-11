package com.sap.controller;

import com.sap.service.StatsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class StatsControllerTest {
    @Mock StatsService service;
    @InjectMocks StatsController controller;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void overviewAndTrendsDefaultToSevenDays() throws Exception {
        when(service.overview(7)).thenReturn(Map.of("activeUsers", 3));
        when(service.cosByUser(7)).thenReturn(List.of(Map.of("uploadBytes", 123)));
        when(service.cosTrend(7)).thenReturn(Map.of("download", List.of(42)));
        when(service.apiTrend(7)).thenReturn(Map.of("counts", List.of(10)));
        mvc.perform(get("/api/stats/overview")).andExpect(status().isOk()).andExpect(jsonPath("$.data.activeUsers").value(3));
        mvc.perform(get("/api/stats/cos/by-user")).andExpect(jsonPath("$.data[0].uploadBytes").value(123));
        mvc.perform(get("/api/stats/cos/trend")).andExpect(jsonPath("$.data.download[0]").value(42));
        mvc.perform(get("/api/stats/api/trend")).andExpect(jsonPath("$.data.counts[0]").value(10));
    }

    @Test
    void drillsIntoSelectedUsersAndEndpointsAndAppliesLimitDefaults() throws Exception {
        when(service.users()).thenReturn(List.of(Map.of("userId", 1)));
        mvc.perform(get("/api/stats/users")).andExpect(jsonPath("$.data[0].userId").value(1));
        mvc.perform(get("/api/stats/api/top")).andExpect(status().isOk());
        mvc.perform(get("/api/stats/api/detail")).andExpect(status().isOk());
        mvc.perform(get("/api/stats/api/by-user").param("userId", "1").param("days", "30")).andExpect(status().isOk());
        mvc.perform(get("/api/stats/api/by-endpoint").param("endpoint", "/study")).andExpect(status().isOk());
        mvc.perform(get("/api/stats/api/by-endpoint")).andExpect(status().isBadRequest());
        verify(service).apiTop(7, 20);
        verify(service).apiDetail(7, 1000);
        verify(service).apiByUser(1L, 30);
        verify(service).apiByEndpoint("/study", 7);
    }
}
