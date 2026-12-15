<div align="center">

<img src="web/icon.svg" alt="上理课表" width="76" height="76" />

# 上理课表 · USST Timetable

**给上海理工大学同学打造的现代多端课程表**  
*统一身份认证一次登录，自动读取正方教务课表与考试安排 · 默认不保存密码 · 断网秒开*

<p>
  <a href="https://kb.nyqking.top"><img src="https://img.shields.io/badge/在线体验-kb.nyqking.top-2453d0?style=flat-square" alt="Live Demo" /></a>
  <img src="https://img.shields.io/badge/Android-v2.7.2%20Jetpack%20Compose-111318?style=flat-square&logo=android&logoColor=white" alt="Android 2.7.2" />
  <img src="https://img.shields.io/badge/Web%20%26%20Proxy-Node.js%2022%20Zero--Deps-111318?style=flat-square&logo=node.js&logoColor=white" alt="Node 22 Zero-Deps" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-2ea043?style=flat-square" alt="MIT License" /></a>
</p>

<p>
  <a href="#-核心亮点">核心亮点</a> ·
  <a href="#-界面实拍">界面实拍</a> ·
  <a href="#-隐私安全与系统架构">架构与隐私</a> ·
  <a href="#-本地运行与自部署">本地运行</a> ·
  <a href="#-编译-android-app">编译 Android</a> ·
  <a href="#-版本演进">版本演进</a>
</p>

<br />

<img src="docs/hero-banner.png" alt="上理课表电脑网页端与 Android 1.9 双端界面总览" width="100%" />

</div>

---

## ✨ 核心亮点

> **为什么做这个项目？**  
> 教务系统的原始课表在手机上字小难读、每次都要重新认证、断网打不开，也没有桌面小组件和课前提醒。**上理课表**用「零依赖极简网页 + 原生 Jetpack Compose 安卓 App」把每天最常用的看课动作做到极简顺手，同时将全部代码开源，让每位同学都能清楚看到账号密码去了哪里。

### 📱 Android 原生 App（v2.7.2 · Jetpack Compose + Material 3）
- **跨时区使用**：课程、考试、周课表和校历按北京时间排课。今日页、小组件中的倒计时和提醒按手机时区显示，个人日程和作业跟随手机时区。导出日历时保持实际开课时刻不变；已手动导入的旧 `.ics` 文件需重新导入。
- **全新红蓝双焦点图标 & 外观自定义**：全面升级三层自适应图标（支持 Android 13+ 主题单色图标），内置「跟随系统 / 浅色 / 深色 / OLED 纯黑」四种主题模式、三套课程色盘与单门课自定义配色。
- **光棱流光今日视图**：打开即看正在上或下一节课——超大号教室、实时倒计时、08:00–20:10 双层精密节次尺，下滑自动吸附为悬浮流光迷你浮岛。
- **三时段玻璃周课表**：抛弃拥挤的 13 节长表，按「上午 / 下午 / 晚间」拆分为独立玻璃卡片；全屏左右滑动与底栏**液态玻璃果冻水滴** 1:1 联动，滚动支持多卡片级联惯性弹性分离。
- **临时调课 / 手动加课 & 课程笔记**：支持单节临时改教室、改时间或标记停课，支持添加教务外自定义课程（实验、讲座、体育打卡等），课程详情内置单门课笔记、出勤计数与学期学时进度条。
- **成绩绩点模拟 & 空教室查询**：一键读取正方成绩并按上理 4.5 满绩（直接用教务给的绩点）核算学期/累计 GPA，内置「如果这门考了 X 分」模拟计算器；支持按校区、日期、节次筛选当下空教室。
- **10 种桌面小组件 & 锁屏课表壁纸**：全能自适应、极简方块、曜石微光、今日日程时间轴、本周迷你周视图，以及 v2.6 新增的上课倒计时条、今日进度环、考试倒计时、待办清单（桌面上直接勾选完成）与 4×2「今明课表 · 双栏」，统一为柔光渐变底板，深浅色自适应；9:20 高清深浅双色「锁屏壁纸」一键保存到相册。
- **后台运行体检**：「我的 → 后台运行与小组件」逐项检查通知、闹钟、电池和各品牌自启动设置并一键直达；可选常驻通知，另有每 30 分钟的兜底检查，漏掉的刷新会自动补上。
- **「不得翘课」闹钟级强提醒 & 多厂商实况胶囊**：支持按「整门课」或「仅这一节」标红并触发锁屏全屏响铃；上课实时进度适配 Android 16 实况更新、vivo 原子岛、小米澎湃焦点通知与 OPPO 流体云。
- **零服务端课表分享 & 一键本地备份迁移**：支持整周/单日/整学期图片、链接与二维码分享、同学共同空闲对比，以及全量 JSON 备份导出与跨机还原。

