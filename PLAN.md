# 切片 2：收入（earnings）计划（修订版，拆成 2a / 2b）

## Context
BRIEF 里程碑 ~2026-12-10「Slice 1–2: login + earnings，Done when: Creator sees own earnings in app」。核心路径第 2 步（管理员记录收入）和第 3 步（创作者看自己的收入）。没有管理员页面（用户决定），管理员只用 API 记录收入。

开工前状态（2026-12-06 本会话实测，与 HANDOFF 一致）：`./mvnw -B verify` exit 0，45 tests，0 failures，0 errors，0 行 "generated security password"；`flutter analyze` 无问题，`flutter test` 22 passed；生产 health 200，`/api/me` 无令牌 401 `UNAUTHENTICATED`，`Bearer garbage` 401 `TOKEN_INVALID`。PR 1–3 已合并；本地 `main` 停在 4efb8a8，需 `git switch main && git pull`。

## 已核实的代码事实（计划据此写）
| 事实 | 出处 / 证据 |
| --- | --- |
| `ClockConfig` 是 `Clock.systemUTC()`；测试用 `Clock.fixed(2026-01-15T10:00:00Z, UTC)` | `config/ClockConfig.java`，`TestAuthConfiguration.java:26-31` |
| `UserService.syncFromToken` 没有 `@Transactional`；`spring.jpa.open-in-view=false`；所以 `saveAndFlush` 在自己的事务里，冲突后的 `findByFirebaseUid` 在新事务里 | `user/UserService.java:43-59`，`application.properties:14` |
| `users` 表显式 `utf8mb4_bin`（区分大小写）；MySQL 8.4 服务器默认 `utf8mb4_0900_ai_ci`（不区分） | `V1__create_users.sql:12` |
| `spring-boot-starter-validation` 已在依赖里 → 不需要加新依赖 | `backend/pom.xml:51` |
| Boot 4.2 的 JsonMapper（Jackson 3.1.8）默认：数字 `12.5`、`12`、`true`、`1e3` 都被收成 String；未知字段被忽略；`"5"` 被收成 Long；`5.5` 被**截断成 5**；`-1`、`null` 收下；尾随垃圾被拒 | 临时探针 `JacksonProbe.java`（scratchpad，非项目代码）实测输出 |
| 同一 JsonMapper 加上「关闭标量强制转换」后：上述 `12.5`/`12`/`true`/未知字段/`"5"`/`5.5`/`5.0`/`reference:7` 全部被拒；`-1`、`null`、重复键仍被收下（需 Bean Validation 和重复键检测） | 临时探针 `StrictProbe.java` 实测输出 |
| 路径变体实测（`spring-boot:test-run`，端口 18080，见下表） | 本会话 curl 输出 |
| Boot 4.2 把服务端和客户端的消息转换器分开配置：`ServerHttpMessageConvertersCustomizer`（只作用于 MVC 入站/出站）和 `ClientHttpMessageConvertersCustomizer`（RestClient）；`HttpMessageConverters.Builder.withJsonConverter(...)`；`JsonMapper.rebuild()` 可复制 Boot 配置好的 mapper | `javap` 读 `spring-boot-http-converter` / `spring-web` 7 的 jar |
| 时间戳：`spring.jpa.properties.hibernate.jdbc.time_zone=UTC` 已设；本机 JVM 是 +08:00（服务日志），`UserServiceTest` 断言 `createdAt == 2026-01-01T00:00:00Z` 已通过 → TIMESTAMP(6) 往返不偏 8 小时。沿用，不改 | `application.properties:15-16`，`UserServiceTest.java:116-117` |
| **`?creatorId=abc` 会变成 500**：`MethodArgumentTypeMismatchException` 继承 `TypeMismatchException → PropertyAccessException → BeansException`，**不实现 `ErrorResponse`**，所以 `ApiExceptionHandler.unexpected` 走到 500 `INTERNAL_ERROR` 分支（切片 1 没有带类型参数的接口，所以没暴露） | `javap` 类层次；`ApiExceptionHandler.java:29-40` |

