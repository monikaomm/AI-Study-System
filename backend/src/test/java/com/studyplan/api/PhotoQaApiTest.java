package com.studyplan.api;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.studyplan.support.ApiTestBase;

/** 学生拍题问 AI：上传图片 → AI 讲思路 → 进答疑记录 */
class PhotoQaApiTest extends ApiTestBase {

    private static final String URL = "/api/student/qa/photo";

    private MockMultipartFile png() {
        byte[] png = new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
        return new MockMultipartFile("file", "question.png", "image/png", png);
    }

    @Test
    void photoGetsAnswered() throws Exception {
        post(URL, studentToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ANSWERED"))
                .andExpect(jsonPath("$.data.aiAnswer").isNotEmpty())
                .andExpect(jsonPath("$.data.aiNotice").value("AI 生成，仅供参考"))
                .andExpect(jsonPath("$.data.askText").value("（拍题提问）"));
    }

    @Test
    void askTextIsKeptInTheRecord() throws Exception {
        post(URL, studentToken(), "第三题不会")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.askText").value("（拍题）第三题不会"));
    }

    @Test
    void nonImageIsRejected() throws Exception {
        MockMultipartFile txt = new MockMultipartFile("file", "a.txt", "text/plain", "hi".getBytes());
        mvc.perform(MockMvcRequestBuilders.multipart(URL).file(txt)
                        .header("Authorization", "Bearer " + studentToken()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void teacherCannotUseStudentPhotoQa() throws Exception {
        post(URL, teacherToken()).andExpect(status().isForbidden());
    }

    private org.springframework.test.web.servlet.ResultActions post(String url, String token) throws Exception {
        return post(url, token, null);
    }

    private org.springframework.test.web.servlet.ResultActions post(String url, String token, String askText)
            throws Exception {
        var req = MockMvcRequestBuilders.multipart(url).file(png())
                .header("Authorization", "Bearer " + token);
        if (askText != null) {
            req = req.param("askText", askText);
        }
        return mvc.perform(req);
    }
}
