# 商城店铺开通与经营就绪

## 适用角色

已有商家的运营身份取得商家级 `STORE_OPENING` 专项授权后，可在商家后台发起和跟进申请。运营也可从「店铺管理」或中央「商家与门店」代办。本轮提交人以外的授权运营人员进行审核。品牌及真实渠道的资质和协议按各权威流程办理。

## 操作和接口契约

1. 创建草稿时选择所属商家、经营主体和平台末级经营类目。店铺编号留空时自动生成；具备开店权限而缺少商家目录权限的中央员工可填写已知商家编号。
2. 提交当前版本并填写受控资料系统中的资质材料编号。审核人从队列核验材料，记录审核通过、退回补件或驳回。退回后可补正并再次提交，驳回保留终态和理由。
3. 审核通过后确认开店。系统读取当前已批准的决定，并复核商家、类目和版本。可用店铺进入买家目录。开店资料和审计保留提交与决定轨迹。
4. 在开店资料的「经营就绪检查」核对商品经营授权、上架规格、同一上架规格的可售库存、支付和签收实绩。沙箱实绩与真实渠道分开显示。中央授权与当前渠道联调另有权威核对入口。

| HTTP | 请求与结果 |
| --- | --- |
| `GET /v1/admin/store-opening-categories` | 返回可选末级类目及完整路径。 |
| `GET /v1/admin/store-openings` | 按 `after, limit` 查询待审核申请。 |
| `POST /v1/admin/store-openings` | `storeId?, merchantId, name, subjectType, categoryCode` 建立 `PENDING_OPEN` 草稿。 |
| `GET /v1/admin/store-openings/{storeId}` | 返回资料、版本、申请阶段、提交、审核决定与启用信息。 |
| `POST /v1/admin/store-openings/{storeId}/revise` | `expectedVersion, name, subjectType, categoryCode` 补正可编辑资料。 |
| `POST /v1/admin/store-openings/{storeId}/submit` | `expectedVersion, evidenceReference` 提交当前申请版本。 |
| `POST /v1/admin/store-openings/{storeId}/review` | `expectedVersion, decision, reason` 写入审核。决定为 `APPROVE`、`RETURN` 或 `REJECT`。 |
| `POST /v1/admin/store-openings/{storeId}/open` | `expectedVersion` 启用已批准门店。可选 `reviewReference` 与当前真实决定编号匹配。 |
| `GET /v1/admin/store-openings/{storeId}/readiness` | 返回当前店铺的经营事实。 |

商家自助接口在 `/v1/operations/store-applications` 下提供列表、草稿创建、`/merchants`、`/categories`、`/{storeId}`、`/{storeId}/revise`、`/{storeId}/submit` 和 `/{storeId}/readiness`。应用端只返回该主体获授商家范围。运营入口继续使用 `commerce.store.create` 和可信租户。中央入口要求租户范围许可。

开店主体代码为 `PERSONAL`、`INDIVIDUAL` 或 `ENTERPRISE`。老资料仍可读取，选标准类目后可以提交历史草稿。 [平台分类维护契约](PLATFORM_CATEGORIES.md)

命令携带 `Idempotency-Key`。同键异载荷、版本冲突和不允许的转换返回 409。常规运行的旧直建 `POST /v1/admin/stores` 返回 409。Maven 的既有集成测试仅能在指定测试库启用历史夹具。演示脚本和正式运行走同一审核流程。历史活跃门店原样可查询。

V95 扩展 V82 的店铺记录与授予范围。发布先升级所有处理开店写操作的实例。需要回退 V94 时先暂停开店写入，保留已确认的 V95 迁移和审批结果，再评估旧应用对写入路径的兼容性。

## 避免把开店误当成已开卖

| 谁确认 | 需要配置或核实的资料 | 可复核依据 |
| --- | --- | --- |
| 商城运营 | 商家与店铺绑定、开店审核引用、运营人员、买家能访问的店铺、首个上架商品和实际类目 | 开店记录、经营授权、目录查询、商品发布记录 |
| 交易中心与仓配 | 交易租户、商城门店与交易 SKU 映射、可售库存、支付能力、发货仓和退货地址；仅由权威路径管理可出售的同一份库存 | 隔离新单引用、库存预占、支付门禁和仓配范围 |
| 营销运营与资金 | 营销租户、组织与店铺映射、活动制品及版本、出资账户与币种、收退款回执权限 | 活动签价、同一原生单预留回执、成交与退款账证 |

三方试点按同一范围版本核对参与店、对照店、SKU、WEB、CNY、活动和出资。Auth 确认买家主体映射及受众，应用上线放行以实际的新订单和证据为准。保存草稿、修改资料或确认商城开店都不会自行变更试点范围。实际品牌授权、外部渠道资质、收付/履约和三方放行分别登记签收。

### 首店配置签收单

按一次试点范围填写一份。环境标识、范围版本、负责人与证据索引随签收记录保存。凭据只留受控引用。

| 资料 | 签收时核对 |
| --- | --- |
| 范围版本、参与店、对照店 | 商城 `COMMERCE_CHECKOUT_PILOT_*`、交易 `TRADE_CHECKOUT_PILOT_*`、营销决策 `MARKETING_CHECKOUT_PILOT_*`、营销资金 `CHECKOUT_FUNDING_*` 的 `SCOPE_VERSION` 都等于签收版本。对照店在参与范围外。 |
| 已开通的商城门店和规格 | 商城与交易的 `COMMERCE_TENANT`、`MERCHANT_ID`、`STORE_ID`、`SKU_ID` 对齐。交易 `SKU_LINKS` 包含同一商城规格和已签收的双侧规格版本，营销决策 `SKU` 和资金 `STORE` 使用同一商城规格及门店。 |
| 原生交易和营销映射 | 交易 `TENANT_ID` 等于其余三个服务配置的 `TRADE_TENANT`。交易原生商户、仓库和签收 SKU 有库存证据。交易的 `MARKETING_TENANT/ORGANIZATION/SHOP/CAMPAIGN/FUNDER` 对齐营销决策与资金服务的对应范围。活动记录绑定已审批的版本和出资账户。 |
| 买家与作业授权 | 保存隔离买家在商城与交易的对应关系、交易授权受众与交易 `MEMBER_LINKS` 核对结果。单独核对机器权限、主题、消费组和资金回执签名的密钥标识。 |
| 行为证据 | 参与店浏览器新订单有一份交易库存预占和营销预留，对照店走原路径。记录范围版本、商城报价、交易报价、原生订单、预留和支付意图引用。正式试点增加实际渠道的收款、履约、退款和日结。 |

## 验证

- 真实 HTTP 与 MySQL 验证专项授权及撤销、跨租户、整数主体代码拒绝、退回补件、并发开店、版本、幂等和历史门店可读。
- 隔离浏览器验证运营代办、草稿恢复、独立运营身份审核、操作留痕与开店后买家可见。新店上架单价 59 元商品并入库，买家两件报价为 118 元。商家可在 390 像素宽的窗口自助申请和送审。
- 真实支付及第三方仓配在配置对应渠道后由业务负责人验收。
