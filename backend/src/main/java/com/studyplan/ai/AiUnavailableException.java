package com.studyplan.ai;

/** 大模型服务不可用（超时、出错），调用方提示"稍后再试"并允许重发（UC-S-13 E2） */
public class AiUnavailableException extends RuntimeException {

    public AiUnavailableException(String message) {
        super(message);
    }
}
