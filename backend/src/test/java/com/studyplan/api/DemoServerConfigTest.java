package com.studyplan.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import com.studyplan.support.ApiTestBase;

/** 演示服务器：prod 配置下仍可用环境变量 SMS_EXPOSE_CODE=true 打开"验证码随接口返回"（默认关闭见 DeploymentApiTest） */
@ActiveProfiles({ "test", "prod" })
@TestPropertySource(properties = "SMS_EXPOSE_CODE=true")
class DemoServerConfigTest extends ApiTestBase {

    @Test
    void demoServerCanExposeSmsCodesThroughAnEnvironmentVariable() throws Exception {
        mvc.perform(post("/api/auth/sms-code").contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsString(Map.of("phone", "13811112223", "scene", "REGISTER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.devCode").isString());
    }
}