路径变体实测（`GET`，creator / admin 的状态码）：

| 路径 | creator | admin | 谁拒绝的、响应体 |
| --- | --- | --- | --- |
| `/api/admin/users` | 403 | 200 | 正常 |
| `/API/admin/users` | 403 | 403 | 不在 `/api/**` → `denyAll`，我们的 FORBIDDEN 体 |
| `/api/ADMIN/users` | 404 | 404 | 无此处理器，我们的 NOT_FOUND 体 |
| `/api/admin/users/`（尾斜杠） | 403 | 404 | creator 被规则拦；admin 无处理器 |
| `/api/admin/users.json` | 403 | 404 | 同上 |
| `/api%2Fadmin%2Fusers`、`/api/admin%2Fusers`、`/api/me%2F` | 400 | 400 | **Tomcat** 拒绝，HTML 体（不是我们的错误形状） |
| `/api/./admin/users`、`//api/admin/users`、`;x=y` | 400 | 400 | **Spring Security 防火墙**拒绝，Spring 默认 JSON 体（不是我们的形状） |
| `/api/%61dmin/users` | 403 | 200 | 解码后就是正常路径 |

→ 没有越权；但两类 400 的响应体不是统一错误形状（切片 1 已存在）。**用户决定：不在 2a 修，记入 HANDOFF 已知问题。**

## 业务规则（✔ = 用户已确认）
1. 只有 ADMIN 能新增收入。目标创作者用 `users.id`（来自 `GET /api/admin/users`），绝不按邮箱匹配。目标必须存在，且其 `firebase_uid` 当前不在 `ADMIN_FIREBASE_UIDS`（用 `UserService.roleFor`）→ 否则 422 `CREATOR_NOT_FOUND`。创作者必须先登录过一次。
2. ✔ 金额：只收 JSON **字符串**，正则 `^(0|[1-9]\d{0,6})(\.\d{1,2})?$`，且 `> 0`、`<= 1000000.00`；`"0"`、`"-1"`、`"1.005"`、`"1,50"`、`"1e3"`、`" 1"` → 400 `VALIDATION_FAILED`（`field: amount`，不回显值）；JSON 数字/布尔 → 400 `BAD_REQUEST`（反序列化阶段拒绝）。存 `DECIMAL(19,2)`（`setScale(2)` 不舍入，因为正则已保证 ≤2 位），返回字符串 `"12.50"`。
3. ✔ 币种：只收 `"USD"`（大小写敏感），否则 400 `VALIDATION_FAILED`。
4. ✔ 期间：`period` = `YYYY-MM`，正则 `^\d{4}-(0[1-9]|1[0-2])$`（`2026-13`、`2026-00`、`2026-1` → 400）；最早 `2020-01`（理由：演示项目，早于此的数据视为输入错误；写成一个常量）；✔ 不能晚于 **UTC** 当前月 = `YearMonth.now(clock)`，`clock` 来自现有 `ClockConfig`（UTC，不改）。
5. ✔ reference：必填，`^[A-Za-z0-9._-]{1,64}$`，**区分大小写**；列用 `utf8mb4_bin`（迁移里显式写在列和表上，和 V1 一致），`Nov-A` 与 `nov-a` 是两条不同收入。
6. ✔ 幂等「内容相同」= 以下字段全部相等：`creatorId`、`period`、`amount`（`BigDecimal.compareTo == 0`，所以 `"12.5"` 与 `"12.50"` 算同一请求）、`currency`、`note`（规范化后 `Objects.equals`，null 与 null 相等）。同 reference 同内容 → 200 返回原记录；任一不同 → 409 `EARNING_CONFLICT`。唯一键是 `(creator_id, reference)`，所以同 reference 给不同创作者是两条独立收入。
7. note：可选；去首尾空白；去完为空串 → 存 null；按 Unicode 码点计数（`codePointCount`，与 MySQL utf8mb4 的 `VARCHAR(200)` 字符数一致）≤ 200，超长 → 400；含控制字符（`Character.isISOControl`）→ 400。
8. totals：`{ "unpaid": "0.00", "paid": "0.00", "currency": "USD" }`——没有收入时也是字符串 `"0.00"`，不返回 null（理由：客户端不用处理空值；只有 USD 一种币种）。
9. 请求体：未知字段 → 400 `BAD_REQUEST`；重复键 → 400；`creatorId` 为字符串 `"5"`、小数 `5.5`/`5.0`、布尔 → 400 `BAD_REQUEST`；`creatorId` 缺失/null/0/负数 → 400 `VALIDATION_FAILED`；正数但不存在或是 admin → 422 `CREATOR_NOT_FOUND`。
10. 新收入状态 `UNPAID`；本切片不提供修改/删除。
11. 创作者只能读自己的：`creator_id` 只取自 `AuthenticatedUser.id()`；query、body、`X-*` 头都忽略。

