package com.mgdaas.whartonto;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthConfigControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void authConfigReportsTheDeploymentSelectedSessionStrategy() throws Exception {
        mockMvc.perform(get("/api/v1/auth/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.strategy").value("LOCAL"))
                .andExpect(jsonPath("$.data.loginPath").value("/api/v1/auth/session"))
                .andExpect(jsonPath("$.data.logoutPath").value("/api/v1/auth/session"))
                .andExpect(jsonPath("$.data.loginMethod").value("PASSWORD"))
                .andExpect(jsonPath("$.data.accountUrl").doesNotExist())
                .andExpect(jsonPath("$.data.mode").doesNotExist())
                .andExpect(jsonPath("$.data.oidcLoginPath").doesNotExist());
    }
}
