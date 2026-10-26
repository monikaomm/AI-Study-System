package com.studyplan.controller;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.common.PageResult;
import com.studyplan.dto.CommunityDtos.Community;
import com.studyplan.dto.CommunityDtos.Post;
import com.studyplan.dto.CommunityDtos.PostRequest;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.CommunityService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * UC-C-06 教师端班级社区。
 * <p>教师只能进自己创建的班级；可以看全部帖子（含被拦截的），可以删本班任意帖子。
 */
@Tag(name = "教师端 · 班级社区", description = "UC-C-06 社区：查看本班社区 / 发帖 / 删帖")
@RestController
@RequestMapping("/api/teacher/classes/{clazzId}/community")
@RequireRole(Role.TEACHER)
public class TeacherCommunityController {

    private final CommunityService community;

    public TeacherCommunityController(CommunityService community) {
        this.community = community;
    }

    @Operation(summary = "班级社区信息", description = "不是自己的班 403")
    @GetMapping
    public ApiResponse<Community> info(@PathVariable Long clazzId) {
        return ApiResponse.ok(community.teacherCommunity(UserContext.userId(), clazzId));
    }

    @Operation(summary = "帖子列表", description = "按时间倒序；被管理员拦截的帖子也会返回，blocked=true")
    @GetMapping("/posts")
    public ApiResponse<PageResult<Post>> posts(@PathVariable Long clazzId,
                                               @RequestParam(defaultValue = "1") long page,
                                               @RequestParam(defaultValue = "20") long size) {
        return ApiResponse.ok(community.teacherPosts(UserContext.userId(), clazzId, page, size));
    }

    @Operation(summary = "在班级社区发通知", description = "不超过 500 字；含敏感内容 400 SENSITIVE_CONTENT")
    @PostMapping("/posts")
    public ApiResponse<Post> post(@PathVariable Long clazzId, @Valid @RequestBody PostRequest req) {
        return ApiResponse.ok(community.teacherPost(UserContext.userId(), clazzId, req.content()));
    }

    @Operation(summary = "删除帖子", description = "可以删本班任意帖子（包括学生发的）")
    @DeleteMapping("/posts/{id}")
    public ApiResponse<Void> delete(@PathVariable Long clazzId, @PathVariable Long id) {
        community.teacherDelete(UserContext.userId(), clazzId, id);
        return ApiResponse.ok();
    }
}
