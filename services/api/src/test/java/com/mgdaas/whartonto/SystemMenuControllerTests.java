package com.mgdaas.whartonto;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SystemMenuControllerTests {
    @Autowired
    private MockMvc mockMvc;

    @Test
    void systemAdminCanListAndReplaceSystemMenuItems() throws Exception {
        var adminToken = TestAuth.adminSession(mockMvc);

        mockMvc.perform(get("/api/v1/system/menu-items")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].itemKey", hasItem("home")))
                .andExpect(jsonPath("$.data[*].label", hasItem("工作台")));

        mockMvc.perform(put("/api/v1/system/menu-items")
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "items": [
                                    {
                                      "itemKey": "home",
                                      "label": "工作台",
                                      "path": "/home",
                                      "iconKey": "home",
                                      "groupKey": "overview",
                                      "groupLabel": "概览",
                                      "groupSortOrder": 10,
                                      "enabled": true,
                                      "fixed": true,
                                      "sortOrder": 10
                                    },
                                    {
                                      "itemKey": "custom-dashboard",
                                      "label": "自定义看板",
                                      "path": "/future/dashboard",
                                      "iconKey": "circle",
                                      "groupKey": "custom",
                                      "groupLabel": "自定义",
                                      "groupSortOrder": 80,
                                      "enabled": true,
                                      "fixed": false,
                                      "sortOrder": 10
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[1].itemKey").value("custom-dashboard"))
                .andExpect(jsonPath("$.data[1].path").value("/future/dashboard"));

        mockMvc.perform(get("/api/v1/system/menu-items")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].itemKey", hasItem("custom-dashboard")));
    }

    @Test
    void regularUserCanReadButCannotReplaceSystemMenuItems() throws Exception {
        var analystToken = TestAuth.session(mockMvc, "analyst", "analyst");

        mockMvc.perform(get("/api/v1/system/menu-items")
                        .with(csrf())
                        .cookie(analystToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].itemKey", hasItem("home")));

        mockMvc.perform(put("/api/v1/system/menu-items")
                        .with(csrf())
                        .cookie(analystToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "items": [
                                    {
                                      "itemKey": "home",
                                      "label": "工作台",
                                      "path": "/home",
                                      "iconKey": "home",
                                      "groupKey": "overview",
                                      "groupLabel": "概览",
                                      "groupSortOrder": 10,
                                      "enabled": true,
                                      "fixed": true,
                                      "sortOrder": 10
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("SYSTEM_FORBIDDEN"));
    }
}
