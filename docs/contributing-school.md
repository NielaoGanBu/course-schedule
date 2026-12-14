# 贡献学校适配

已有模板的学校只需修改 [学校配置](../web/multi/schools.json)，再在 [共享样本目录](../tests/fixtures/multi-school/) 增加脱敏输入和预期结果。Web 直接加载该 JSON，多校 Android 包通过 Gradle 复制同一个文件。请勿在 Kotlin、JS、APK 资源目录或部署脚本再维护一份清单。

## 1. 选择模板并填写配置

先用「其他学校」入口或本地 CSV、HTML、新 URP JSON 导入核对教学周、单双周、跨节次、校区和钟点。优先复制同系统的一项，在 `schemaVersion: 1` 的 `schools` 数组中追加。以新正方为例可参考 `zjgsu`。

| 字段 | 约定 |
| --- | --- |
| `id` | 唯一、稳定，以小写字母开头，只含小写字母、数字和连字符。已发布的 ID 关联本机课表，请勿复用。 |
| `name`、`shortName` | 学校全名和界面简称。 |
| `system`、可选 `variant` | 常用模板为 `zhengfang`、`eams`、`qiangzhi`、`urp`。仅已有变体支持时才填写变体名。西浦 `timetableplus` 有专属接口和教学周对照。保留 `usst_server` 和 `local` 专用入口。 |
| `level` | 未完成真实校内验证先填 `experimental`。另外两级为 `beta` 和 `stable`。 |
| `platforms`、`custom` | 平台可列 `android` 和 `web`。学校预设的 `custom` 为布尔值 `false`，四个通用模板为 `true`。 |
| `entryUrl`、`base` | 公开的 HTTPS 入口及教务根地址，正方通常到 `/jwglxt`，树维到系统目录，强智到站点根，新 URP 到 `/student/` 前的部署根目录。专用和自填入口留空。不得包含账号、会话信息、个人链接或片段。 |
| 可选 `allowedHosts` | 逐个填写确切的小写主机名，覆盖入口和根地址。配置校验不接受通配符。不要放宽明文流量限制。 |
| `termCodes` | 用字符串原码映射到展示学期 1、2、3。例如上大 `{"3":1,"16":2,"32":3}`。原码另存为 `rawTermCode`，新学期测试要同时核对两者。 |
| `note`、`webHow` | Android 的操作提示和网页书签使用说明，注明 VPN、验证码、需要打开的页面和未验证项。仅限 Android 时 `webHow` 可留空。 |

如果已有解析器无法表示课程数据，请先在讨论中描述字段和预期行为，再同时更新两端实现与测试。不要为一所学校改动其他学校的默认作息或调休规则。

### 新 URP 数据约定

通用入口为 `custom-urp`。Android 在用户登录后读取 `/student/courseSelect/thisSemesterCurriculum/ajaxStudentSchedule/curr/callback`，Web 书签从当前学校的同源课表页面或菜单识别该接口。两端也接受已打开的 JSON 响应和本地 UTF-8 JSON。只读取当前用户的本学期课程。不要上传完整回调、登录页或含个人参数的链接。

- `dateList[].selectCourseList[].timeAndPlaceList[]` 的每个时间地点对应一条排课。也接受直接提供的 `xkxx`、`selectCourseList` 和课程行内的时间地点。
- `classWeek` 第一位为第 1 周，保留前导零，缺失或格式不符时解析 `weekDescription`。全零位串不生成课程。星期范围为 1–7，结束节次等于 `classSessions + continuingSession - 1`，超出 1–30 节的记录跳过并提示。
- 校区单列，楼名和教室名去重后拼接。教师通过 `attendClassTeacher` 或 `teacher` 读取。仅提取课程字段，禁止把未知对象转成字符串或透传学生属性。学期字段 `semester` 支持 `2025-2026-2` 形式，缺失时按日期估算。作息待确认，不套用上理调休。
- 可参考 `urp.json`、`urp-xkxx.json`、`urp-direct.json`。样本中的 `fixture-student` 是虚构的过滤测试标记，必须在书签输出、导入结果和诊断中消失。

## 2. 提供合成样本

**禁止提交含真实学号、姓名、Cookie、密码、票据、个人课表链接的原始网页、截图、日志和抓包。** 请从空文件手写最小结构，用虚构课程、教室和“示例教师”代替真实信息。不要复制整页再靠遮盖部分字段脱敏。提交前也要检查暂存差异和提交历史。

1. 在 `tests/fixtures/multi-school/` 增加 UTF-8 样本。正方可参考 `shu.json`，树维、强智分别参考 `eams.html` 和 `qiangzhi.html`，西浦参考 `xjtlu.json`。本地导入还支持 `local.csv` 和静态明细表 `table.html`。
2. 在 `cases.json` 追加 `school`、`input`、`expected`。两端逐条读取同一清单，固定测试日期为 2026-09-14。预期结果应手工核对，勿直接复制解析器输出。
3. 断言学年学期、原始学期码、教学日历、作息来源和每节起止时间。课程按星期和开始节次排列，保留周次数组、非连续节段、校区、教室、教师、备注和实际钟点。忽略空字符串、周次展示文字、随机 ID 和抓取时间。没有作息时填 `periods: null`、`periodSource: "unconfirmed"`。
4. 覆盖至少一个容易错位的例子，例如单双周、短学期、两段不连续的课程或校区作息差异。测试中的敏感字段检查只能辅助人工审阅。

## 3. 本机验证

在仓库根目录运行以下命令，Windows 使用 `gradlew.bat`。两套 Android 构建共用输出目录，请依次执行。

```sh
npm test
node --check web/app.js
node --check web/sw.js
python -B -m unittest discover -s deploy
git diff --check
cd android
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
./gradlew -Pedition=multi testDebugUnitTest lintDebug assembleDebug assembleRelease
```

使用 [学校适配 PR 模板](../.github/PULL_REQUEST_TEMPLATE/school-adapter.md)，注明学校、系统版本、测试平台、校区和验证范围。区分合成样本测试和真实教务验证，未实测的部分请直接写明。
