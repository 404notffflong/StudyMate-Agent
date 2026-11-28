package com.studymate.api;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.studymate.domain.CustomModel;
import com.studymate.domain.UserSetting;
import com.studymate.mapper.CustomModelMapper;
import com.studymate.mapper.UserSettingMapper;
import com.studymate.service.AgentClient;
import com.studymate.service.ModelConfigurationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.studymate.api.ApiDtos.*;

@RestController
@RequestMapping("/api/app")
public class SettingsController {
    public static final String KEY_MASK = "••••••••";
    private static final Set<String> PROVIDERS = Set.of(
            "deepseek", "openai", "anthropic", "gemini", "qwen", "zhipu", "moonshot", "wenxin", "custom");

    private final UserSettingMapper settings;
    private final CustomModelMapper models;
    private final AgentClient agent;
    private final ModelConfigurationService modelConfigurations;

    public SettingsController(UserSettingMapper settings, CustomModelMapper models, AgentClient agent,
                              ModelConfigurationService modelConfigurations) {
        this.settings = settings;
        this.models = models;
        this.agent = agent;
        this.modelConfigurations = modelConfigurations;
    }

    @GetMapping("/settings")
    public SettingsView getSettings(Authentication authentication) {
        long uid = uid(authentication);
        UserSetting setting = settings.selectById(uid);
        String theme = setting == null ? "system" : setting.getTheme();
        Long modelId = setting == null ? null : setting.getModelId();
        return new SettingsView(theme, modelId, defaultModel(modelId));
    }

