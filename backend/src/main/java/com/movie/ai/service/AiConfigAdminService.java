package com.movie.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.movie.ai.entity.AiProviderConfig;
import com.movie.ai.mapper.AiProviderConfigMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模型服务商配置的后台管理逻辑。
 * Controller 只负责 HTTP 语义，校验与持久化都在这里。
 */
@Service
@RequiredArgsConstructor
public class AiConfigAdminService {

    private final AiProviderConfigMapper configMapper;
    private final AiConnectivityService connectivityService;
    private final AiProviderPool providerPool;

    public List<Map<String, Object>> list() {
        List<AiProviderConfig> configs = configMapper.selectList(
                Wrappers.<AiProviderConfig>lambdaQuery().orderByAsc(AiProviderConfig::getPriority)
                        .orderByAsc(AiProviderConfig::getId));
        return configs.stream().map(this::toView).toList();
    }

    public Map<String, Object> detail(Integer id) {
        AiProviderConfig config = configMapper.selectById(id);
        return config == null ? null : toView(config);
    }

    public Map<String, Object> create(AiProviderConfig body) {
        String invalid = validate(body, true);
        if (invalid != null) {
            throw new IllegalArgumentException(invalid);
        }
        body.setId(null);
        body.setCreateTime(LocalDateTime.now());
        body.setUpdateTime(LocalDateTime.now());
        if (body.getEnabled() == null) {
            body.setEnabled(1);
        }
        if (body.getIsDefault() == null) {
            body.setIsDefault(0);
        }
        if (body.getPriority() == null) {
            body.setPriority(Integer.valueOf(1).equals(body.getIsDefault()) ? 10 : 100);
        }
        if (body.getSupportsTools() == null) {
            body.setSupportsTools(1);
        }
        if (body.getTemperature() == null) {
            body.setTemperature(new BigDecimal("0.70"));
        }
        if (body.getMaxTokens() == null) {
            body.setMaxTokens(1024);
        }
        if (body.getTimeoutMs() == null) {
            body.setTimeoutMs(30000);
        }
        configMapper.insert(body);
        if (Integer.valueOf(1).equals(body.getIsDefault())) {
            clearOtherDefault(body.getId());
        }
        return toView(body);
    }

    public Map<String, Object> update(Integer id, AiProviderConfig body) {
        AiProviderConfig exists = configMapper.selectById(id);
        if (exists == null) {
            return null;
        }
        // 前端提交时密钥通常留空表示不修改；列表给的是打码值，原样回传时同样视为不修改
        String incoming = body.getApiKey();
        if (incoming == null || incoming.isBlank() || incoming.contains("****")) {
            body.setApiKey(exists.getApiKey());
        }
        String invalid = validate(body, false);
        if (invalid != null) {
            throw new IllegalArgumentException(invalid);
        }
        if (body.getPriority() == null) {
            body.setPriority(exists.getPriority());
        }
        if (body.getSupportsTools() == null) {
            body.setSupportsTools(exists.getSupportsTools());
        }
        if (body.getEnabled() == null) {
            body.setEnabled(exists.getEnabled());
        }
        body.setId(id);
        body.setUpdateTime(LocalDateTime.now());
        configMapper.updateById(body);
        if (Integer.valueOf(1).equals(body.getIsDefault())) {
            clearOtherDefault(id);
        }
        return toView(configMapper.selectById(id));
    }

    public void delete(Integer id) {
        configMapper.deleteById(id);
    }

    public Map<String, Object> test(Integer id) {
        AiProviderConfig config = configMapper.selectById(id);
        if (config == null) {
            return null;
        }
        Map<String, Object> result = connectivityService.test(config);
        if (Boolean.TRUE.equals(result.get("ok"))) {
            providerPool.success(config);
        } else {
            providerPool.failure(config, new IllegalStateException(String.valueOf(result.get("message"))));
        }
        return result;
    }

    private void clearOtherDefault(Integer keepId) {
        AiProviderConfig reset = new AiProviderConfig();
        reset.setIsDefault(0);
        configMapper.update(reset, Wrappers.<AiProviderConfig>lambdaUpdate()
                .ne(AiProviderConfig::getId, keepId)
                .eq(AiProviderConfig::getIsDefault, 1));
    }

    private String validate(AiProviderConfig body, boolean requireKey) {
        if (body.getName() == null || body.getName().isBlank()) {
            return "配置名称不能为空";
        }
        if (body.getBaseUrl() == null || body.getBaseUrl().isBlank()) {
            return "接口地址不能为空";
        }
        if (!body.getBaseUrl().startsWith("http")) {
            return "接口地址需以 http:// 或 https:// 开头";
        }
        if (body.getChatModel() == null || body.getChatModel().isBlank()) {
            return "对话模型不能为空";
        }
        if (requireKey && (body.getApiKey() == null || body.getApiKey().isBlank())) {
            return "密钥不能为空";
        }
        if (body.getApiKey() != null && body.getApiKey().contains("****")) {
            return "密钥不能是打码值，请填写完整密钥";
        }
        if (body.getPriority() != null && (body.getPriority() < 1 || body.getPriority() > 999)) {
            return "优先级需在 1～999 之间，数值越小越优先";
        }
        if (body.getSupportsTools() != null && body.getSupportsTools() != 0 && body.getSupportsTools() != 1) {
            return "工具调用标记只能是 0 或 1";
        }
        return null;
    }

    private Map<String, Object> toView(AiProviderConfig config) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", config.getId());
        view.put("name", config.getName());
        view.put("baseUrl", config.getBaseUrl());
        view.put("apiKey", mask(config.getApiKey()));
        view.put("chatModel", config.getChatModel());
        view.put("embedModel", config.getEmbedModel());
        view.put("temperature", config.getTemperature());
        view.put("maxTokens", config.getMaxTokens());
        view.put("timeoutMs", config.getTimeoutMs());
        view.put("enabled", config.getEnabled());
        view.put("isDefault", config.getIsDefault());
        view.put("priority", config.getPriority() == null ? 100 : config.getPriority());
        view.put("supportsTools", config.getSupportsTools() == null ? 1 : config.getSupportsTools());
        view.put("remark", config.getRemark());
        view.put("createTime", config.getCreateTime());
        view.put("updateTime", config.getUpdateTime());
        return view;
    }

    private String mask(String key) {
        if (key == null || key.length() <= 8) {
            return key == null ? null : "****";
        }
        return key.substring(0, 4) + "****" + key.substring(key.length() - 4);
    }
}
