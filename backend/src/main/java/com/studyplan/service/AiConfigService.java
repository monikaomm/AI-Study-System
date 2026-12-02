package com.studyplan.service;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.studyplan.common.BizException;
import com.studyplan.entity.AiConfig;
import com.studyplan.mapper.AiConfigMapper;

import lombok.Data;

/**
 * 老师自带 AI Key 的读写。默认不配就用全局的（.env 里的 AI_*），
 * 配了之后只影响这位老师自己的调用（整卷识别用他的视觉模型与额度）。
 */
@Service
public class AiConfigService {

    /** 各家的默认端点与模型，前端只让老师选 provider + 填 key */
    public static final Map<String, String[]> PROVIDERS = Map.of(
            "deepseek", new String[] {"https://api.deepseek.com/chat/completions", "deepseek-flash", "deepseek-flash"},
            "dashscope", new String[] {"https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
                    "qwen3.7-flash", "qwen3.7-plus"},
            "custom", new String[] {"", "", ""});

    private final AiConfigMapper mapper;
    private final SecretCipher cipher;

    public AiConfigService(AiConfigMapper mapper, SecretCipher cipher) {
        this.mapper = mapper;
        this.cipher = cipher;
    }

    /** 给前端看的：密钥只返回掩码，不返回明文 */
    public record View(String provider, String endpoint, String model, String visionModel,
                       String apiKeyMask, boolean configured) {
    }

    /** 内部使用：调用 AI 时要知道真实端点与密钥 */
    @Data
    public static class Target {
        private String endpoint;
        private String apiKey;
        private String model;
        private String visionModel;
    }

    public View view(Long userId) {
        AiConfig cfg = find(userId);
        if (cfg == null) {
            return new View(null, null, null, null, null, false);
        }
        String key = cipher.decrypt(cfg.getApiKeyEnc());
        String mask = key == null ? null
                : key.length() <= 8 ? "****" : key.substring(0, 4) + "****" + key.substring(key.length() - 4);
        return new View(cfg.getProvider(), cfg.getEndpoint(), cfg.getModel(), cfg.getVisionModel(), mask, key != null);
    }

    /** 没有配置或密钥解不开时返回 null，调用方回退到全局配置 */
    public Target target(Long userId) {
        if (userId == null) {
            return null;
        }
        AiConfig cfg = find(userId);
        if (cfg == null) {
            return null;
        }
        String key = cipher.decrypt(cfg.getApiKeyEnc());
        if (key == null || key.isBlank()) {
            return null;
        }
        Target t = new Target();
        t.setEndpoint(cfg.getEndpoint());
        t.setApiKey(key);
        t.setModel(cfg.getModel());
        t.setVisionModel(cfg.getVisionModel());
        return t;
    }

    @Transactional
    public View save(Long userId, String provider, String endpoint, String apiKey, String model, String visionModel) {
        String p = provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
        if (!PROVIDERS.containsKey(p)) {
            throw BizException.badRequest("不支持的提供方，只能选 deepseek / dashscope / custom");
        }
        String ep = blankToNull(endpoint);
        if (ep == null) {
            ep = PROVIDERS.get(p)[0];
        }
        if (ep == null || ep.isBlank()) {
            throw BizException.badRequest("自定义提供方需要填接口地址");
        }
        if (!ep.startsWith("https://")) {
            throw BizException.badRequest("接口地址必须是 https");
        }
        String mdl = orDefault(model, PROVIDERS.get(p)[1]);
        String vm = orDefault(visionModel, PROVIDERS.get(p)[2]);

        AiConfig cfg = find(userId);
        boolean isNew = cfg == null;
        if (isNew) {
            cfg = new AiConfig();
            cfg.setUserId(userId);
        }
        cfg.setProvider(p);
        cfg.setEndpoint(ep);
        cfg.setModel(mdl);
        cfg.setVisionModel(vm);
        // 只有真填了新 key 才覆盖；留空表示沿用原来的
        if (apiKey != null && !apiKey.isBlank()) {
            cfg.setApiKeyEnc(cipher.encrypt(apiKey.trim()));
        } else if (isNew) {
            throw BizException.badRequest("请填写 API Key");
        }
        if (isNew) {
            cfg.setCreateTime(LocalDateTime.now());
            mapper.insert(cfg);
        } else {
            mapper.updateById(cfg);
        }
        return view(userId);
    }

    @Transactional
    public void delete(Long userId) {
        AiConfig cfg = find(userId);
        if (cfg != null) {
            mapper.deleteById(cfg.getId());
        }
    }

    private AiConfig find(Long userId) {
        return mapper.selectOne(new LambdaQueryWrapper<AiConfig>().eq(AiConfig::getUserId, userId));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