### 💻 桌面网页端 & iOS PWA（`web/`）
- **工具**支持按学期和累计查看成绩、已获学分和加权 GPA，可按 4.5 分制模拟多门新课。空教室按周次、星期和连续节次查询，支持按教学楼筛选。查询使用当前学号，需单次输入密码，成绩和教室结果仅保留在页面内存中。
- **我的**支持更新课表、切换跟随系统或深浅外观、退出登录。更新时先按周次预览新增和移除的排课，确认后才覆盖本机课表。相同账号、相同学期可在「我的」撤销最近一次更新；刷新或关闭页面后撤销失效，最近一次对比仍保存在本机。切换账号或学期时一并清除本机课表绑定的标记，不能撤销。旧版单独存储的标记无法确认账号和学期，保留原数据但不自动导入，需要重新标记。
- **零构建、零第三方依赖**：纯原生 HTML / CSS / ES Module，单核轻量运行，严格 Content-Security-Policy 防护。
- **大屏双栏布局 & 深色模式**：电脑浏览器左侧聚焦今日倒计时与精密节次尺，右侧一屏总览全周；支持跟随系统与顶栏一键切换深浅色，自动同步 iOS Safari / PWA 状态栏颜色。
- **校历调休、考试倒计时与一键导出 `.ics`**：与安卓端共享 `calendar.json` 实现放假停课与调休补课联动，内置考试安排视图与倒计时徽章，支持纯前端导出全学期含提醒的 `.ics` 日历（适配 Apple 日历 / macOS / Google 日历）。
- **离线秒开 & iOS 主屏幕**：课表与红标保存在本机 `localStorage`，配合 Service Worker，教学楼断网也能照常打开；iPhone Safari「添加到主屏幕」即可全屏使用。

---

## 📸 界面实拍

### Android 1.9 核心体验

<table>
  <tr>
    <td align="center" width="25%">
      <img src="web/shots/phone-today.png" alt="今日聚焦与液态玻璃底栏" width="100%" /><br />
      <sub><b>今日聚焦</b> · 大号教室与实时节次尺</sub>
    </td>
    <td align="center" width="25%">
      <img src="web/shots/phone-holiday.png" alt="三时段玻璃周课表与停课标注" width="100%" /><br />
      <sub><b>三时段周课表</b> · 调休与停课联动</sub>
    </td>
    <td align="center" width="25%">
      <img src="web/shots/phone-must.png" alt="深色模式不得翘课红光卡片" width="100%" /><br />
      <sub><b>深色流光</b> · 不得翘课红标警示</sub>
    </td>
    <td align="center" width="25%">
      <img src="web/shots/phone-alarm.png" alt="闹钟级全屏强提醒" width="100%" /><br />
      <sub><b>闹钟级强提醒</b> · 锁屏全屏响铃</sub>
    </td>
  </tr>
</table>

### 小组件、考试、个人日程与课表分享

<table>
  <tr>
    <td align="center" width="25%">
      <img src="web/shots/phone-widgets.png" alt="5 种桌面小组件总览" width="100%" /><br />
      <sub><b>5 种桌面小组件</b> · 暗色玻璃与浅色</sub>
    </td>
    <td align="center" width="25%">
      <img src="web/shots/phone-exams.png" alt="考试安排与倒计时" width="100%" /><br />
      <sub><b>考试安排</b> · 考场座位与倒计时</sub>
    </td>
    <td align="center" width="25%">
      <img src="web/shots/phone-planner.png" alt="个人日程与作业 DDL" width="100%" /><br />
      <sub><b>日程与作业 DDL</b> · 与今日课表融合</sub>
    </td>
    <td align="center" width="25%">
      <img src="web/shots/phone-share.png" alt="零服务端课表分享" width="100%" /><br />
      <sub><b>课表分享</b> · 图片 / 链接 / 二维码</sub>
    </td>
  </tr>
