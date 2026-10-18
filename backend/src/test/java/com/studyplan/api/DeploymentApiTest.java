package com.studyplan.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;

import com.studyplan.support.ApiTestBase;

/**
 * 部署相关：/api/health 免登录；prod 配置（application-prod.yml）叠加后——验证码不随接口返回、Swagger 关闭、
 * 不放行跨域来源，而经 nginx 同源转发（Host 或 X-Forwarded-Host 带上浏览器看到的主机与端口）的请求正常通过。
 */
@ActiveProfiles({ "test", "prod" })
class DeploymentApiTest extends ApiTestBase {

    private static final String LOGIN = "{\"phone\":\"13800000001\",\"password\":\"Test1234\"}";

    @Test
    void healthNeedsNoLoginAndReportsTheDatabase() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.db").value("UP"));
        // 只放开这一个路径，其余接口照旧要登录
        mvc.perform(get("/api/catalog/subjects")).andExpect(status().isUnauthorized());
    }

    @Test
    void prodHidesSmsCodesAndSwagger() throws Exception {
        mvc.perform(post("/api/auth/sms-code").contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsString(Map.of("phone", "13811112222", "scene", "REGISTER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.devCode").doesNotExist());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
    }

    @Test
    void sameOriginThroughTheProxyPassesAndOtherOriginsAreRefused() throws Exception {
        // nginx 设置 Host $http_host：浏览器在 http://localhost:8000 打开站点，Origin 与 Host 一致 → 同源，正常登录
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN)
                        .header("Host", "localhost:8000").header("Origin", "http://localhost:8000"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.token").isString());
        // 只靠 X-Forwarded-Host 也行（前面还有一层代理改写了 Host 时）
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN)
                        .header("Host", "app:8080").header("X-Forwarded-Host", "localhost:8000")
                        .header("Origin", "http://localhost:8000"))
                .andExpect(status().isOk());
        // 陷阱：代理把 Host 换成了容器地址又不带 X-Forwarded-Host → Spring 判为跨域，而 prod 不放行任何来源 → 403
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN)
                        .header("Host", "app:8080").header("Origin", "http://localhost:8000"))
                .andExpect(status().isForbidden());
        // 开发用的 5173 来源在 prod 不再放行
        mvc.perform(options("/api/auth/login").header("Host", "localhost:8000")
                        .header("Origin", "http://localhost:5173").header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }
}
