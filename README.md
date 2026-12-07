# LoveBrain v1.5

**想好下一句，再发出去。**

Android 悬浮 AI 聊天助手 + 本地关系记忆库。在聊天界面旁结合人物档案与真实上下文生成多风格回复与开场灵感，每条建议都由你挑选、复制并亲自发送。

**[Releases](https://github.com/bystery/LoveBrain/releases/latest)** · [反馈问题](https://github.com/bystery/LoveBrain/issues)

---

## 核心能力：多候选建议与本地关系记忆

![LoveBrain 建议生成流程](images/lovebrain-pipeline.svg)

- **悬浮窗四屏闭环**：初始引导、消息队列、结果候选与偏好设置一应俱全。单次请求覆盖多风格与推进策略（最高 **15 条**候选），每批展示 3 条并在本地零额外请求换批。
- **有事分享，主动开场**：输入想聊的片段，原位切换类型、风格与目的标签，一次给出 8 条不同切入角度的开场消息与延伸路径。
- **结构化关系记忆库**：按人物自动归档互动记录，增量抽取客观事实、共同记忆与短期近况，并结合五维关系雷达持续沉淀对方画像，支持便携 ZIP 导出与恢复。
- **五套全局主题**：玫瑰收藏、香槟奶油、雾紫珍珠、海盐蓝、鼠尾草绿在主应用与悬浮窗同步呈现。

![LoveBrain 机制对比摘要](images/research-highlights.svg)

将结构化长期事实、未确认事项约束与输出契约守卫拆分到生成链路各环节，在长程记忆保持、跨域事实准确率及多候选盲评中显著降低遗忘与编造风险。

## 1 分钟快速上手

1. **安装 APK**：从 [Releases](https://github.com/bystery/LoveBrain/releases/latest) 下载最新版本并安装到 Android 8.0+ 设备。
2. **配置模型（BYOK）**：填入你自己的 OpenAI 兼容接口地址、模型名与 API Key，并按引导授予悬浮窗权限。
3. **开始生成（可选无障碍捕获）**：打开悬浮球输入或粘贴对话即可生成建议；如需长按快捷读取聊天记录，可按需开启无障碍服务并仅勾选白名单应用。

## 本地优先与数据主权

无需注册账号，人物档案、聊天归档与关联媒体均保存在应用私有 Room 数据库中，API Key 通过 Android `EncryptedSharedPreferences` 加密保存。对话上下文仅在你主动触发生成时发往你配置的服务商，发送内容与无障碍白名单完全由你决定。

## 从源码构建

需要 **JDK 17** 与 **Android SDK 35**（minSdk 26），在仓库根目录执行：

```bash
./gradlew assembleDebug
```

Windows 下运行 `./gradlew.bat assembleDebug`，生成安装包位于 `app/build/outputs/apk/debug/`。

---

License: [AGPL-3.0](LICENSE)
