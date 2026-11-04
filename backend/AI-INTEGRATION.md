# 真实 AI 与 OCR

本项目支持 Chat Completions 兼容协议，文本模型用于答疑/分类，视觉模型用于转写题目图片。
适配格式参考供应商原始文档：[文本接口](https://www.alibabacloud.com/help/en/model-studio/qwen-api-via-openai-chat-completions)、[图像输入](https://help.aliyun.com/en/model-studio/vision)。

本地联调可以为启动后端的进程设置以下变量，答疑和拍照识题共用一个 DeepSeek 账号。密钥通过本地环境变量提供，避免写入仓库。

```dotenv
AI_PROVIDER=compatible
AI_ENDPOINT=https://api.deepseek.com/chat/completions
AI_API_KEY=填入本地新密钥
AI_MODEL=deepseek-flash
AI_VISION_MODEL=deepseek-flash
AI_DAILY_CALL_LIMIT=500
```

重启后，管理员概览会显示实际答疑实现，`/api/admin/ai-health` 返回成功/失败/并发量和当天调用次数。
未配置时 `AI_PROVIDER=mock`，仍能运行演示和自动化测试。选择 compatible 却缺少密钥/模型配置时启动失败，避免误以为已经接通。

请求含连接超时、调用超时和输出长度限制；文本与OCR线程池均使用有界队列；超载时答疑返回 AI_BUSY，OCR进入已有重试队列。
每日调用额度按单个后端进程统计，重启会重置；多实例部署应先把额度和任务租约迁移到共享存储。
图片以 Base64 发送给配置的供应商，选择服务前确认服务商的数据处理条款。不会自动上传历史图片。
知识点分类只接受本地知识点目录中的ID，分类失败则退回规则推荐/手动核对。

本地协议测试使用临时HTTP服务，不访问外部账号、不计费。真实识别准确率、模型输出质量和供应商权限仍需配置真实账号后验收。
短信仍使用 MockSmsSender；真实短信必须明确供应商、签名、模板ID及凭据，不能用AI密钥替代。