## 关键技术决定
- **拒绝 JSON 数字金额：关闭标量强制转换，且只作用于入站请求（用户选定方案一）**。
  - 做法：`config/StrictRequestJsonConfig.java` 声明一个 `ServerHttpMessageConvertersCustomizer` bean（`@Order(Ordered.LOWEST_PRECEDENCE)`，排在 Boot 自己的定制之后），用 `builder.withJsonConverter(new JacksonJsonHttpMessageConverter(strict))`，其中 `strict = bootJsonMapper.rebuild()` 再加：`FAIL_ON_UNKNOWN_PROPERTIES` 开、`ACCEPT_FLOAT_AS_INT` 关、`StreamReadFeature.STRICT_DUPLICATE_DETECTION` 开、Textual 拒绝 Integer/Float/Boolean 输入、Integer 拒绝 String/Float 输入。
  - **不改** Boot 的全局 `JsonMapper` bean，也不碰 `ClientHttpMessageConvertersCustomizer`：将来 `RestClient` 调 PayPal 时用 Boot 默认（宽松）的 mapper，PayPal 新增字段不会让响应解析失败。
  - 严格配置只影响反序列化；MVC 写出响应用的是同一个转换器，但序列化行为与 `rebuild()` 前相同（测试里比对 `/api/me` 响应字节不变）。
  - 理由：方案已用探针实测（严格设置有效）；影响范围最小；一处配置覆盖所有入站请求体（包括 `5.5`→`5` 截断）；不加依赖；比每字段自定义反序列化器或手写 `JsonNode` 类型检查代码少、不易漏。
  - **证明测试** `JsonStrictnessScopeTest`：(a) MVC：`POST /api/admin/earnings` 带 `amount: 12.5` / 未知字段 → 400；(b) 应用上下文里的 `JsonMapper` bean 解析 `{"known":1,"unknown":2}` 到只有 `known` 的 record → 成功；(c) 用 Boot 的 `RestClient.Builder` + `MockRestServiceServer` 返回含未知字段的 JSON → 解析成功。(a) 证明入站严格，(b)(c) 证明出站宽松。
  - `CLAUDE.md` 约定加一行：「入站请求体严格（只在 MVC 服务端转换器）；调外部 API 用 Boot 默认 mapper，不要把严格 mapper 注册成全局 bean」。切片 4 计划引用这一条。
