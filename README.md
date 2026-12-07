<div align="center">

# LoveBrain

**想好下一句，再发出去。**

Android 悬浮窗 AI 聊天助手，内置本地关系记忆库，认真对待每一次聊天。

<p>
  <a href="https://github.com/bystery/LoveBrain/releases/latest">
    <img src="https://img.shields.io/github/v/release/bystery/LoveBrain?label=下载最新版%20APK&style=for-the-badge&color=4e7454" alt="下载最新版 APK" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0+" />
  <a href="LICENSE">
    <img src="https://img.shields.io/github/license/bystery/LoveBrain?style=for-the-badge&color=8ea88f" alt="AGPL-3.0" />
  </a>
</p>

<br />

<img src="images/01_home.jpg" width="23%" alt="首页与花费统计" />&nbsp;&nbsp;
<img src="images/02_knowledge_list.jpg" width="23%" alt="我的人物志" />&nbsp;&nbsp;
<img src="images/03_knowledge_detail.jpg" width="23%" alt="人物详情与相处指南" />&nbsp;&nbsp;
<img src="images/04_profile.jpg" width="23%" alt="我的个人资料" />

<br />
<sub>首页与 API 累计花费 · 我的人物志 · 人物详情与相处指南 · 我的个人资料（界面人物为演示示例）</sub>

</div>

---

## 为什么做这个 App？

聊天卡壳的时候，最难受的不是没话说，而是不知道怎么接才显得自然。把聊天记录一遍遍截图发给网页 AI，切来切去既打断节奏，AI 也根本不记得你们上周聊过什么、对方最近在忙什么、有哪些在意的小事。

所以我做了 **LoveBrain**：它安静地浮在你的聊天界面旁边，结合你和 TA 的人物档案与真实上下文，一次给你多种不同语气的回复思路和开场灵感——同时把你真正发出去的互动沉淀下来，越聊越懂你们的相处节奏。

---

## 它能帮你做什么

* **浮在聊天窗旁，一次给足 15 种不同维度的表达**
  不用切出微信或其他聊天软件。单次生成的 15 条候选特意按**不同方向、语气、风格、维度和长短**展开——从综合推荐、推拉/逗趣/走心/高冷等不同语气，到礼貌接话、顺手分享、自然邀约与适度留白，短句长句全都有，方便你直接挑到最贴合当下气氛的一句。
* **「有事分享」，把日常变成自然开场**
  想找 TA 聊又不想干巴巴发一句“在干嘛”？随手填一件刚发生的小事或挑几个标签，一次给出 8 条不同角度的开场白，每条还附带 3 个可以继续接下去的话题方向。
* **越聊越懂 TA 的「我的人物志」**
  按人物独立建档，自动整理基础信息、生活切片、共同记忆和短期近况，沉淀出人格观察、相处指南和五维关系雷达。见面、通话、语音、礼物这些聊天窗之外的故事，也能随时补充进去。
* **懂 TA，也懂你**
  支持建立「我的资料」（性格、经历、偏好与边界），让生成的建议贴合你原本的说话习惯，而不是千篇一律的油腻话术。
* **五套主题、花费统计与一键备份**
  内置玫瑰收藏、香槟奶油、雾紫珍珠、海盐蓝、鼠尾草绿五套全局主题；首页直接查看本周互动回顾与累计 API 花费；人物档案、照片与补充录音支持一键 ZIP 导出与恢复。

---

## 悬浮窗实战演示

<div align="center">
  <img src="images/demo.gif" width="280" alt="LoveBrain 悬浮窗演示" />
  <br />
  <sub>早期版本交互演示，v1.5 主界面与悬浮窗已全面重绘</sub>
</div>

---

## 本地数据是怎么回流的？

<div align="center">
  <img src="images/lovebrain-pipeline.svg" width="100%" alt="LoveBrain 本地回流闭环架构图" />
</div>

核心逻辑很简单：**未选中的候选只停留在草稿区，只有你点「下一轮」确认采纳的真实互动，才会进入人物对话流水。** 后台通过两条独立游标按轮次增量沉淀事实与稳定画像，更新后再静默刷新下一次的话题与建议缓存，直接反哺下一轮聊天。

---

## 1 分钟上手

1. **下载安装**：前往 [Releases 页面](https://github.com/bystery/LoveBrain/releases/latest) 下载最新的 APK 安装包（支持 Android 8.0 及以上）。
2. **配置模型**：需要自备 API Key（填入你的 OpenAI 兼容接口地址与模型名即可）。
3. **打开悬浮球**：按引导开启悬浮窗权限即可在聊天旁输入或粘贴使用；如果想在聊天界面里长按消息直接捕获，可按需开启「消息捕获」并勾选白名单应用。

所有人物档案、聊天记录与图片均保存在手机本地，无账号、无云端服务器，API Key 本地加密存储。

---

<details>
<summary><b>📊 评测数据与对比图表（整理中，即将上线）</b></summary>
<br />

后续将在此补充基于自建多轮对话与关系记忆评测集的实测折线图与横向对比结果，敬请期待。

<!-- 占位：待 /research 评测图就绪后替换为实际图片路径
<p align="center">
  <img src="images/benchmark_curve.png" width="85%" alt="评测对比折线图" />
</p>
-->

</details>

---

## 从源码构建

需要 **JDK 17** 与 **Android SDK 35**，在项目根目录执行：

```bash
./gradlew assembleDebug
# Windows: gradlew.bat assembleDebug
```

编译产物位于 `app/build/outputs/apk/debug/`。

---

## 开源协议

基于 [AGPL-3.0](LICENSE) 协议开源。如果 LoveBrain 帮你在某次聊天里接住了一句重要的话，欢迎点个 Star ⭐；有顺手或不顺手的地方，随时在 [Issues](https://github.com/bystery/LoveBrain/issues) 里聊。
