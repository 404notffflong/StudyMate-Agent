package com.studymate.service;

import com.studymate.domain.CustomModel;
import com.studymate.domain.UserSetting;
import com.studymate.mapper.CustomModelMapper;
import com.studymate.mapper.UserSettingMapper;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class ModelConfigurationService {
    private final UserSettingMapper settings;
    private final CustomModelMapper models;

    public ModelConfigurationService(UserSettingMapper settings, CustomModelMapper models) {
        this.settings = settings;
        this.models = models;
    }

    /** null means the server's existing DeepSeek configuration; no key is copied into the database. */
    public Map<String, Object> forUser(Long userId) {
        UserSetting setting = settings.selectById(userId);
        if (setting == null || setting.getModelId() == null) return null;
        CustomModel model = models.selectById(setting.getModelId());
        if (model == null || !model.getUserId().equals(userId)) return null;
        return forModel(model);
    }

    public Map<String, Object> forModel(CustomModel model) {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("provider", model.getProvider() == null || model.getProvider().isBlank() ? "custom" : model.getProvider());
        config.put("name", model.getName());
        config.put("base_url", model.getBaseUrl());
        config.put("model", model.getModel());
        String protocol = model.getProtocol();
        if (protocol == null || protocol.isBlank()) {
            protocol = "anthropic".equals(model.getProvider()) ? "anthropic" : "openai-compatible";
        }
        config.put("protocol", protocol);
        config.put("api_key", model.getApiKey());
        return config;
    }
}