- 校验错误：`@Valid` + Bean Validation（`@NotNull`、`@Positive` 等）+ 正则；`MethodArgumentNotValidException` → 400 `VALIDATION_FAILED`，响应体加 `field`（只给字段名，不给值）。`HttpMessageNotReadableException` 保持现有 400 `BAD_REQUEST`（`ApiExceptionHandler` 已处理）。
- **查询参数类型错误**：`ApiExceptionHandler` 加 `@ExceptionHandler(MethodArgumentTypeMismatchException.class)` → 400 `BAD_REQUEST`（固定消息，不回显值）；测试 `GET /api/admin/earnings?creatorId=abc` / `?creatorId=1.5` → 400 标准体，日志里没有 "Unhandled"。守卫移除：去掉这个处理器 → 测试看到 500。
- 时间戳：沿用 `hibernate.jdbc.time_zone=UTC`；`EarningApiTest` 断言 `createdAt` 等于固定 Clock 的 Instant（与 `UserServiceTest` 同样的往返检查）。
- **并发与事务**：`EarningService.create` **不加** `@Transactional`（与 `UserService.syncFromToken` 同一模式）：
  1. 查 `(creator_id, reference)`，有 → 比较内容 → 200 或 409；
  2. 没有 → `saveAndFlush`（自己的事务）→ 201；
  3. 唯一键冲突 `DataIntegrityViolationException` → 在**新事务**里重读（MySQL 默认 REPEATABLE READ，同一事务的快照看不到对方刚提交的行；不在同一事务里所以没有这个问题）→ 比较内容 → 200 或 409；
  4. 死锁 / 锁等待超时（Spring 翻译为 `PessimisticLockingFailureException`，含 `CannotAcquireLockException`）→ **整个 create 重试一次**（安全：插入已回滚，唯一键保证不会重复）；再失败 → 503 `SERVICE_UNAVAILABLE`，只记录异常类名。
  5. 其他数据库异常 → 503 `SERVICE_UNAVAILABLE`。
- `version` 列留到切片 3（状态开始变化时）再加。

## 数据层
`V2__create_earnings.sql`（新表，非破坏性）：
```sql
CREATE TABLE earnings (
  id BIGINT NOT NULL AUTO_INCREMENT,
  creator_id BIGINT NOT NULL,
  reference VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  period CHAR(7) NOT NULL,
  amount DECIMAL(19,2) NOT NULL,
  currency CHAR(3) NOT NULL,
  status VARCHAR(16) NOT NULL,
  note VARCHAR(200) NULL,
  created_by BIGINT NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT uk_earnings_creator_reference UNIQUE (creator_id, reference),
  CONSTRAINT fk_earnings_creator FOREIGN KEY (creator_id) REFERENCES users (id),
  CONSTRAINT fk_earnings_created_by FOREIGN KEY (created_by) REFERENCES users (id),
  CONSTRAINT ck_earnings_amount_positive CHECK (amount > 0),
  INDEX ix_earnings_creator_period (creator_id, period)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
```

## 接口契约
| Route | Auth | 成功 | 错误 |
| --- | --- | --- | --- |
| `POST /api/admin/earnings` `{creatorId, reference, period, amount, currency, note?}` | ADMIN | 201 新建 / 200 幂等重放，body = AdminEarningView | 400 BAD_REQUEST / VALIDATION_FAILED，409 EARNING_CONFLICT，422 CREATOR_NOT_FOUND，401/403/503 同切片 1 |
| `GET /api/admin/earnings?creatorId=` | ADMIN | `{items:[AdminEarningView]}`，可选按创作者过滤 | 400，401/403 |
| `GET /api/me/earnings` | 已登录 | `{items:[{id, period, amount, currency, status, note, createdAt}], totals:{unpaid, paid, currency}}`，按 period desc、id desc | 401/503 |

AdminEarningView 多 `creatorId, reference`；创作者视图不含 `createdBy`。不分页（MVP，写进已知限制）。新错误码加进 `ErrorCode`：`VALIDATION_FAILED`(400)、`EARNING_CONFLICT`(409)、`CREATOR_NOT_FOUND`(422)。

---

## 段 2a：后端 + 迁移 + 文档 + 守卫移除证明 → 一个 PR
分支 `feat/slice-2a-earnings-api`，从最新 `main` 开。

