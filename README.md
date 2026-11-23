# course-schedule

一个好看的网页课程表，数据来自学校的正方教务系统（新版 jwglxt）。

## 思路

正方教务没有对外开放的官方 API，但新版系统前端本身就是调 JSON 接口，社区项目普遍直接复用这些接口：

| 用途 | 方法 | 路径 |
| --- | --- | --- |
| 取登录页 csrftoken | GET | `/jwglxt/xtgl/login_slogin.html` |
| 取 RSA 公钥 | GET | `/jwglxt/xtgl/login_getPublicKey.html` |
| 登录（密码 RSA 加密后提交） | POST | `/jwglxt/xtgl/login_slogin.html` |
| 个人课表 | POST | `/jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151` |

课表请求参数：`xnm`=学年起始年（如 `2026`），`xqm`=学期（`3` 第一学期、`12` 第二学期、`16` 第三学期）。
返回里的 `kbList` 每项有课程名 `kcmc`、教师 `xm`、教室 `cdmc`、星期 `xqj`、节次 `jcs`（如 `1-2`）、周次 `zcd`（如 `1-16周`）。

> 各校部署会有差异：路径前缀、是否有验证码、是否套了统一身份认证（CAS）、是否只能校园网/WebVPN 访问。先用浏览器开发者工具看一下自己学校的实际请求。

## 架构

```
fetcher/   本地脚本：登录教务 → 拉课表 → 清洗成 data/schedule.json
web/       纯前端页面：读取 schedule.json 渲染课表，可部署到 GitHub Pages
```

- 账号密码只在本地 `.env` 里，不进仓库、不上服务器。
- 课表一学期变动很少，换学期或调课时本地重跑一次脚本即可。
- 兜底方案：登录教务后在开发者工具里把课表接口的 JSON 复制下来，直接喂给前端。

## 进度

- [ ] 确认本校教务地址、登录方式（是否 CAS / 验证码）
- [ ] fetcher：登录 + 拉取课表 + 转成统一格式
- [ ] web：周视图 / 日视图、当前周高亮、配色
- [ ] 部署