    @PutMapping("/settings")
    public SettingsView updateSettings(Authentication authentication, @RequestBody SettingsRequest request) {
        long uid = uid(authentication);
        UserSetting setting = settings.selectById(uid);
        Long modelId = setting == null ? null : setting.getModelId();
        if (request.modelId() != null) {
            modelId = request.modelId() == 0 ? null : request.modelId();
            if (modelId != null) {
                CustomModel selected = ownedModel(uid, modelId);
                if (selected.getApiKey() == null || selected.getApiKey().isBlank()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "这个模型尚未配置有效 API key，不能设为当前模型。");
                }
            } else if (setting != null && setting.getModelId() != null && !defaultModel(null).configured()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "现有 DeepSeek 配置不可用，请先新增并选择你自己的模型配置。");
            }
        }
        if (setting == null) {
            setting = new UserSetting();
            setting.setUserId(uid);
            setting.setTheme(request.theme() == null ? "system" : request.theme());
            setting.setModelId(modelId);
            setting.setUpdatedAt(LocalDateTime.now());
            settings.insert(setting);
        } else {
            setting.setTheme(request.theme() == null ? setting.getTheme() : request.theme());
            setting.setModelId(modelId);
            setting.setUpdatedAt(LocalDateTime.now());
            settings.updateById(setting);
        }
        return getSettings(authentication);
    }

    @GetMapping("/models")
    public List<ModelView> models(Authentication authentication) {
        Long selected = selectedModelId(uid(authentication));
        return models.selectList(Wrappers.<CustomModel>lambdaQuery()
                        .eq(CustomModel::getUserId, uid(authentication)).orderByAsc(CustomModel::getId))
                .stream().map(model -> view(model, selected)).toList();
    }

    @PostMapping("/models")
    public ModelView addModel(Authentication authentication, @Valid @RequestBody ModelRequest request) {
        if (request.apiKey() == null || request.apiKey().isBlank() || KEY_MASK.equals(request.apiKey())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "新增模型需要填写你自己的 API key。");
        }
        long uid = uid(authentication);
        CustomModel model = new CustomModel();
        model.setUserId(uid);
        model.setCreatedAt(LocalDateTime.now());
        model.setUpdatedAt(LocalDateTime.now());
        apply(model, request, request.apiKey().trim());
        models.insert(model);
        return view(model, selectedModelId(uid));
    }

    @PutMapping("/models/{id}")
    public ModelView updateModel(Authentication authentication, @PathVariable long id,
                                 @Valid @RequestBody ModelRequest request) {
        long uid = uid(authentication);
        CustomModel model = ownedModel(uid, id);
        String key = request.apiKey() == null || request.apiKey().isBlank() || KEY_MASK.equals(request.apiKey())
                ? model.getApiKey() : request.apiKey().trim();
        apply(model, request, key);
        model.setUpdatedAt(LocalDateTime.now());
        models.updateById(model);
        return view(model, selectedModelId(uid));
    }

    @PostMapping("/models/default/test")
    public ModelTestView testDefaultModel() {
        return runModelTest(null);
    }

    @PostMapping("/models/{id}/test")
    public ModelTestView testModel(Authentication authentication, @PathVariable long id) {
        CustomModel model = ownedModel(uid(authentication), id);
        return runModelTest(modelConfigurations.forModel(model));
    }

    @DeleteMapping("/models/{id}")
    public Map<String, String> deleteModel(Authentication authentication, @PathVariable long id) {
        long uid = uid(authentication);
        ownedModel(uid, id);
        models.deleteById(id);
        UserSetting setting = settings.selectById(uid);
        if (setting != null && Long.valueOf(id).equals(setting.getModelId())) {
            CustomModel next = models.selectOne(Wrappers.<CustomModel>lambdaQuery()
                    .eq(CustomModel::getUserId, uid).orderByAsc(CustomModel::getId).last("LIMIT 1"));
            setting.setModelId(next == null ? null : next.getId());
            setting.setUpdatedAt(LocalDateTime.now());
            settings.updateById(setting);
        }
        return Map.of("message", "模型配置已删除，其他模型和已有对话未改变");
    }

    private ModelTestView runModelTest(Map<String, Object> config) {
        try {
            Map<String, Object> result = agent.testModel(config);
            return new ModelTestView(true, "连接成功：" + result.getOrDefault("provider", "模型") + " · "
                    + result.getOrDefault("model", "已响应"));
        } catch (ResponseStatusException ex) {
            return new ModelTestView(false, ex.getReason() == null ? "连接失败，请检查配置。" : ex.getReason());
        } catch (Exception ex) {
            return new ModelTestView(false, "连接失败，请检查 API 地址、模型 ID 和网络后重试。");
        }
    }

    private ModelView defaultModel(Long selected) {
        boolean configured = false;
        // 此 model 字段仅用于界面展示完整产品名；真实调用仍由 Agent 侧的 DEEPSEEK_MODEL 决定，二者不能混用。
        String model = System.getenv().getOrDefault("DEEPSEEK_MODEL_NAME", "DeepSeek-V4.1-Flash");
        String baseUrl = "";
        try {
            Map<String, Object> health = agent.health();
            configured = Boolean.TRUE.equals(health.get("modelEnabled"));
            baseUrl = String.valueOf(health.getOrDefault("baseUrl", ""));
            Object display = health.get("modelName");
            if (display instanceof String value && !value.isBlank()) model = value;
        } catch (Exception ignored) {
            // The card explicitly reports an unconfigured/unavailable state instead of claiming a built-in model.
        }
        return new ModelView(null, "DeepSeek", "deepseek", baseUrl, model, "openai-compatible",
                configured ? KEY_MASK : "", configured, selected == null && configured,
                configured ? "已配置" : "未配置", null);
    }

    private void apply(CustomModel model, ModelRequest request, String apiKey) {
        String provider = request.provider() == null || request.provider().isBlank() ? "custom" : request.provider();
        if (!PROVIDERS.contains(provider)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持这个提供商预设，请使用自定义兼容配置。");
        }
        validateBaseUrl(request.baseUrl());
        model.setName(request.name().trim());
        model.setProvider(provider);
        model.setBaseUrl(request.baseUrl().trim().replaceAll("/+$", ""));
        model.setModel(request.model().trim());
        model.setProtocol(protocolFor(provider, request.protocol()));
        model.setApiKey(apiKey);
    }

    private String protocolFor(String provider, String requested) {
        String protocol = requested == null || requested.isBlank()
                ? ("anthropic".equals(provider) ? "anthropic" : "openai-compatible")
                : requested.trim();
        if (!Set.of("openai-compatible", "anthropic").contains(protocol)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "API 协议仅支持 OpenAI 兼容或 Anthropic Messages。");
        }
        if ("anthropic".equals(provider) && !"anthropic".equals(protocol)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Claude 预设必须使用 Anthropic Messages 协议，不能当作 OpenAI 兼容接口。");
        }
        return protocol;
    }

    private void validateBaseUrl(String value) {
        try {
            URI uri = URI.create(value.trim());
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null) throw new IllegalArgumentException();
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "API 地址必须是有效的 HTTP 或 HTTPS 地址。");
        }
    }

    private CustomModel ownedModel(long uid, long id) {
        CustomModel model = models.selectById(id);
        if (model == null || !model.getUserId().equals(uid)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "模型配置不存在或不属于当前账号");
        }
        return model;
    }

    private ModelView view(CustomModel model, Long selected) {
        boolean configured = model.getApiKey() != null && !model.getApiKey().isBlank();
        return new ModelView(model.getId(), model.getName(),
                model.getProvider() == null || model.getProvider().isBlank() ? "custom" : model.getProvider(),
                model.getBaseUrl(), model.getModel(), protocolFor(model.getProvider(), model.getProtocol()),
                configured ? KEY_MASK : "", configured,
                model.getId().equals(selected), configured ? "已配置" : "未配置", model.getUpdatedAt());
    }

    private Long selectedModelId(long uid) {
        UserSetting setting = settings.selectById(uid);
        return setting == null ? null : setting.getModelId();
    }

    private long uid(Authentication authentication) {
        return (Long) authentication.getPrincipal();
    }
}