### 文件
- `backend/src/main/resources/db/migration/V2__create_earnings.sql`
- `backend/src/main/java/dev/payday/earning/{Earning,EarningStatus,EarningRepository,EarningService,AdminEarningController,MyEarningsController,CreateEarningRequest}.java`
- `backend/src/main/java/dev/payday/config/StrictRequestJsonConfig.java`
- `backend/src/main/java/dev/payday/error/{ErrorCode,ApiError,ApiExceptionHandler}.java`（新码、`field`、校验异常、查询参数类型错误）

### 2a 内部顺序（每步结束：`./mvnw -B verify` 全绿 + commit 到分支 + 更新 `docs/HANDOFF.md`「进行中：第 N 步已完成，命令输出；下一步：第 N+1 步」= 换会话的断点）
1. ✔ **迁移 + 实体 + 服务 + 正常路径**：V2、`Earning*`、`EarningService.create`（查→插→冲突重读）、两个 controller；测试：创建 201、重放 200、`12.5`/`12.50` 同一请求、改字段 409、我的列表、totals `"0.00"`、`createdAt` 往返。
2. ✔ **校验 + 入站严格 JSON + 错误码**（(c) 移到切片 3，见 DECISIONS 第 7 条）：`StrictRequestJsonConfig`（先写 `JsonStrictnessScopeTest` 的 (a)，在加配置前看到它失败）、Bean Validation、`VALIDATION_FAILED`/`EARNING_CONFLICT`/`CREATOR_NOT_FOUND`、`MethodArgumentTypeMismatchException` 处理；测试：金额/币种/period/时区边界/reference/note/请求体/`?creatorId=abc` 全部用例 + `JsonStrictnessScopeTest` (b)(c)。
3. ✔ **并发、死锁重试、数据库宕机**：并发测试（20 轮）、`CannotAcquireLockException` 重试一次再 503、插入时宕机 503。
4. ✔ **IDOR + 权限 + 路径变体**：IDOR 用例、creator 403、移出 allowlist 403；路径变体只留新路由的 3 条代表（`SecurityConfig` 未改，切片 1 已全量覆盖并本会话实测过）：`/API/admin/earnings` → 403，creator `/api/admin/earnings/` → 403，`/api/admin%2Fearnings` → 400。
5. ✔（守卫移除、文档、DECISIONS；review 和 PR 见 HANDOFF）**守卫移除证明 + 文档 + DECISIONS**：守卫移除表、全部文档、`harness-review`、PR。

**时间兜底**：里程碑 12-10。如果 **12-09** 2a 还没合并：先保住「创作者能在 App 里看到收入」——把已完成的第 1–4 步（至少 1、2、4：正常路径、校验、IDOR）开 PR 合并，2b 开工；剩下的（第 3 步未完部分、守卫移除、文档补全）作为紧接着的 PR 补上，并在 HANDOFF 已知问题里写明哪些还没证明。守卫移除不砍，只推后。
- 复用：`AuthenticatedUser`、`UserService.roleFor`、`UserRepository`、`ClockConfig`、`ApiError.write`、`SecurityConfig` 的 `/api/admin/**` 规则（不改）

