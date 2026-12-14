## 学校与适用范围

- 学校全名、ID、系统及变体
- 支持的平台、校区、学期与入口
- 登录或导入步骤、已知限制

## 变更核对

- [ ] 既有模板只修改 `web/multi/schools.json` 和共享脱敏样本。若增加解析能力，已说明原因并同步更新双端。
- [ ] `tests/fixtures/multi-school/cases.json` 和输入文件覆盖课程、周次、节次、校区、作息和原始学期码。
- [ ] 已检查所有提交。禁止提交含真实学号、姓名、Cookie、密码、票据或个人课表链接的原始网页、截图和日志。
- [ ] 已核对缺失作息提示、空课表保护和上理校历隔离。

## 验证记录

- [ ] `npm test` 及 Web 语法检查通过。
- [ ] Android 默认和 `-Pedition=multi` 的单测、Lint、Debug 和 Release 构建通过。
- [ ] 部署测试和 `git diff --check` 通过。
- 实际命令、结果和未验证项
- 真实教务验证范围（仅合成样本时请注明）

详见 [学校适配指南](../../docs/contributing-school.md)。
