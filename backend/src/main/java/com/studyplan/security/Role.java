package com.studyplan.security;

public enum Role {
    STUDENT("/student"),
    TEACHER("/teacher"),
    PARENT("/parent"),
    ADMIN("/admin");

    /** 登录后前端跳转的首页路由（UC-C-02 主流程第 4 步） */
    private final String homePath;

    Role(String homePath) {
        this.homePath = homePath;
    }

    public String homePath() {
        return homePath;
    }

    /** 接口路径前缀与角色强绑定：/api/student/** 仅学生可调，依此类推（UC-C-02 业务规则） */
    public static Role requiredForPath(String path) {
        if (path.startsWith("/api/student/")) return STUDENT;
        if (path.startsWith("/api/teacher/")) return TEACHER;
        if (path.startsWith("/api/parent/")) return PARENT;
        if (path.startsWith("/api/admin/")) return ADMIN;
        return null;
    }
}