### 测试（先写测试；Testcontainers MySQL + 假 verifier + 固定 Clock）
- **先写现状测试**：`JsonStrictnessScopeTest` (a)——在加 `StrictRequestJsonConfig` 前运行，看到 `amount: 12.5` 被收下（断言 400 失败），加配置后通过；(b)(c) 证明出站宽松。
- `EarningApiTest`：
  - 创建 201；重放 200 同 id；`"12.5"` 后再发 `"12.50"` → 200 同 id；改金额 / period / currency / note（含 null↔"x"）→ 409；同 reference 不同创作者 → 两条 201。
  - 金额边界：`"0"`、`"-1"`、`"1.005"`、`"1,50"`、`"1e3"`、`" 1"`、`"1000000.01"` → 400 VALIDATION_FAILED；`"1000000.00"`、`"0.01"` → 201；JSON 数字 `12.5`、`12`、`true` → 400 BAD_REQUEST。
  - 币种 `"usd"`、`"EUR"` → 400。
  - period：`2026-13`、`2026-00`、`2026-1`、`2019-12` → 400；`2020-01` → 201。
  - **时区边界**：固定 Clock `2026-01-31T23:59:59.999999999Z` → period `2026-01` 允许、`2026-02` 拒绝；`2026-02-01T00:00:00Z` → `2026-02` 允许、`2026-03` 拒绝。
  - reference：`Nov-A` 和 `nov-a` → 两条 201（区分大小写）；`a b`、`a/b`、65 字符、空串 → 400；64 字符 → 201。
  - note：`"  x  "` 存成 `"x"`；`"   "` 存成 null；200 个 emoji（码点）→ 201；201 个 → 400；含 `\u0000` → 400。
  - 请求体：未知字段、重复键、`creatorId` 为 `"5"`/`5.5`/`5.0` → 400 BAD_REQUEST；缺失/0/-1 → 400 VALIDATION_FAILED；不存在 / 是 admin → 422。
  - 权限：creator 调 POST/GET admin → 403；未登录 401；admin 移出 allowlist 后调用 → 403。
  - 路径变体：只留新路由 3 条代表（见 2a 第 4 步），写死实测预期码，且响应体不含收入数据。
- IDOR（`MyEarningsApiTest`）：A 只看到自己的；`?creatorId=B`、`X-User-Id`、`X-Firebase-Uid` 被忽略；totals 只算自己的；无收入 → `items: []`、totals `"0.00"`。
- 并发（`EarningServiceConcurrencyTest`，两个线程 + `CountDownLatch` 同时出发，重复 20 轮）：同一请求 → 表中 1 行，两边同一 id，一个 201 一个 200；同 reference 不同金额 → 1 行 + 一个 409。
- 死锁/锁等待：用 Mockito spy 让 `saveAndFlush` 第一次抛 `CannotAcquireLockException` → 重试成功 201；连续两次 → 503，日志只有类名。
- 数据库宕机（沿用 `DatabaseDownTest` 模式）：插入时 → 503 `SERVICE_UNAVAILABLE` 标准体。
- 丢失回复后重试 = 重放测试（同一请求发两次）。

### 守卫移除证明（每次：备份文件 → 去掉一个守卫 → 看对应测试失败 → 从备份恢复 → `touch` → 核对 hash；不用 git 恢复）
| 守卫 | 预期失败的测试 |
| --- | --- |
| `StrictRequestJsonConfig` 整体 | `JsonStrictnessScopeTest` (a)、`EarningApiTest` 的数字金额/`5.5` 用例 |
| 严格 mapper 改注册成全局 `JsonMapper` bean（反向守卫：证明作用域） | `JsonStrictnessScopeTest` (b)(c) |
| `MethodArgumentTypeMismatchException` 处理器 | `?creatorId=abc` 用例（变成 500） |
| 唯一键冲突后的重读 | 并发测试 |
| 死锁重试一次 | 死锁测试 |
| `creator_id` 取自 token（改成取 query） | IDOR 测试 |
| admin 目标检查 | 422 用例 |
| 金额正则 / 上限 | 金额边界 |
| 币种检查 | 币种用例 |
| period 不晚于 UTC 当前月 | 时区边界 |
| note 参与比较 | 改 note → 409 用例 |
| reference 列 `utf8mb4_bin`（改成 `_ai_ci`，用一个临时 V2 副本） | 大小写用例 |

**结果（2026-12-09 实测，17/17 证明；M16、M17 是 review 后补的）**：脚本 `guard_removal.py`（会话 scratchpad，不入库）每次只改一处 → 跑指定测试 → 从备份恢复 → `touch` → sha256 与改前一致（7 个文件全部 OK，`git status` 只有文档改动）。全部没有编译错误。

