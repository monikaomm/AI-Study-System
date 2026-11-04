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
 * UC-C-06 学生端班级社区。
 * <p>学生只能进自己所在班级的社区，只能删除自己发的帖子。
 */
@Tag(name = "学生端 · 班级社区", description = "UC-C-06 社区：发帖 / 看帖 / 删自己的帖子")
@RestController
@RequestMapping("/api/student/community")
@RequireRole(Role.STUDENT)
public class StudentCommunityController {

    private final CommunityService community;

    public StudentCommunityController(CommunityService community) {
        this.community = community;
    }

    @Operation(summary = "我的班级社区", description = "返回班级名、班主任、帖子数；没有加入班级时 404 NOT_IN_CLASS")
    @GetMapping
    public ApiResponse<Community> info(@RequestParam(required = false) Long clazzId) {
        return ApiResponse.ok(community.studentCommunity(UserContext.userId(), clazzId));
    }

    @Operation(summary = "帖子列表", description = "按时间倒序；被管理员拦截的帖子学生端不显示")
    @GetMapping("/posts")
    public ApiResponse<PageResult<Post>> posts(@RequestParam(defaultValue = "1") long page,
                                               @RequestParam(defaultValue = "20") long size,
                                               @RequestParam(required = false) Long clazzId) {
        return ApiResponse.ok(community.studentPosts(UserContext.userId(), clazzId, page, size));
    }

    @Operation(summary = "发帖", description = "不超过 500 字；含敏感内容 400 SENSITIVE_CONTENT；每分钟超过 10 条 429 TOO_FREQUENT")
    @PostMapping("/posts")
    public ApiResponse<Post> post(@Valid @RequestBody PostRequest req, @RequestParam(required = false) Long clazzId) {
        return ApiResponse.ok(community.studentPost(UserContext.userId(), clazzId, req.content()));
    }

    @Operation(summary = "删除自己的帖子", description = "删别人的 403")
    @DeleteMapping("/posts/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id, @RequestParam(required = false) Long clazzId) {
        community.studentDelete(UserContext.userId(), clazzId, id);
        return ApiResponse.ok();
    }
}
