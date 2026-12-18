<div align="center">

# LoveBrain

**认真对待每一次聊天**

<p>
  <a href="https://github.com/bystery/LoveBrain/releases/latest">
    <img src="https://img.shields.io/github/v/release/bystery/LoveBrain?label=%E4%B8%8B%E8%BD%BD%20Android%20APK&style=for-the-badge&color=4f7754" alt="下载 Android APK" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0+" />
  <a href="LICENSE">
    <img src="https://img.shields.io/github/license/bystery/LoveBrain?style=for-the-badge&color=8ea88f" alt="AGPL-3.0" />
  </a>
</p>

<p>不需要无障碍权限 · 不用自己打字 · 直接上传任意图片即可看图生回复</p>

</div>

---

### 晚上 23:15，她发来一张图，或者一句「好无聊啊」

回一句“早点睡”太把天聊死，发个表情包又接不下去，懒得一条条复制打字，更不想为了用助手去折腾一堆无障碍权限。

点开挂在聊天窗旁边的 **LoveBrain**——**不需要无障碍权限，也不用自己打字**，点一下「上传」直接从相册挑任意图片（聊天截图、她发来的自拍、日常照、表情包都可以），它会自动看懂画面与左右气泡里的对话内容。同时它记得她比较慢热、喜欢看悬疑片，也了解你平时的说话习惯，一次给出 15 条不同角度的聊天灵感，挑一句顺眼的改改就能发过去。

<p align="center">
  <img src="images/01_share.png" width="23.5%" alt="悬浮窗有事分享演示" />
  <img src="images/02_messages.png" width="23.5%" alt="悬浮窗上传图片与消息演示" />
  <img src="images/03_replies.png" width="23.5%" alt="悬浮窗回复候选演示" />
</p>

### 聊天风格随你切：日常灵感 / 暧昧升温

不同的人、不同的阶段，说话方式本来就不一样。

在设置页里可以直接切换「**聊天风格**」：
- **日常（默认）**：更偏真实微信口语与多角度聊天灵感，自然松弛，普通朋友、熟人、同事和刚认识都能顺手用；
- **暧昧**：覆盖推拉、逗趣、走心、邀约、分寸等 15 个细分方向，适合拉近距离和升温阶段。

### 她随口提过的小事，你能记住吗？

聊天记录每天都在往下刷，一起吃过的店、她最近的工作压力、随口提过的小约定，光靠脑子记总会忘。

**LoveBrain 的「我的人物志」** 就是用来帮你记这些细节的：每次聊完点一下「下一轮」，后台会自动把聊出来的生活细节、共同记忆、近期状态整理进她的人物档案里；平时线下见面、打电话、送小礼物这些聊天框之外的事，也可以随时手动记进去，免得下次聊起来两眼一抹黑。

<p align="center">
  <img src="images/01_home.jpg" width="23.5%" alt="首页与花费统计" />
  <img src="images/02_knowledge_list.jpg" width="23.5%" alt="我的人物志" />
  <img src="images/03_knowledge_detail.jpg" width="23.5%" alt="人物详情与相处指南" />
  <img src="images/04_profile.jpg" width="23.5%" alt="我的个人资料" />
</p>

### 遇到好玩的事，想找分享但不知道怎么开头

打开 **「有事分享」**，随手写下那件小事或者选几个想要的语气，不用对着输入框纠结第一句怎么发才不尴尬。它会结合你们最近的聊天状态，给出 8 种不同切入角度的开场白，每条下面还顺带列了 3 个可以继续往下聊的方向，防止发完第一句又冷场。

---

## LoveBrain 是怎么工作的？

![LoveBrain 工作闭环](images/lovebrain-pipeline.svg)

## 更多细节

- **零无障碍、免打字上手**：打开悬浮窗就能直接上传任意图片（聊天截图、照片、表情包都行）看图生成回复；如果想省去截完图再挑相册这一步，也可以按需在设置中开启「截屏采集」（Android 11+），在聊天界面一键截屏带入。
- **懂 TA，也尽量像你**：建一份「我的资料」（写写你的性格、经历和说话习惯），生成的句子会尽量贴近你本人的口吻。
- **支持自定义多模态模型**：填入你自己的 OpenAI 兼容 API Key（如支持看图的模型），纯文本与看图都能顺畅使用。
- **本地存储一键迁移**：所有记录与图片都保存在本机，支持一键打包 ZIP 导入和导出。
- **本周回顾与花费统计**：首页可以直接看到最近的互动情况，以及自己 API 到底花了多少钱。
- **五套主题**：玫瑰收藏、香槟奶油、雾紫珍珠、海盐蓝、鼠尾草绿。

## 一分钟上手

1. 去 **[Releases](https://github.com/bystery/LoveBrain/releases/latest)** 下载最新 APK 安装（支持 Android 8.0+）；
2. 填入你自己的 **API Key**（要使用上传图片/看图功能，选择支持视觉的模型即可）；
3. 打开**悬浮窗权限**就能直接使用——**不需要无障碍权限，也不用自己打字**，在微信等聊天界面上方点「上传」即可直接选图生成回复（想一键截屏带入，也可按需开启「截屏采集」）。

## 从源码构建

需要 **JDK 17** 与 **Android SDK 35**，在项目根目录执行：

```bash
./gradlew assembleDebug
# Windows: gradlew.bat assembleDebug
```

编译产物位于 `app/build/outputs/apk/debug/`。

<details>
<summary><sub>为什么做 LoveBrain</sub></summary>

<br />

我以前是个特别不会聊天的人（没有说现在不是的意思），和异性接触少。遇到喜欢的女生很莽撞，特别想聊天想找话题，但是只会问“在干嘛”、“吃饭没”、“平时喜欢干嘛”。那时候傻傻觉得这是真诚，后来换位思考才反应过来，对方凭什么要花时间陪一个这么无趣的人聊天？

我也试过学习网上的聊天技巧，背过网上的流行热梗，想让自己变得风趣一点，可真到发消息的时候，不是想不起来，就是感觉特别油。那段时间觉得聊天简直是世界上最累的事，对着屏幕反复琢磨对方每个标点符号的意思，越想越内耗。

我试着把聊天记录丢给 AI，效果意外地好，第一次觉得这个之前无解的问题，好像真的有救了。但每次还得在聊天框和 AI 之间反复切、复制粘贴，还要换窗口，很麻烦。于是我决定自做 LoveBrain。

其实我到现在也不是什么感情里的“过来人”，遇到喜欢的人依然会紧张、会嘴笨。我本身也不是什么做什么都能成功的人，只是试着用自己最擅长的方式，帮过去的自己勉强去解一解这道曾经摸不着头脑的题。

LoveBrain 的目的就是**帮那些和我一样不善表达的人，在面对喜欢的人时，能更自然地把心里话说出来。**

</details>

---

<div align="center">
  <sub>基于 <a href="LICENSE">AGPL-3.0</a> 开源 · 觉得好用欢迎点个 Star ⭐ · 有建议欢迎在 <a href="https://github.com/bystery/LoveBrain/issues">Issues</a> 交流</sub>
</div>