| # | 去掉的守卫 | 失败的测试（原因） |
| --- | --- | --- |
| M01 | `StrictRequestJsonConfig` 整体（去掉 `@Configuration`） | `JsonStrictnessScopeTest` (a) 两个、`EarningApiTest.badRequestBodiesAreRejectedAsBadRequest`（400 → 201） |
| M02 | 反向：`JsonMapperBuilderCustomizer` 让全局 mapper 拒绝未知字段 | `JsonStrictnessScopeTest.theGlobalJsonMapperBeanStaysLenient`（`UnrecognizedPropertyException`）。(c) 移到切片 3 |
| M03 | `MethodArgumentTypeMismatchException` 处理器 | `aNonNumericQueryParameterIsABadRequestNotAServerError`（400 → 500） |
| M04 | 唯一键冲突后的重读（改成直接抛出） | `EarningServiceConcurrencyTest` 两个 |
| M05 | 锁冲突重试一次 | `oneLockConflictOnInsertIsRetriedOnceAndTheEarningIsCreated`（201 → 503） |
| M06 | 503 映射里的 `TransactionException`（额外加的一行） | `connectionThatCannotBeOpenedForTheInsertIsA503` |
| M07 | `creator_id` 改成取 query `creatorId` | `MyEarningsApiTest` 两个 |
| M08 | `creator_id` 改成取 `X-User-Id` 头（额外加的一行） | `MyEarningsApiTest` 两个 |
| M09 | admin 目标检查 | `unknownCreatorAndAdminTargetAreRejectedWith422`（422 → 201） |
| M10 | 金额正则放宽成 `-?\d+(\.\d+)?` | `badAmountsAreRejectedWithTheFieldNameButNotTheValue`（400 → 500） |
| M11 | 金额上限 | 同上 |
| M12 | 币种只收 `USD`（放宽成任意 3 个字母） | `onlyUppercaseUsdIsAccepted` |
| M13 | period 不晚于 UTC 当前月 | `EarningPeriodClockTest` 两个、`badPeriodsAreRejectedAndTheEarliestIsAccepted` |
| M14 | note 参与幂等比较 | `sameReferenceWithDifferentContentIsAConflictAndChangesNothing`（409 → 200） |
| M15 | reference 列 `utf8mb4_bin` → `utf8mb4_0900_ai_ci` | `referenceIsCaseSensitiveAndLimitedToTheAllowedCharacters`（201 → 200） |
| M16 | 读接口的数据库不可用 → 503 处理器（review R1） | `creatorListIsA503WhenTheDatabaseFails`、`adminListIsA503WhenNoConnectionCanBeOpened`（503 → 500） |
| M17 | 严格转换器同时改了输出（加 `INDENT_OUTPUT`）（review R5） | `responsesAreWrittenExactlyAsTheGlobalMapperWritesThem`（字节不同） |

### 文档（同一个 PR）
`PLAN.md`（覆盖为切片 2，2a 打勾）、`docs/DATA_MODEL.md`（earnings 列、唯一键、幂等定义）、`docs/SECURITY.md`（IDOR、重放、数字强制转换、路径变体行 + 测试名）、`docs/DESIGN.md`（My earnings 屏状态）、`README.md`（新 API + curl 示例）、`CLAUDE.md` 约定（请求体严格模式）、`docs/HANDOFF.md`、`docs/DECISIONS.md`（见最后一节）。

### 完成标准与验证命令
1. `cd backend && ./mvnw -B verify; echo "exit=$?"` → exit 0；报告测试总数（45 + 新增），列出全部 FAIL/ERROR 行（应为空）。
2. 守卫移除表全部有实际失败输出。
3. `harness-review`：每条问题修掉，或附通过的测试命令和输出关闭。
4. 一个 PR（合并时 squash 成一个 commit）→ CI 绿；合并由用户做。
5. 合并后：curl 生产 `/api/me/earnings` 无令牌 → 401 `UNAUTHENTICATED`；请用户看 Railway 部署记录确认是新部署、Flyway V2 已执行（我不从配置推断）。
6. 更新 `docs/HANDOFF.md`：已完成 + 命令输出、进行中、下一步、已知问题（含错误形状不统一、生产仍未用有效令牌测过）、关键决定及理由。

