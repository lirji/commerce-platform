# B 端体验样板交付

任务分支 `feat/commerce-b2b-workspace`，基线 `aba7844`，样板实现 `56893eb`，入场工作树干净。最新授权覆盖参考调研、统一设计规范、五类代表页面和三种可操作方向。全量推广待设计评审。

[设计与参考证据](../../design/commerce-b2b-workspace/FRONTEND_ARCHITECTURE.md) · [设计系统](../../../DESIGN_SYSTEM.md) · [截图对照](../../../.local/commerce-b2b-workspace/visual-review.html)

## 本机可操作预览

前端在 8657，使用 8602 的真实本机 API 和原有账户。按现有认证方式登录。订单和工作台可在页面上切换方向。

| 设计方向 | 经营工作台 | 订单工作台 |
| --- | --- | --- |
| 现代简约 | [打开](http://127.0.0.1:8657/#dashboard?store=store-demo&design=minimal) | [打开](http://127.0.0.1:8657/#orders?design=minimal) |
| 高密度运营 | [打开](http://127.0.0.1:8657/#dashboard?store=store-demo&design=operations) | [打开](http://127.0.0.1:8657/#orders?design=operations) |
| 数据驱动 | [打开](http://127.0.0.1:8657/#dashboard?store=store-demo&design=analytics) | [打开](http://127.0.0.1:8657/#orders?design=analytics) |

- [商品经营](http://127.0.0.1:8657/#skus?store=store-demo&experience=pilot) 使用运营或商家授权身份。
- 在[订单](http://127.0.0.1:8657/#orders?design=operations)选择一条记录，点击「完整详情」。
- 在[营销活动](http://127.0.0.1:8657/#campaigns?store=store-demo&experience=pilot)点击「新建活动」。

## 验证结果

- 真实运营和商家账户、同一批 API 数据拍摄 18 张基线。六种比较模式和四处代表入口共 60 张当前布局，覆盖 1440、1920、2560、1024、390、320 px。
- 桌面分析页验证趋势控件位于 1050 px 视高的首屏。六种宽度验证界面宽度和表单底栏。对照页的三个桌面宽度均检查了对应图片链接。
- 四条实际交互覆盖日趋势键盘与每日数据、服务端订单筛选与支付核对、商家商品查询与批选、活动的分区/校验/草稿恢复。全程通过真实读取；活动临时输入通过取消退出。商家读取运营订单返回 403。
- 初轮分析视图的批次摘要对比不足，趋势操作超出桌面首屏。修正文字对比并调整趋势与七日对比的顺序后复验。构建和最终截图通过。
- 32 项 Playwright 回归通过。中央入口使用既有独立响应契约环境，运营和商家样板使用真实本机 API。Firefox 和 WebKit 各核对四个重点视图的 1440 与 390 px 布局、活动分区选态及焦点。所有证据与任务回执保存在 `.local/commerce-b2b-workspace/`。

优先比较分析版工作台、运营版订单和简约商品布局。后续以本轮样板评审确定各页面族的推广方向。
