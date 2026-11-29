# 交易中心 B 端体验样板

样板基线为 `aba7844`。用户已确认选定方向，日常入口以[推广交付记录](../../delivery/commerce-b2b-workspace/ROLLOUT_STATUS.md)为准。商品经营从授权账户的 `/#skus` 打开，`/#shop` 是会员选购入口。覆盖范围沿用 [69 个 B 端入口清单](../../delivery/b-console-product-experience/PAGE_CHECKLIST.md)。本阶段由运营和商家授权入口验证五类作业，后续推广沿用中央和平台原有授权入口。

## 参考调研

| 参考 | 已核对的材料 | 设计取舍 |
| --- | --- | --- |
| Art Design Pro | [开源首页和截图](https://github.com/Daymychen/art-design-pro) · [电商工作台源码](https://github.com/Daymychen/art-design-pro/blob/f3aaf58ee/src/views/dashboard/ecommerce/index.vue) · [在线演示](https://www.artd.pro/) | 借鉴清楚的导航与浅色表面。减少首屏卡片层数，让真实经营数据确定构图。 |
| Tabler | [在线仪表盘](https://preview.tabler.io/) · [表格源码](https://github.com/tabler/tabler/blob/63770c495/core/scss/bootstrap/_tables.scss) | 并排指标使用同一基线，图表和比较口径在同一区域。 |
| Medusa | [商品与订单后台](https://medusajs.com/admin) · [订单详情源码](https://github.com/medusajs/medusa/blob/01f39c444/packages/admin/dashboard/src/routes/orders/order-detail/order-detail.tsx) · [订单指南](https://docs.medusajs.com/user-guide/orders) | 按业务对象呈现货品、支付、履约及售后。纵向组织明细，提供区块定位。演示访问到登录页，交易分区结合公开指南和源码核对。 |
| Shadcn Admin | [在线演示](https://shadcn-admin.netlify.app/) · [任务表行操作源码](https://github.com/satnaing/shadcn-admin/blob/140cb9569/src/features/tasks/components/data-table-row-actions.tsx) | 操作依照频率分层，低频操作有统一入口。列表工具始终贴近其控制的表格。 |
| Saleor Dashboard | [官方截图和源码](https://github.com/saleor/saleor-dashboard/tree/3392f622e) | 参考订单编号、付款和货品行的层级。公开演示路径返回 404，依据官方截图及源码。 |
| Vue Vben Admin | [官方演示](https://www.vben.pro/) · [Analytics 源码](https://github.com/vbenjs/vue-vben-admin/blob/bf512713d/apps/web-antd/src/views/dashboard/analytics/index.vue) | 将待办型工作台和分析型页面区分为不同阅读顺序。在线入口核对到壳层，页面结构结合仓库截图。 |
| Refine 示例 | [Awesome Refine](https://github.com/refinedev/awesome-refine/tree/f228fc64d) · [Finefoods](https://example.admin.refine.dev/) · [订单列表源码](https://github.com/refinedev/refine/blob/2352eb5b6/examples/finefoods-antd/src/pages/orders/list.tsx) | 结果、过滤条件和目标记录相邻，明确查询对全部响应还是本批生效。 |
| Shopify | [官方订单筛选指南](https://help.shopify.com/en/manual/fulfillment/managing-orders/viewing-orders/filtering-orders) | 任务状态是可来回切换的视图，已应用条件要能检视和清除。 |
| Stripe | [Dashboard 搜索](https://docs.stripe.com/dashboard/search) | 支付渠道结果保持独立事实来源，订单页可按需读取并复核。 |
| Linear | [界面设计复盘](https://linear.app/now/how-we-redesigned-the-linear-ui) | 多记录对齐和短的高频操作路径优先于各行装饰。 |
| Vercel | [Geist Design System](https://vercel.com/geist/introduction) | 使用语义 token 和一致的操作控件表达状态、层次与焦点。 |

参考文件、许可证及官方截图在此前样板证据目录，当前复核的请求结果和画面在 `.local/commerce-b2b-workspace/references/`。各项目为设计观察来源。样板使用现有 Ant Design 控件及项目自有布局和样式。

## 当前问题与样板任务

| 路径 | 基线问题 | 样板完成标志 |
| --- | --- | --- |
| 经营工作台 | 门店、投影时间、读取时间各占一段。四张指标卡一律同等权重，图表到异常的阅读距离较长。 | 门店与时间集中；三套布局分别优先呈现概览、异常或趋势。使用原经营指标及异常接口。 |
| 订单管理 | 高频队列有多层边框，切换区和过滤工具各占整行。两个详情入口权重相同。 | 简约版直接检索、运营版可快速切换服务端队列、数据版交代本批组成；原详情入口、筛选、游标和返回状态可用。 |
| 商品经营 | 店铺范围、页面页签、状态、搜索和按钮重复分层。批量操作和选择关系较弱。 | 首屏看见实际授权店铺和状态，查询与商品结果连续，创建和选择后批量操作各处在对应区域。 |
| 订单完整详情 | 订单身份、商品行以及支付和交易信息依次排列，长订单缺少直接定位。 | 保留订单身份与关联业务入口，可从顶部快速聚焦商品明细、支付和交易信息。返回时保留原列表条件。 |
| 营销活动配置 | 所有区块都有边框，当前编辑位置不易判断，验证错误出现在长表单下方时要重新找分区。 | 以原四个业务分区展开，点击分区或聚焦字段时有可辨指示，原字段、校验、滚动、草稿保存和退出确认路径可用。 |

## 三种方向与推广条件

| 样板方向 | 工作台 | 订单列表 |
| --- | --- | --- |
| 现代简约 | 连续指标条，完整趋势图，异常及经营规模排在趋势后。 | 直接查询与常规密度列表，状态快捷视图内联，明细入口清晰。 |
| 高密度运营 | 异常待办先显示，紧接紧凑指标和矮趋势图。 | 队列先切换服务端状态，紧凑行距，付款或关闭状态一眼可扫。 |
| 数据驱动 | 指标与趋势先展示，时间控件在桌面首屏。图表默认聚焦最近有投影订单或当前指标有值的一天，完整七日比较在图表之后。 | 当前响应的订单数、店铺覆盖和状态组成先于记录，状态图例仍使用正式筛选。 |

工作台和订单使用现有 `design=minimal|operations|analytics`。商品和活动使用 `experience=pilot`。订单详情可从三套订单列表打开，也支持直接参数。样板按 1440、1920、2560 px 核对并补查 1024 和 390 px。共用 React、Vite、Ant Design、已授权客户端和原路由。URL 保存已应用查询，草稿仍留在表单，权限和服务端结果的所有权保持原有边界。未定义的全量统计和独立商家页面权限留给后续业务确认。

[统一设计系统](../../../DESIGN_SYSTEM.md)记录本轮样板规范。评审后，按 [B 端入口清单](../../delivery/b-console-product-experience/PAGE_CHECKLIST.md)为经营、目录、交易作业和配置四类页面逐批应用。
