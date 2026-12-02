package com.studyplan.config;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/** application.yml 中 app.* 的配置项；敏感值（JWT 密钥、数据库密码）只从环境变量注入。 */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Jwt jwt = new Jwt();
    private Login login = new Login();
    private Sms sms = new Sms();
    private Mail mail = new Mail();
    private Upload upload = new Upload();
    private Ocr ocr = new Ocr();
    private Ai ai = new Ai();
    private Cors cors = new Cors();
    private Analysis analysis = new Analysis();
    private Plan plan = new Plan();
    private Paper paper = new Paper();
    private Bootstrap bootstrap = new Bootstrap();

    /**
     * 首个账号（不导入演示数据的部署用）：库里一个用户都没有时，启动时按这里创建一个账号；已有任何用户则什么也不做。
     * 只来自环境变量 BOOTSTRAP_PHONE / BOOTSTRAP_PASSWORD / BOOTSTRAP_ROLE / BOOTSTRAP_NICKNAME，用完可从 .env 删掉。
     */
    @Data
    public static class Bootstrap {
        private String phone;
        private String password;
        /** TEACHER（默认）/ STUDENT / PARENT；本系统没有管理员角色，第一个账号一般是老师 */
        private String role = "TEACHER";
        private String nickname;
    }

    @Data
    public static class Paper {
        /** 知识点覆盖率下限（UC-T-06 业务规则：≥ 80%，可配置） */
        private double minKpCoverage = 0.8;
        /** 抽题超时：超过即返回已抽到的部分（UC-T-06 E4：> 3s） */
        private Duration generateTimeout = Duration.ofSeconds(3);
        /** 作业卷总分 */
        private int totalScore = 100;
    }

    @Data
    public static class Analysis {
        /** 弱项阈值：某知识点累计答错次数达到该值即视为弱项（UC-S-08 业务规则，默认 3） */
        private int weakThreshold = 3;
        /** 时间衰减半衰期：一次错误过了这么多天，权重减半 */
        private int halfLifeDays = 14;
        /** 每周一 08:00 为所有学生生成上周学情周报（UC-P-04） */
        private boolean weeklyJobEnabled = true;
        /** 班级学情结果缓存秒数（UC-T-04 业务规则：统计结果缓存 ≤ 5 分钟）；0 = 不缓存（测试环境） */
        private int classCacheSeconds = 300;
    }

    @Data
    public static class Plan {
        /** 一个方案最多排入的弱项知识点数，其余顺延到下周（UC-S-09 E2） */
        private int maxWeakPoints = 7;
        /** 估算用：每道题平均用时（分钟），每日题量 = 每日时长 / 该值 */
        private int minutesPerQuestion = 3;
        /** 每个练习任务的推荐题量 */
        private int questionsPerTask = 5;
        /** 每日任务数上限 */
        private int maxTasksPerDay = 4;
    }

    @Data
    public static class Jwt {
        /** HS256 密钥，至少 32 字节，来自环境变量 JWT_SECRET */
        private String secret;
        private Duration ttl = Duration.ofHours(2);
    }

    @Data
    public static class Login {
        /** 连续失败多少次锁定（UC-C-02 E3） */
        private int maxFails = 5;
        private Duration lockDuration = Duration.ofMinutes(15);
    }

    @Data
    public static class Sms {
        /** 开发环境把验证码放进接口响应（代替真实短信，UC-C-01 E7）；生产必须为 false */
        private boolean exposeCode = false;
        private Duration ttl = Duration.ofMinutes(5);
        private Duration resendInterval = Duration.ofSeconds(60);
        private int maxFails = 5;
    }

    @Data
    public static class Mail {
        /** mock：只打日志；smtp：走下面的服务器真实发信 */
        private String provider = "mock";
        /** 开发环境把验证码放进接口响应；生产必须为 false */
        private boolean exposeCode = false;
        private Duration ttl = Duration.ofMinutes(5);
        private Duration resendInterval = Duration.ofSeconds(60);
        private int maxFails = 5;
        private String from = "";
        private String host = "";
        private int port = 465;
        private String username = "";
        private String password = "";
    }

    @Data
    public static class Upload {
        private String dir = "./uploads";
        private int maxFiles = 9;
        private long maxFileBytes = 10L * 1024 * 1024;
    }

    @Data
    public static class Ocr {
        /** 超过该时长视为 OCR 不可用，降级为手动录入并进入重试队列（UC-S-05 E2） */
        private Duration timeout = Duration.ofSeconds(10);
        private int maxRetries = 3;
        private Duration retryDelay = Duration.ofMinutes(1);
        private boolean retryJobEnabled = true;
    }

    @Data
    public static class Ai {
        /** mock 或 compatible；密钥只从环境变量注入。 */
        private String provider = "mock";
        private String endpoint;
        private String apiKey;
        private String model;
        private String visionModel;
        private int dailyCallLimit = 500;
        /** 大模型超过该时长未返回视为超时，提示稍后再试（UC-S-13 E2） */
        private Duration timeout = Duration.ofSeconds(8);
        /** 整卷识别要读一整页图，比文字问答慢：单独给一个更长的超时 */
        private Duration scanTimeout = Duration.ofSeconds(60);
        /** 单次最多生成多少 token：整卷识别一次要返回多道题，太小会被截断 */
        private int maxTokens = 4096;
        /** 是否让模型联网搜索（百炼 enable_search）；解题时能补外部资料 */
        private boolean enableSearch = false;
        /** 搜索策略：turbo/max 单轮快搜，agent/agent_max 多轮边搜边想（更像豆包） */
        private String searchStrategy = "turbo";
        /** 讲解类调用是否开思考模式：默认开（deepseek-flash 等支持） */
        private String thinking = "enabled";
        /** 识别类调用关思考：转写与切题不需要推理，开了白烧 token */
        private String scanThinking = "disabled";
        /** 每个学生 1 分钟内最多提问次数，超过限流（E4） */
        private int questionsPerMinute = 10;
    }

    @Data
    public static class Cors {
        private List<String> allowedOrigins = List.of("http://localhost:5173");
    }
}
