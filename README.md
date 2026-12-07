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

<details>
<summary><sub>✉️ 为什么做 LoveBrain</sub></summary>

<br />

<div align="left">

我以前是个特别不会聊天的人（没有说现在不是的意思）——平时话不多，和异性接触也少，聊天总觉得自己说话别扭。

刚开始我也挺莽撞的。遇到喜欢的女生，特别想靠近，发的消息却全是：「吃饭了吗？」「在干嘛？」「喜欢吃什么？」「平时爱看什么书？」那时候傻傻觉得这是真诚，后来换位思考才反应过来，人家凭什么要花时间陪一个这么无趣的人一问一答？

我也试过学习网上的聊天技巧，背过网上的流行热梗，想让自己变得风趣一点，可真到了聊天的时候，不是想不起来，就是感觉特别油腻。那段时间觉得聊天简直是世界上最累的事，对着屏幕反复琢磨对方每个标点符号的意思，越想越内耗。

今年四月，我试着把聊天记录丢给 AI，效果意外地好，第一次觉得这个之前无解的问题，好像真的有救了。但每次还得在聊天框和 AI 之间反复切屏、复制粘贴，聊久了还要换窗口，很麻烦。

于是今年暑假，我决定自己做一个工具试错好几次，做出了现在的 LoveBrain——挂在屏幕旁边随点随用。

其实我到现在也不是什么感情里的“过来人”，遇到喜欢的人依然会紧张、会嘴笨。我本身也不是什么做什么都能成功的人，只是试着用自己最擅长的方式，给过去的自己也给和我处境相似的人搭把手，勉强去解一解这道曾经摸不着头脑的题。

LoveBrain 想做的其实很简单：**帮那些和我一样不善表达的人，在面对喜欢的人时，能更自然地把心里话说出来。** 希望它能陪你少走点弯路，别再因为不知道怎么开口，错过了那场甜甜的恋爱。


</div>
</details>

</div>

---

> <sub>P.S. v1.5.0 测试得比较少，有bug直接提 [Issues](https://github.com/bystery/LoveBrain/issues) 每一条我都会看，有时间都会改！后面也会继续往里加新功能，比如引入图片和表情包的解析（毕竟现在聊天一半的信息都在表情包里）。先谢谢各位同路人多多包容。</sub>

### 场景一：晚上 23:15，她突然发来一句「好无聊啊」

回一句“早点睡”太把天聊死，发个表情包又接不下去，想顺势约点什么又怕显得太刻意。

点开挂在聊天窗旁边的 **LoveBrain**——它记得她比较慢热、喜欢看悬疑片，也了解你平时的说话习惯，不用你再从头给 AI 交代前因后果。它会按**不同的语气、长短和聊法**一次给出 15 条候选回复：有顺手接话的短句、轻松逗趣的调侃，也有走心一点的回应或自然邀约。挑几句当参考，微调一下发过去。


<p align="center">
  <img src="images/demo.gif" width="290" alt="LoveBrain 悬浮窗聊天演示" />
  <br />
  <sub>悬浮窗聊天演示（早期版本录制，v1.5 界面已重绘）</sub>
</p>

### 场景二：三个月前她随口提过的小事，你还记得吗？

聊天记录每天都在往下刷，一起吃过的店、她最近的工作压力、随口提过的小约定，光靠脑子记总会忘。

**LoveBrain 的「我的人物志」** 就是用来帮你记这些细节的：每次聊完点一下「下一轮」，后台会自动把聊出来的生活细节、共同记忆、近期状态整理进她的人物档案里；平时线下见面、打电话、送小礼物这些聊天框之外的事，也可以随时手动记进去，免得下次聊起来两眼一抹黑。

<p align="center">
  <img src="images/01_home.jpg" width="23.5%" alt="首页与花费统计" />
  <img src="images/02_knowledge_list.jpg" width="23.5%" alt="我的人物志" />
  <img src="images/03_knowledge_detail.jpg" width="23.5%" alt="人物详情与相处指南" />
  <img src="images/04_profile.jpg" width="23.5%" alt="我的个人资料" />
</p>

### 场景三：今天遇到件挺好玩的事，想找 TA 聊聊但不知道怎么起头

打开 **「有事分享」**，随手写下那件小事或者选几个想要的语气，不用对着输入框纠结第一句怎么发才不尴尬。它会结合你们最近的聊天状态，给出 8 种不同切入角度的开场白，每条下面还顺带列了 3 个可以继续往下聊的方向，防止发完第一句又冷场。

---

## 本地记忆是怎么回流的？

你选中并点「下一轮」确认的对话会存进本地，后台会按轮次慢慢把聊出来的事实细节、人物画像和相处建议整理出来，并直接带入下一轮的回复与开场生成里——聊得越多，它越懂你们的相处节奏。


![LoveBrain 本地回流闭环架构](images/lovebrain-pipeline.svg)

## 更多细节
- **懂 TA，也尽量像你**：建一份「我的资料」（写写你的性格、经历和说话习惯），生成的句子会尽量贴近你本人的口吻。
- **本地存储一键迁移**：所有记录都保存在本地，支持一键打包 ZIP 导入和导出。
- **本周回顾与花费统计**：首页可以直接看到最近的互动情况，以及自己 API 到底花了多少钱。
- **五套主题**：玫瑰收藏、香槟奶油、雾紫珍珠、海盐蓝、鼠尾草绿。


## 一分钟上手

1. 去 **[Releases](https://github.com/bystery/LoveBrain/releases/latest)** 下载最新 APK 安装（支持 Android 8.0+）；
2. 填入你自己的 **API Key**
3. 打开悬浮窗权限就能直接输入或粘贴使用；嫌复制麻烦的话，也可以按需开启「消息捕获」，在聊天界面长按消息直接带入上下文。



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
