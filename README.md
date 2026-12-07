<div align="center">

# LoveBrain

**想好下一句，再发出去。**

Android 悬浮窗 AI 聊天助手，内置本地关系记忆库，认真对待每一次聊天。

<p>
  <a href="https://github.com/bystery/LoveBrain/releases/latest">
    <img src="https://img.shields.io/github/v/release/bystery/LoveBrain?label=下载%20Android%20APK&style=for-the-badge&color=4f7754" alt="下载 Android APK" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0+" />
  <a href="LICENSE">
    <img src="https://img.shields.io/github/license/bystery/LoveBrain?style=for-the-badge&color=8ea88f" alt="AGPL-3.0" />
  </a>
</p>

</div>

---

### 场景一：晚上 23:15，她突然发来一句「好无聊啊」

回一句“早点睡”太直男，发个表情包又接不下去，想顺势约点什么又怕显得刻意。

点开浮在聊天窗旁的 **LoveBrain**——它记得她慢热、喜欢悬疑片，也了解你平时的说话习惯，一次按**不同方向、语气、风格、维度和长短**展开 15 条候选回复：有顺手接话的短句、有轻松逗趣的推拉、也有走心回应和自然邀约，挑一句最贴合当下气氛的直接复制发出去。

<p align="center">
  <img src="images/demo.gif" width="290" alt="LoveBrain 悬浮窗聊天演示" />
  <br />
  <sub>悬浮窗聊天演示（早期版本录制，v1.5 界面已重绘）</sub>
</p>

### 场景二：三个月前她随口提过的小事，你还记得吗？

聊天记录每天都在往下刷，一起吃过的店、她最近的工作压力、随口提过的小约定，光靠脑子记总会漏。

**LoveBrain 的「我的人物志」** 会按人物把这些细节留下来：每次聊完点一下「下一轮」，自动沉淀对方的生活切片、共同记忆、近期状态、五维关系雷达和相处指南；见面、电话、语音、礼物这些聊天窗之外的故事，也能随时记进去。

<p align="center">
  <img src="images/01_home.jpg" width="23.5%" alt="首页与花费统计" />
  <img src="images/02_knowledge_list.jpg" width="23.5%" alt="我的人物志" />
  <img src="images/03_knowledge_detail.jpg" width="23.5%" alt="人物详情与相处指南" />
  <img src="images/04_profile.jpg" width="23.5%" alt="我的个人资料" />
</p>

### 场景三：今天遇到件挺好玩的事，想找 TA 聊聊但不知道怎么起头

打开 **「有事分享」**，随手写下那件小事或挑几个风格标签，不用纠结第一句怎么发才自然。它会结合你们近期的聊天状态，一次给出 8 种不同切入角度的开场白，每条附带 3 个可以顺着聊下去的延伸方向。

---

## 本地记忆是怎么回流的？

你选中并点「下一轮」确认的互动会写入本地对话流水，后台按轮次增量更新事实记录与人物画像，并刷新下一次的话题建议，直接反哺下一轮回复与开场。

![LoveBrain 本地回流闭环架构](images/lovebrain-pipeline.svg)

## 更多特性

- **懂 TA，也懂你**：建立一份「我的资料」（性格、经历、兴趣与习惯），生成的表达更贴近你本人的说话风格。
- **五套全局主题**：玫瑰收藏、香槟奶油、雾紫珍珠、海盐蓝、鼠尾草绿，主界面与悬浮窗风格统一。
- **本周回顾与花费统计**：首页直观展示近期互动回顾与累计 API 花费。
- **本地存储与一键迁移**：所有档案与记录保存在本机，人物档案、照片与录音支持一键打包 ZIP 导出和恢复。

## 一分钟上手

1. 去 **[Releases](https://github.com/bystery/LoveBrain/releases/latest)** 下载最新 APK 安装（支持 Android 8.0+）；
2. 填入你的 **API Key**（配置 OpenAI 兼容接口地址与模型名即可）；
3. 打开悬浮窗权限就能直接输入或粘贴使用；也可以按需开启「消息捕获」，在聊天界面长按消息直接带入上下文。

<details>
<summary><b>📊 评测数据与对比图表（整理中，即将上线）</b></summary>

<br />

后续将在此补充基于自建多轮对话与关系记忆评测集的实测折线图与对比结果。

<!-- 占位：待 /research 评测图就绪后替换为实际图片路径
<p align="center">
  <img src="images/benchmark_curve.png" width="85%" alt="评测对比折线图" />
</p>
-->

</details>

## 从源码构建

需要 **JDK 17** 与 **Android SDK 35**，在项目根目录执行：

```bash
./gradlew assembleDebug
# Windows: gradlew.bat assembleDebug
```

编译产物位于 `app/build/outputs/apk/debug/`。

---

<div align="center">
  <sub>基于 <a href="LICENSE">AGPL-3.0</a> 开源 · 觉得好用欢迎点个 Star ⭐ · 有建议欢迎在 <a href="https://github.com/bystery/LoveBrain/issues">Issues</a> 交流</sub>
</div>