</table>

### 电脑网页端（大屏双栏）

<table>
  <tr>
    <td align="center" width="50%">
      <img src="web/shots/desktop-today.png" alt="电脑端今日聚焦与整周双栏视图" width="100%" /><br />
      <sub><b>桌面端双栏视图</b> · 左侧实时倒计时，右侧本周全览</sub>
    </td>
    <td align="center" width="50%">
      <img src="web/shots/desktop-detail.png" alt="电脑端课程详情与1-18周分布" width="100%" /><br />
      <sub><b>课程详情弹窗</b> · 任课教师、教学班与 1–18 周排课分布</sub>
    </td>
  </tr>
</table>

---

## 🔐 隐私安全与系统架构

浏览器无法直接跨域访问学校教务系统，因此服务端只充当**无状态一次性转发代理**——拿到清洗后的课表 JSON 后立即销毁内存中的教务会话，不落盘、不建库、不写密码日志。

```mermaid
flowchart LR
    Client["浏览器 / Android App<br/>(本机保存课表与标记)"]
    Proxy["极薄无状态代理<br/>POST /api/schedule<br/>(内存转发 · 零落盘)"]
    CAS["ids6 统一身份认证<br/>(金智 CAS)"]
    JWGL["jwgl 正方教务系统<br/>(课表 / 校历 / 节次 / 考试)"]

    Client -- "① 学号 + 密码 (HTTPS)" --> Proxy
    Proxy -- "② 一次登录换取会话" --> CAS
    CAS -- "③ SSO 跳转票据" --> JWGL
    JWGL -- "④ 拉取后立即丢弃会话" --> Proxy
    Proxy -- "⑤ 清洗后的课表 JSON" --> Client
```

### 安全与透明原则
- **Android 可选记住密码**：默认关闭。勾选并成功读取课表后，使用 Android Keystore 密钥和 AES-GCM 在本机加密保存，不随备份导出。更新课表、刷新成绩和查询空教室仅为当前课表账号回填，需手动提交。查询时修改密码不会覆盖已保存的密码。在更新课表时取消勾选或退出登录可删除。能解锁设备的人也能使用已记住的密码，请勿在共用设备开启。
- **服务器不留存密码**：查询课表、成绩或空教室时，密码仅在当次请求中转发给学校统一身份认证，服务器不保存密码、不记录日志、不发往任何第三方。
- **零个人信息输出**：服务端解析器（`src/normalize.mjs`）会自动剥离教务返回的真实姓名、学号等个人信息字段，仅返回课程、节次、校历与考试安排。
- **完全离线可用**：网页版缓存在本机 `localStorage`，安卓端存储在系统不参与云备份的私有目录 `no_backup/schedule.json`；退出登录即彻底清除本机数据。
- **分享不经过服务器**：课表分享链接将数据压缩编码在 URL `#` 片段后，浏览器不会把 `#` 后的内容发送给服务器。

---

## 📂 项目结构

```text
course-schedule/
├── src/                        # Node.js 22 零依赖后端代理与教务解析
│   ├── server.mjs              # HTTP 服务、静态资源、严格 CSP 与限流
│   ├── usst.mjs                # ids6 CAS 登录、正方课表 / 校历 / 节次 / 考试拉取
│   ├── http.mjs                # 跨域名 Cookie 容器与防火墙 JS 跳转处理
│   └── normalize.mjs           # 课表清洗、周次解析与个人信息剥离
├── web/                        # 零构建前端（网页端 + PWA + 分享查看页）
│   ├── index.html              # 落地页、登录页与双栏课表主视图
│   ├── style.css               # 瑞士精密浅色视觉与滚动驱动动画
│   ├── app.js                  # 课表渲染、节次尺、不得翘课与离线缓存
│   ├── sw.js                   # Network-First Service Worker
│   ├── s/                      # 零服务端课表分享解码与查看页 (/s/)
│   └── shots/                  # 桌面端与 Android 1.9 实机截图
├── android/                    # Android 原生应用（Kotlin + Jetpack Compose）
│   └── app/src/main/java/top/nyqking/kb/
│       ├── ui/                 # Compose 页面、液态玻璃底栏、弹性滚动与各类弹层
│       ├── NextClassWidget.kt  # 10 种桌面小组件与精确闹钟刷新
│       ├── MustAlarm.kt        # 「不得翘课」闹钟级前台强提醒与锁屏全屏弹窗
│       ├── ClassReminders.kt   # 课前 / 考试提醒、上课进度与自动勿扰调度
│       ├── Share.kt            # 课表编码分享（图片 / 链接 / 二维码）与空闲对比
│       └── Schedule*.kt        # 离线存储、教务接口、校历调休与更新差异对比
├── scripts/                    # 本地命令行抓课与安卓发版打包脚本
└── tests/                      # Node 原生测试套件（课表清洗、校历与分享编解码）
```

