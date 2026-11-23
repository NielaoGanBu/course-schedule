# course-schedule

给上海理工大学同学用的网页课程表：登录一次，自动读取自己的课表，用更好看的方式显示。

## 学校系统摸底（2026-11 实测）

教务系统是新版正方 `https://jwgl.usst.edu.cn/jwglxt/`，校外可访问。进入方式有两条：

| 入口 | 地址 | 说明 |
| --- | --- | --- |
| 统一身份认证 | `https://jwgl.usst.edu.cn/sso/jziotlogin` | 跳转 ehall → `ids6.usst.edu.cn/authserver/login`（金智 CAS），同学最熟悉的账号密码 |
| 教务直登 | `https://jwgl.usst.edu.cn/jwglxt/xtgl/login_slogin.html` | 教务系统自己的账号密码，密码用 `login_getPublicKey.html` 返回的 RSA 公钥加密 |

坑：统一认证最后跳回的是 `http://jwgl…/sso/jziotlogin`，学校防火墙（DPTECH）对 http 返回一段把地址改成 https 的 JS，不照着跳到 https 就拿不到教务会话，课表接口会返回 HTTP 901。课表接口不返回开学日期和节次时间，分别从首页校历和 `xskbcx_cxRjc.html` 读取。

验证码：两边默认都不要求（ids6 `needCaptcha.html` 返回 `false`，教务页 `dlsfbxyzm=0`），但密码输错几次后会弹出验证码。

### 正方课表接口

`POST /jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151`

参数：`xnm` 为学年起始年（如 `2026`），`xqm` 为学期（`3` 第一学期、`12` 第二学期、`16` 第三学期）。
返回的 `kbList` 每项包含：课程名 `kcmc`、教师 `xm`、教室 `cdmc`、星期 `xqj`、节次 `jcs`（如 `1-2`）、周次 `zcd`（如 `1-16周`）。

## 架构

浏览器不能直接跨域请求教务系统，所以需要一个很薄的后端代理：

```
同学浏览器 ──学号+密码──▶ 后端 /api/schedule ──▶ ids6 登录 → jwgl → 课表接口
          ◀──清洗后的课表 JSON──┘
前端把课表缓存在 localStorage，之后打开页面直接显示，换学期或调课时再刷新
```

原则：

- 密码只用于这一次登录，不落库、不写日志、不发给第三方；全程 HTTPS。
- 服务端不保留教务会话，拿到课表就丢弃。
- 代码开源，让同学能看到密码去了哪里。

部署注意：学校网站常屏蔽境外 IP，后端优先放国内（云服务器或腾讯云/阿里云的云函数）。所有同学都从同一个服务器 IP 登录，要限流，避免触发验证码或被封。

## 本地运行

需要 Node 22 以上，没有第三方依赖。

```bash
cp .env.example .env      # 填上自己的学号和统一认证密码
npm run fetch             # 登录并拉当前学期课表，结果在 data/schedule.json
npm run fetch -- 2026 12  # 指定学年、学期
npm test                  # 单元测试
npm run dev               # 启动后端和页面，默认 http://127.0.0.1:8310
DEMO=1 npm run dev        # 用 data/schedule.json 免登录预览：打开 /?demo
```

页面调试参数：`?demo` 用本地数据、`?now=2026-11-23T10:05` 假装现在的时间、`?view=week` 手机上直接打开周视图。

接口：`POST /api/schedule`，请求体 `{"username": "...", "password": "...", "xnm": "2026", "xqm": "3"}`（学期两项可省略，按日期推算）。
返回 `{ term, courses: [{ name, teacher, room, campus, day, startSection, endSection, weeks, weeksText, ... }], extra, periods: [{ n, start, end }], calendar: { start, end }, fetchedAt }`。节次时间来自 `xskbcx_cxRjc.html`，学期起止来自教务首页校历。

错误码：`BAD_CREDENTIALS`（401）、`CAPTCHA_REQUIRED`（429，账号近期输错过密码，需要先去官网登录一次）、`RATE_LIMITED`（429）、`BUSY`（503）、`FLOW_CHANGED` / `JWGL_SSO_FAILED`（502，学校登录流程变了）。

前端在 `web/`（纯 HTML/CSS/JS，无构建）：今天视图（正在上 / 下一节、节次尺、今天和下一个上课日）、周视图（按当前周筛选、可翻周）、课程详情（含周次条）。课表保存在浏览器 localStorage。

代码结构：`src/http.mjs` 跨域名 cookie 与重定向，`src/usst.mjs` 登录和课表接口，`src/normalize.mjs` 整理课表，`src/server.mjs` HTTP 服务与限流。

## 部署

线上地址 `https://kb.nyqking.top`，经腾讯云 EdgeOne 回源到自己的服务器（源站 IP 不写进仓库）。

- 代码：`/opt/course-schedule/releases/<提交号>`，`/opt/course-schedule/app` 软链到当前版本；只放 `package.json`、`src/`、`web/`、`tests/`。
- 服务：systemd `course-schedule`，用户 `kebiao`，只监听 `127.0.0.1:8310`，只读文件系统，不落盘。
- 出网：这台服务器默认经 Tailscale 出口节点（境外）出网，学校对境外 IP 的连接时断时续（实测约一半失败）。服务启动前（`ExecStartPre`，先 `ip rule del` 再 `ip rule add`，重复启动不会因规则已存在而失败）会加一条策略路由 `ip rule add uidrange <kebiao>-<kebiao> to 202.120.208.0/20 lookup main priority 5200`，只让本服务访问学校网段时从服务器自己的网卡直连；DNS（Tailscale 的 100.100.100.100）等其余流量不变。不要把规则放宽成整个用户，否则 DNS 会走不通，每个请求多等 5 秒。
- 反向代理：1Panel OpenResty，`/opt/1panel/www/conf.d/kb.nyqking.top.conf`；不带正确 `X-Origin-Auth` 的请求一律 403，`EO-Client-IP` 由代理按 `$client_real_ip` 重写后交给服务。源站证书自签，EdgeOne 回源不校验。

发布新版本（在本机仓库根目录，先提交）：

```bash
REV=$(git rev-parse --short HEAD)
git archive --format=tar HEAD package.json src web tests | ssh <服务器> "mkdir -p /opt/course-schedule/releases/$REV && tar -x -C /opt/course-schedule/releases/$REV && cd /opt/course-schedule/releases/$REV && node --test tests/*.test.mjs && ln -sfn /opt/course-schedule/releases/$REV /opt/course-schedule/app && systemctl restart course-schedule"
```

回滚：把 `app` 软链指回上一个提交的目录，再 `systemctl restart course-schedule`。

## 进度

- [x] 确认教务地址和登录方式
- [x] 后端：ids6 登录 → 拉课表 → 转成统一格式（2026-11-23 用真实账号拉到 2026-2027 第一学期课表）
- [x] 前端：今天视图、周视图、课程详情、本地缓存
- [ ] 部署
