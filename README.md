# 农机投保页面（开发中）

本地落库和流程测试请参考 [本地测试与数据库查看](docs/本地测试与数据库查看.md)。其中的启动脚本会显式启用模拟上游与本机 H2 控制台，并使用独立的持久化测试库；应用默认配置仍关闭这些功能。

依据 `docs/原型.html` 和设计方案建设。当前实现产品首页、个人/企业客户抽屉、授权演示查询成功后回填、自行填写入口、一页式投保表单、多个被保人、发票、方案责任与后端保费快照。界面复用原型样式和头图，方案与责任通过接口加载；条款和产品信息均为示例，不可用于真实销售。

## 运行（开发环境）

需要 JDK 21、Maven、Node.js 及 npm，具体版本应根据 Windows Server 2016 支持情况核对。默认所有外部集成关闭，不会伪造短信、核保或支付成功。开发演示可显式打开 `DEMO_ENABLED=true`，并只使用虚构数据：

```powershell
cd backend
$env:DEMO_ENABLED='true'
mvn spring-boot:run
```

另开终端：

```powershell
cd frontend
npm install
npm run dev
```

打开 `http://127.0.0.1:5173/?productId=1&typeId=1` 可测试自行填写；加上 `&token=demo-authorized` 可测试模拟客户回填。演示 token 仅供本机测试，不代表真实加密链接。授权演示入口的证件号填 `FAIL` 可模拟查询失败并停留首页。用户身份、产品和责任均是示例。当前 H2 存储位于 `backend/data`，MySQL 可通过 `DB_URL`、`DB_USER`、`DB_PASSWORD` 配置。请勿输入真实客户资料。

链接也可带 `contractNo` 和 `name`（需 URL 编码），例如 `?productId=1&typeId=1&contractNo=LEASE-123&name=Alice`。两项须同时提供。点击投保后，后端先通过客户查询网关核验合同及客户信息，查询成功才创建订单并回显合同号；失败则停留首页。真实上游查询接口尚未接入，默认拒绝；开启演示模式时仅模拟查询，不代表真实校验，合同号、姓名或证件号填 `FAIL` 可测试无匹配记录。页面接收成功后会从地址栏移除这些参数；它们仍可能在首次访问时被服务器、代理或浏览器记录，真实客户信息应使用经确认的安全授权协议传递。

当前工作区已准备好便携开发工具和依赖；重启时可在两个 PowerShell 窗口分别运行 `powershell -ExecutionPolicy Bypass -File .\scripts\start-backend.ps1` 和 `powershell -ExecutionPolicy Bypass -File .\scripts\start-frontend.ps1`。这些脚本是本机演示用途，不是 Windows Server 生产部署脚本；关闭对应窗口会停止服务。授权演示链接的 token 会在页面加载后从地址栏移除，刷新时需重新打开完整链接。

运行前端 `npm run build` 会生成后端静态资源；重新构建后端即可同源访问。生产环境应使用迁移工具管理表及脚本、关闭 demo 并完成安全和接口改造。请勿在未完成下列项目之前部署上线。

## 待完成与限制

- 尚未获得真实链接校验/解密、客户查询、短信、核保、支付跳转、出单回调、批改及文件接口协议。接口默认拒绝，不能真实投保。仅有产品 ID 和类型的链接无法识别历史订单；欢迎提示中的新订单判断目前仅用于演示。
- 现阶段支持在本地演示模式下模拟出单并查看保单；真实支付返回、真实出单回调、电子文件、身份核验、订单恢复、补偿及跨订单唯一性尚未实现。
- 数据库当前以明文保存用于开发演示的客户和合同数据，尚未完成敏感数据加密、受控检索、权限审计、限流、CSRF 和部署安全；禁止使用真实客户数据，不能用于生产。
- 产品展示、条款、价格及演示身份均是测试数据；不能依据原型内示例内容对外承诺真实保障或费率。
- `schema.sql` 是开发结构，并非经过生产数据迁移验证的正式建表脚本；上线前需按实际 MySQL 版本、加密策略和接口完成迁移设计及验证。
- 产品 `detail` 中的 `documents`、产品类型 `detail` 中的 `feature`、`flow` 和 `faq` 为演示配置；产品附件链接指向占位文件。旧的 `product.detail.typeContent` 会在启动时仅复制到尚未配置的对应产品类型，不覆盖已有类型内容或删除原数据。MySQL 存量库需先备份并执行 `backend/migrations/mysql/001_product_type_detail.sql`；现有通用初始化脚本含 H2 语法，不能直接当作 MySQL 生产迁移脚本。授权演示回填的只读快照保存在数据库并由服务端校验，正式系统仍须接入可信的下游数据及订单授权机制。

首页提交时，授权入口先执行模拟客户查询，成功后在事务内创建订单、客户、方案及发票；查询失败不会建单。未授权入口跳过客户查询。成功后跳转 `/m/order/apply?orderId=...`，录入页通过同一浏览器会话读取订单，刷新可回显已保存数据和首页所选方案；切换方案后需保存才会持久化。会话失效或更换浏览器后不能仅凭订单 ID 访问。当前请求 ID 仅用于同一会话中最近一次请求的重试，正式环境仍需实现持久化幂等和身份认证。

H2 开发库启动时自动补充 `insurance_order.entry_mode`、`order_customer.source_snapshot`。MySQL 存量库应先备份、核对后执行 `backend/migrations/mysql/002_order_entry_fields.sql`；旧订单的入口模式和可信快照无法自动推断，需按业务核实。

确认投保通过单次 `POST /api/v1/orders/{id}/underwriting` 提交，先校验验证码，再保存本次资料并调用核保，成功后记录返回数据并进入待支付状态。`order_customer.detail` 同时保存联系信息和保障信息；`insurance_order.extra` 保存可持久化的上游返回，验证码不入库。开发 H2 启动时自动增加 `extra`，MySQL 存量库先备份、核对后执行 `backend/migrations/mysql/003_order_extra.sql`。真实短信和核保网关尚未接入；本地测试脚本启用模拟核保与模拟出单，生成带模拟标识的保单和文本文件，不会发生真实支付或承保。对上游超时等不确定结果会阻止重复投保；真实回调的认证、协议、幂等、状态查询、补偿、超时恢复和收银台域名白名单需按双方协议实现后上线。


## Local ID migration

Product types, plans and coverages use auto-generated BIGINT IDs for references; their former string identifiers are retained in the unique `code` column. Policies and endorsements also use generated BIGINT IDs. Both order timestamps are stored as `yyyy-MM-dd HH:mm:ss` strings. The local H2 migration utility in `scripts/MigrateLocalH2.java` only accepts a source with no orders or policies, and copies product configuration to a new database. The MySQL `000_test_empty_schema.sql` describes a fresh database only; existing MySQL installations require a separately tested migration.

### ??????

- ?????`/m/product/detail?productId=1&typeId=1`
- ???????`/m/order/apply?orderId=...`
- ?????`/m/order/payment-success?orderId=...&contractNo=...`
- ?????`/m/policy/detail?orderId=...&contractNo=...`

??????`/apply`?`/payment-success` ? `/policy` ??????????????????????????????????????????????????????????????`/demo-document.html` ??????????????????