---

## 🚀 本地运行与自部署

### 环境要求
- **Node.js 22+**（后端与前端均无第三方 npm 依赖，无需 `npm install`）

### 快速启动

```bash
# 1. 克隆仓库
git clone https://github.com/NielaoGanBu/course-schedule.git
cd course-schedule

# 2. 运行单元测试
npm test

# 3. 启动开发服务器（默认监听 http://127.0.0.1:8310）
npm run dev
```

如果需要用自己的账号测试抓取课表或在本地免登录预览界面：

```bash
cp .env.example .env      # 填入自己的学号与统一身份认证密码（已加入 .gitignore）
npm run fetch             # 登录并拉取当前学期课表到 data/schedule.json
npm run fetch -- 2026 12  # 指定学年、学期（3=第一学期, 12=第二学期, 16=第三学期）
DEMO=1 npm run dev        # 使用 data/schedule.json 免登录预览：访问 /?demo
```

> **调试查询参数**：`?demo` 使用本地演示数据、`?now=2026-11-25T10:15` 模拟当前时间、`?view=week` 在手机窄屏下直接打开周课表。

### 生产自部署建议
- 建议使用 **国内节点**（上海理工大学统一认证与教务系统对境外 IP 存在不稳定或拦截情况）。
- 推荐以非特权用户通过 `systemd` 运行 `NODE_ENV=production HOST=127.0.0.1 PORT=8310 node src/server.mjs`，外层套 Nginx / Caddy / OpenResty 提供 HTTPS 终止。
- 内置并发与单 IP 限流环境变量：`MAX_CONCURRENT`（默认 `3`）、`PER_IP_PER_10MIN`（默认 `5`），避免多同学共享出口 IP 时触发学校验证码。

<details>
<summary><b>查看服务端 API 与错误码说明（点击展开）</b></summary>

#### `POST /api/schedule`
- **请求体**：`{"username": "学号", "password": "密码", "xnm": "2026", "xqm": "3"}`（`xnm` / `xqm` 可省略，按当前月份自动推算）。
- **返回体**：`{ term, courses: [{ name, teacher, room, campus, day, startSection, endSection, weeks, weeksText, ... }], extra, periods: [{ n, start, end }], calendar: { start, end }, exams, fetchedAt }`。
- **常见错误码**：
  - `401 BAD_CREDENTIALS`：学号或密码错误
  - `429 CAPTCHA_REQUIRED`：近期输错密码触发了学校图形验证码，先去学校官网正常登录一次即可解除
  - `429 RATE_LIMITED`：请求过于频繁，触发代理限流
  - `503 BUSY`：当前并发登录人数达到上限
  - `502 FLOW_CHANGED` / `JWGL_SSO_FAILED`：学校登录或教务接口流程变化

</details>

---

## 📦 编译 Android App

### 环境要求
- **JDK 17**
- **Android SDK**（`compileSdk 37` / `targetSdk 36` / `minSdk 26`，在 `android/local.properties` 中配置 `sdk.dir`）

### 构建命令

```bash
cd android

# 编译调试包（默认连接模拟器宿主机 http://10.0.2.2:8310，支持登录页右上角“加载演示课表”）
./gradlew assembleDebug

# 编译正式发布包（输出在 android/app/build/outputs/apk/release/app-release.apk）
./gradlew assembleRelease

# 运行 Android 单元测试
./gradlew testDebugUnitTest
```

> **关于正式版签名**：正式发布包读取 `android/keystore.jks` 与 `android/keystore.properties`（包含 `storePassword`、`keyAlias`、`keyPassword`），这两个文件已加入 `android/.gitignore` 不会进入仓库。未配置签名时可直接构建 `assembleDebug` 体验全部功能。