---

## 段 2b：Flutter 收入列表 + 测试 → 一个 PR
**开工前**：读 `docs/HANDOFF.md`；`gh pr view <2a PR> --json state,mergedAt` 确认 2a 已合并；`git switch main && git pull`；重跑 `flutter analyze && flutter test`（22 passed）。没合并就停下。分支 `feat/slice-2b-earnings-mobile`。

### 文件
- `mobile/lib/api/api_client.dart`：`Future<MyEarnings> myEarnings()`，`Earning`、`MyEarnings` 模型；金额、totals 保持字符串，不转 double；复用 `_getJson` 和 401/刷新逻辑。
- `mobile/lib/screens/earnings_list.dart`（新）+ `home_screen.dart`：CREATOR 在身份信息下方显示列表：骨架加载、空状态 "No earnings yet"、错误 retry banner（DESIGN.md）；显示 `USD 12.50`、期间、状态；ADMIN 只显示一句说明，不加管理页面。
- 不加新依赖（不引入 intl；金额字符串原样显示）。

### 测试
- `api_client_test.dart`：正常解析；形状错误 → BAD_RESPONSE；金额是数字而不是字符串 → BAD_RESPONSE；401 → 登出。
- `widget_test.dart`：列表、空状态、错误 + Retry、admin 不显示列表、金额原样显示。
- 守卫移除：去掉「金额必须是字符串」检查 → 对应测试失败，备份恢复。

### 完成标准与验证命令
1. `cd mobile && flutter analyze; echo "exit=$?"` → No issues；`flutter test; echo "exit=$?"` → All passed（22 + 新增）。
2. `ecc:flutter-review` 或 `harness-review`（身份/个人数据路径：只显示自己的数据）。
3. 一个 PR（合并时 squash 成一个 commit）→ CI 绿；合并由用户做。
4. 用户在模拟器或真机上看一次列表（真机全流程测试按用户决定仍可延后）。
5. 更新 `docs/HANDOFF.md`（同 2a 的五项）。

---

## 最后：`docs/DECISIONS.md`（新建，在 2a 的 PR 里）
逐条追加本次决定，格式「日期 · 决定 · 理由 · 证据/出处」：
1. 管理员只用 API 记录收入，按 `users.id` 指定创作者，从不按邮箱。
2. 金额只收字符串、仅 USD、上限 1,000,000.00、不舍入（用户确认）。
3. period 为 `YYYY-MM`，最早 2020-01，不晚于 **UTC** 当前月（用户确认 UTC，与 ClockConfig 一致）。
4. reference `[A-Za-z0-9._-]{1,64}`，区分大小写，`utf8mb4_bin`（用户确认）。
5. 幂等比较字段含 note；金额按数值比较，`12.5 == 12.50`（用户确认 note 参与）。
6. 关闭标量强制转换，只装在 MVC 服务端转换器（`ServerHttpMessageConvertersCustomizer`），全局 `JsonMapper` 和 RestClient 保持宽松（用户选定，理由：影响最小，PayPal 响应多字段不会线上失败）；不用自定义反序列化器或 JsonNode（探针实测为证）。
6b. `?creatorId=abc` 在切片 1 的处理器下会是 500，2a 加显式处理器改为 400（`javap` 类层次为证）。
6c. TIMESTAMP 时区沿用 `hibernate.jdbc.time_zone=UTC`（已有往返测试为证）。
6d. 2a 分 5 步，每步可跑通并更新 HANDOFF；12-09 未合并则先保住「创作者看到收入」，守卫移除推后不砍。
7. 冲突后在新事务重读；死锁/锁等待重试一次再 503。
8. totals 空时为 `"0.00"`；note 规范化规则。
9. 路径变体的 400 响应体不统一：记录不修（用户决定），列入 HANDOFF 已知问题。
10. 切片 2 拆成 2a（后端）/ 2b（Flutter）两个 PR。