### 自动发布 GitHub Release

在 `android/app/build.gradle.kts` 中递增 `versionCode` 并设置新的数字版本 `versionName`（如 `2.7.2`）。合并到 `main` 后，GitHub Actions 运行测试、Lint 和 Release 构建，再从 APK 读取版本并发布对应的 `v2.7.2` 标签。已发布的版本自动跳过。失败时可以从 Actions 对 `main` 手动重新运行。若存在同名草稿，请先核实附件和标签再处理草稿。

[下载最新正式版](https://github.com/NielaoGanBu/course-schedule/releases/latest)。Release 包含签名 APK、已内置同一 APK 的网页服务压缩包、更新清单 `latest.json` 和校验文件 `SHA256SUMS`。自部署时使用 Release 中的服务包。工作流不改写仓库中的历史下载目录。官网单独同步 APK 和清单，网页与后端代码仍需独立部署。

签名仅在限制为 `main` 分支的 `android-release` 环境中运行。环境密钥为 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEY_ALIAS`、`ANDROID_STORE_PASSWORD` 和 `ANDROID_KEY_PASSWORD`。正式证书指纹已固定在工作流中。PR 验证无需签名材料。

### 安卓双源更新和官网镜像

从 v2.2.1 开始，正式版启动时先查官网。官网不可用或版本低于已安装版本时，再查 GitHub Release。手动检查会比较两端的版本号，同版本优先官网。下载时先试官网，失败后按指定版本从 GitHub 重试，沿用同一份文件大小、SHA-256、包名和版本校验。调试包只连接本地服务。

官网通过 systemd 每 5 分钟从 GitHub 拉取最新正式版。源站需要 Python 3.11、HTTPS 出站访问和已存在的服务目录。同步器校验文件后先替换 APK，再原子替换清单，防止降级或同一版本被改写。失败时下次自动重试，不用重启课表服务。使用同样目录布局的 Linux 主机可按下列方式安装。

```bash
sudo install -m 0644 deploy/sync-release.py /opt/course-schedule/sync-release.py
sudo install -m 0644 deploy/course-schedule-sync.{service,timer} /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now course-schedule-sync.timer
sudo systemctl start course-schedule-sync.service
sudo journalctl -u course-schedule-sync.service -n 20
```

### 调试小组件画廊与本地打包

```bash
# 在模拟器 / 真机上一次性预览全部小组件样式（page=1、2 或 3）
adb shell am start -n top.nyqking.kb.debug/top.nyqking.kb.WidgetGalleryActivity --es page 1

# 校验正式签名并生成 web/download/usst-kb-<版本>.apk 与 latest.json（用于应用内更新）
npm run package:android -- "$HOME/Library/Android/sdk/build-tools/37.0.0"
```

---

## 🗓 版本演进

<details>
<summary><b>查看上理课表 v1.2 → v2.7.2 完整演进历程（点击展开）</b></summary>

| 版本 | 核心里程碑 |
| --- | --- |
| **v2.7.2** | 全新重构「今天」第一屏为精密仪表盘 + 统一时间轴（本周 7 天横向日期切换条、1px 克制描边紧凑焦点卡、课间空档与实时蓝线，统一融合课程、考试、日程与作业）；多校独立测试版（`2.7.2-multi-beta.1`）接入独立的 GitHub Pre-release 版本检测与自动更新通道（SHA-256 + 包名强校验，与正式版完全隔离）。 |
| **v2.7.1** | 底部切换条重做为整块清澈透明曲面液态玻璃透镜并收紧双层间距，拖动时呈现真实光学折射、双层菲涅尔高光与色散；新增第 10 种桌面小组件——融合 Widgets 2.0 风格的 4×2「今明课表 · 双栏」小组件（支持跨时区与三档高度自适应）；多校独立预发布版同步升级至 `2.7.1-multi-beta.1`（含指定学年/学期导入、选课期空课表原地重试与详尽脱敏诊断导出）。 |
| **v2.7** | 合入多校框架（`-Pedition=multi` 独立测试包 + 网页 `/multi/`），统一双端学校配置源 `web/multi/schools.json`；外校彻底隔离上理调休校历、作息与本地课表标识，收窄页面采集范围与明文流量白名单；双端新增本地 CSV / 静态 HTML 兜底导入与「新 URP 教务」通用解析支持，补齐跨端共享脱敏样本与社区适配 PR 模板。 |
| **v2.6.1** | Android 新增可选本机加密记住密码（Android Keystore + AES-GCM，更新课表及查成绩/空教室时自动填入）；修复切换时区后课程、考试倒计时、提醒、小组件与日历导出的时间偏移；周课表按周自动收起空闲周末列并修正下一节高亮；服务端补全无尾斜杠目录重定向。 |
| **v2.6** | Android 新增 4 种小组件（上课倒计时、今日进度环、考试倒计时、可勾选的待办清单），全部小组件换上统一的柔光底板；新增后台运行体检、可选常驻通知和定时兜底刷新；「我的」改为从学号头像展开，滑屏动效更省电流畅；底部切换条换成真正的液态玻璃（Android 13+ 模糊加边缘折射，Android 12 为磨砂玻璃），三个页面切换时不再重载、不再重播入场动画。 |
| **v2.5** | Android 支持末周后补课的下一节、提醒和日历导出，修正从今日入口停课仍提醒；网页/PWA 新增课表更新预览与单步撤销，并隔离不同账号、学期的课程标记。 |
| **v2.4** | 修复 Android 长假后的课程提醒、远期日程和跨午夜提醒；保证自部署压缩包内的 APK 可由网站服务读取，并在发布前验证权限与文件完整性。 |
| **v2.3** | 网页版新增工具和我的、成绩与 GPA 模拟、空教室和课表更新对比，补齐考试进行中、待公布、已结束和读取失败等状态 |
| **v2.2.1** | 官网优先、GitHub 备用的应用内更新，官网自动同步签名 APK 和版本清单 |
| **v2.2** | 改善弱网和离线启动，保护更新前的课表与日历，修复调课冲突、整学期分享和同一时刻的多条提醒，增加自动签名发布 |
| **v2.1** | 底部新增「工具」页（卡片直接显示考试倒计时、GPA、待办等状态）和从头像进入的「我的」页，替代越来越长的三点菜单，支持预测性返回；周课表里点空白格子或长按拖选即可加课，冲突按周次判断并给出一键修复，可撤销；绩点按上理 4.5 满绩核算并修复成绩查询；考试页区分“没读到 / 还没排 / 待公布” |
| **v2.0** | 全新红蓝双焦点图标、单节临时调课与自定义课程、成绩与上理 GPA 模拟计算器、空教室查询、9:20 锁屏壁纸生成、一键 JSON 备份与跨机恢复、课程笔记与学时进度、OLED 纯黑与多套色盘外观、多厂商实况胶囊（Android 16 / 原子岛 / 澎湃焦点 / 流体云）、网页版 / iOS PWA 深色模式 + 调休校历 + 考试视图 + `.ics` 导出 |
| **v1.9** | 同步教务考试安排与考前提醒、纯本地个人日程与作业 DDL、零服务端课表分享（图片/链接/二维码）、同学整学期空闲对比、vivo 原子岛适配 |
| **v1.8** | 「不得翘课」升级为闹钟级全屏强提醒（循环响铃 + 持续强震）、校历放假/调休停课联动、更新课表差异对比、上课实时进度、自动勿扰、快捷磁贴与 `.ics` 日历导出 |
| **v1.7** | 全屏左右滑动切页与液态玻璃底栏 1:1 联动、多卡片级联惯性弹性分离、重构三时段玻璃周课表 |
| **v1.6** | 课前通知提醒（「不得翘课」专属红标强提醒与提前 30 分钟预提醒）、液态玻璃果冻滑动切换条与交互微动效 |
| **v1.5** | 全面迁移至 Jetpack Compose + Material 3 原生旗舰界面，上线 5 种尺寸与风格桌面小组件 |
| **v1.2 – v1.4** | 初代客户端、离线缓存与桌面小组件、应用内 SHA-256 校验自动更新机制 |

</details>

---

## 📄 开源协议与免责声明

- 本项目基于 [MIT License](LICENSE) 开源，欢迎上海理工大学及其他高校（正方教务系统）同学参考、二次开发与提 Issue / PR。
- 本项目为学生个人开源工具，与上海理工大学官方及正方软件无隶属关系；请勿用于高频恶意抓取或任何违反学校网络管理规定的用途。
