import { BusinessId, Table } from "../shared/BusinessTable";
import { useListFilters } from "../shared/listFilters";
import { CursorBack } from "../shared/pagination";
import { useCursorState } from "../shared/routeState";
import { PagerActions } from "../shared/interactions";
import { RecordModal, RowActions } from "../shared/interactions";
import {
  Alert,
  Table as AntTable,
  Button,
  Card,
  Form,
  Grid,
  Input,
  Space,
  Typography,
  type TableColumnsType,
} from "antd";
import { useState } from "react";
import { encode, useCommand, useResource } from "../shared/api";
import {
  CommandModal,
  ErrorNotice,
  Status,
  initialDate,
  instant,
  localDateTime,
  money,
  time,
} from "../shared/ui";
export type JobSku = {
  skuId: string;
  title: string;
  unitPrice: string;
  revision: number;
  status: string;
};
type Target = { skuId: string; expectedRevision: number; unitPrice?: string };
type Job = {
  definition: {
    jobId: string;
    name: string;
    action: string;
    runAt: string;
    deadline: string;
    targets: Target[];
  };
  status: string;
  processed: number;
  succeeded: number;
  conflicted: number;
  attempts: number;
  errorCode?: string;
  version: number;
  creatorId: string;
  businessNo?: string | null;
};
type Receipt = {
  itemIndex: number;
  skuId: string;
  status: string;
  expectedRevision: number;
  actualRevision?: number;
  reason: string;
  processedAt: string;
};
type Price = {
  channel: string;
  version: number;
  unitPrice: string;
  validFrom: string;
  validTo: string;
  active: boolean;
  reason: string;
  actorId: string;
  changedAt: string;
};
const actions: Record<string, string> = {
  PRICE: "批量调价",
  PUBLISH: "批量上架",
  UNPUBLISH: "批量下架",
};
/** 固定选择及版本预览，提交后由可恢复任务执行。 */
export function BatchCatalogAction({
  store,
  rows,
  onDone,
}: {
  store: string;
  rows: JobSku[];
  onDone: () => void;
}) {
  return (
    <CommandModal
      title="创建批量计划"
      width={920}
      path="/operations/catalog-jobs"
      disabled={!rows.length}
      initialValues={{ prices: rows.map((r) => r.unitPrice) }}
      fields={[
        { name: "name", label: "计划名称" },
        {
          name: "action",
          label: "经营动作",
          type: "select",
          options: Object.entries(actions).map(([value, label]) => ({
            value,
            label,
          })),
          initial: "PRICE",
        },
        {
          name: "runAt",
          label: "计划开始时间",
          type: "datetime",
          required: false,
          help: "留空立即执行；定时计划最多提前30天。",
        },
        {
          name: "deadline",
          label: "执行截止时间",
          type: "datetime",
          initial: initialDate(86400),
          help: "开始后最多7天；截止后不再执行剩余项。",
        },
        { name: "reason", label: "经营原因" },
      ]}
      build={(v) => ({
        name: v.name,
        action: v.action,
        reason: v.reason,
        storeId: store,
        runAt: v.runAt ? instant(v.runAt) : null,
        deadline: instant(v.deadline),
        targets: rows.map((r, index) => ({
          skuId: r.skuId,
          expectedRevision: r.revision,
          ...(v.action === "PRICE"
            ? { unitPrice: (v.prices as string[])[index] }
            : {}),
        })),
      })}
      onDone={onDone}
    >
      <Alert
        type="info"
        showIcon
        title={`门店 ${store} · 已选 ${rows.length} 个规格`}
        description="对照当前价格、状态、预期版本与目标价格。执行时版本冲突会跳过并记录；上下架操作仅改变状态。"
      />
      <AntTable
        rowKey="skuId"
        dataSource={rows}
        pagination={false}
        size="small"
        scroll={{ x: 820, y: 260 }}
        columns={[
          {
            title: "规格名称",
            width: 138,
            fixed: "left",
            dataIndex: "title",
          },
          { title: "SKU 编号", dataIndex: "skuId" },
          { title: "预期版本", dataIndex: "revision" },
          {
            title: "当前状态",
            dataIndex: "status",
            render: (value: string) => <Status value={value} />,
          },
          { title: "当前价格（元）", dataIndex: "unitPrice", render: money },
          {
            title: "目标价格（元）",
            render: (_, r, index) => (
              <Form.Item
                noStyle
                shouldUpdate={(prev, next) => prev.action !== next.action}
              >
                {({ getFieldValue }) =>
                  getFieldValue("action") === "PRICE" ? (
                    <Form.Item
                      name={["prices", index]}
                      style={{ margin: 0 }}
                      rules={[
                        {
                          required: true,
                          whitespace: true,
                          message: "请输入目标价格",
                        },
                      ]}
                    >
                      <Input
                        aria-label={`${r.title}目标价格`}
                        inputMode="decimal"
                      />
                    </Form.Item>
                  ) : (
                    <span>保持原价</span>
                  )
                }
              </Form.Item>
            ),
          },
        ]}
      />
    </CommandModal>
  );
}
/** 计划和逐项回执独立展示，不将受理误显示成调价成功。 */
const planTimestamp = new Intl.DateTimeFormat("zh-CN", {
  timeZone: "Asia/Shanghai",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  second: "2-digit",
  hourCycle: "h23",
});
function formatPlanTime(value?: string) {
  const stamp = Date.parse(value ?? "");
  return Number.isFinite(stamp) ? planTimestamp.format(stamp) : "—";
}

export function CatalogJobs({
  store,
  onSelectSkus,
}: {
  store: string;
  onSelectSkus?: () => void;
}) {
  const narrow = Grid.useBreakpoint().md === false;
  const [after, setAfter] = useCursorState("CatalogScheduling.after", "");
  const [selected, setSelected] = useState<Job>();
  const filters = useListFilters(
    "CatalogScheduling.after",
    "/operations/catalog-jobs",
    () => setAfter(""),
  );
  const jobs = useResource<Job[]>(
    `/operations/catalog-jobs?storeId=${encode(store)}&after=${encode(after)}&${filters.query}`,
  );
  const receipts = useResource<Receipt[]>(
    selected
      ? `/operations/catalog-jobs/${encode(selected.definition.jobId)}/items?storeId=${encode(store)}`
      : null,
  );
  const command = useCommand();
  const refresh = () => {
    jobs.refresh();
    receipts.refresh();
  };
  const rowActions: TableColumnsType<Job>[number] = {
    title: "操作",
    className: "row-actions-cell",
    ...(onSelectSkus && { width: 174, fixed: narrow ? undefined : "right" }),
    render: (_, r) => (
      <RowActions>
        <Button type="link" onClick={() => setSelected(r)}>
          逐项回执
        </Button>
        {["SCHEDULED", "RUNNING", "ISOLATED"].includes(r.status) && (
          <CommandModal
            title="取消计划"
            buttonType="link"
            path={`/operations/catalog-jobs/${encode(r.definition.jobId)}/control`}
            fields={[{ name: "reason", label: "取消原因" }]}
            build={(v) => ({
              ...v,
              storeId: store,
              expectedVersion: r.version,
              action: "CANCEL",
            })}
            onDone={refresh}
          />
        )}{" "}
        {r.status === "ISOLATED" && (
          <CommandModal
            title="恢复计划"
            buttonType="link"
            path={`/operations/catalog-jobs/${encode(r.definition.jobId)}/control`}
            fields={[{ name: "reason", label: "恢复原因" }]}
            build={(v) => ({
              ...v,
              storeId: store,
              expectedVersion: r.version,
              action: "RETRY",
            })}
            onDone={refresh}
          />
        )}
      </RowActions>
    ),
  };
  const merchantColumns: TableColumnsType<Job> = [
    {
      title: "计划名称",
      key: "name",
      width: 106,
      render: (_, r) => <strong>{r.definition.name}</strong>,
    },
    {
      title: "计划编号",
      key: "number",
      width: 122,
      render: (_, r) => (
        <BusinessId value={r.businessNo ?? r.definition.jobId} />
      ),
    },
    {
      title: "经营动作",
      key: "action",
      width: 89,
      render: (_, r) => actions[r.definition.action] ?? r.definition.action,
    },
    {
      title: "状态",
      dataIndex: "status",
      width: 80,
      render: (value: string) => <Status value={value} />,
    },
    {
      title: "开始时间（北京时间）",
      key: "startAt",
      width: 158,
      render: (_, r) => formatPlanTime(r.definition.runAt),
    },
    {
      title: "截止时间（北京时间）",
      key: "deadline",
      width: 158,
      render: (_, r) => formatPlanTime(r.definition.deadline),
    },
    {
      title: "计划项",
      key: "targets",
      width: 67,
      align: "right",
      render: (_, r) => r.definition.targets.length,
    },
    { title: "已处理", dataIndex: "processed", width: 67, align: "right" },
    { title: "成功项", dataIndex: "succeeded", width: 67, align: "right" },
    { title: "冲突项", dataIndex: "conflicted", width: 67, align: "right" },
    {
      title: "失败编码",
      dataIndex: "errorCode",
      width: 112,
      render: (code?: string) => code ?? "—",
    },
    { title: "重试次数", dataIndex: "attempts", width: 84, align: "right" },
    rowActions,
  ];
  return (
    <Card
      className={onSelectSkus ? "merchant-plan-panel" : undefined}
      title="批量与定时计划"
      extra={
        <Space wrap={!!onSelectSkus}>
          <Button onClick={refresh}>刷新计划</Button>
          <Button
            loading={command.busy}
            onClick={async () => {
              if (
                (await command.run(
                  `/operations/catalog-jobs/pump?storeId=${encode(store)}`,
                )) !== undefined
              )
                refresh();
            }}
          >
            {onSelectSkus ? "处理到期计划" : "推进一批"}
          </Button>
        </Space>
      }
    >
      <Alert
        type="info"
        title={
          onSelectSkus
            ? "在销售规格中勾选商品，再创建批量计划"
            : "从「销售规格与上下架」勾选商品后创建计划"
        }
        action={
          onSelectSkus && <Button onClick={onSelectSkus}>选择销售规格</Button>
        }
        description="任务保留创建人的经营权限边界。撤权或临时失败会退避重试，连续5次失败后隔离；取消仅停止尚未执行的项目。"
      />
      {filters.toolbar}
      <ErrorNotice error={jobs.error ?? command.error} />
      <Table<Job>
        rowKey={(r) => r.definition.jobId}
        dataSource={jobs.data}
        pagination={false}
        loading={jobs.loading}
        scroll={{ x: onSelectSkus ? 1351 : 1050 }}
        columns={
          onSelectSkus
            ? merchantColumns
            : [
                {
                  title: "计划",
                  render: (_, r) => (
                    <>
                      {r.definition.name}
                      <br />
                      <Typography.Text copyable>
                        {r.businessNo ?? r.definition.jobId}
                      </Typography.Text>
                      <br />
                      <Typography.Text type="secondary">
                        {actions[r.definition.action]}
                      </Typography.Text>
                    </>
                  ),
                },
                {
                  title: "开始 / 截止",
                  render: (_, r) => (
                    <>
                      {time(r.definition.runAt)}
                      <br />
                      {time(r.definition.deadline)}
                    </>
                  ),
                },
                {
                  title: "状态",
                  render: (_, r) => (
                    <>
                      <Status value={r.status} />
                      {r.errorCode && (
                        <div>
                          {r.errorCode} · 重试 {r.attempts}/5
                        </div>
                      )}
                    </>
                  ),
                },
                {
                  title: "执行进度",
                  render: (_, r) =>
                    `${r.processed}/${r.definition.targets.length} · 成功 ${r.succeeded} · 冲突 ${r.conflicted}`,
                },
                rowActions,
              ]
        }
      />
      <PagerActions>
        <CursorBack
          name={"CatalogScheduling.after"}
          after={after}
          onPrevious={setAfter}
          initial={""}
          disabled={jobs.loading || !!jobs.error}
          count={jobs.data?.length}
          pageSize={filters.limit}
        />
        <Button disabled={!after} onClick={() => setAfter("")}>
          计划首页
        </Button>
        <Button
          disabled={
            jobs.loading || !!jobs.error || jobs.data?.length !== filters.limit
          }
          onClick={() => setAfter(jobs.data!.at(-1)!.definition.jobId)}
        >
          下一页计划
        </Button>
      </PagerActions>
      <RecordModal
        title={`${selected?.definition.name ?? "计划"} · 逐项回执`}
        open={!!selected}
        onCancel={() => setSelected(undefined)}
        width={760}
      >
        <ErrorNotice error={receipts.error} onRetry={receipts.refresh} />
        <Button onClick={receipts.refresh}>刷新回执</Button>
        <Table<Receipt>
          rowKey="itemIndex"
          dataSource={receipts.data}
          loading={receipts.loading}
          pagination={false}
          scroll={onSelectSkus ? { x: 690 } : undefined}
          columns={[
            { title: "规格", dataIndex: "skuId" },
            {
              title: "结果",
              dataIndex: "status",
              render: (v) => <Status value={v} />,
            },
            ...(onSelectSkus
              ? [
                  { title: "预期版本", dataIndex: "expectedRevision" },
                  {
                    title: "实际版本",
                    dataIndex: "actualRevision",
                    render: (value?: number) => value ?? "—",
                  },
                ]
              : [
                  {
                    title: "预期 / 实际版本",
                    render: (_: unknown, r: Receipt) =>
                      `${r.expectedRevision} / ${r.actualRevision ?? "缺失"}`,
                  },
                ]),
            {
              title: "原因",
              dataIndex: "reason",
              render: (v) =>
                ({
                  APPLIED: "已执行",
                  REVISION_CHANGED: "商品已被修改",
                  SKU_MISSING: "商品不存在",
                })[v as string] ?? v,
            },
            {
              title: onSelectSkus ? "执行时间（北京时间）" : "执行时间",
              dataIndex: "processedAt",
              render: onSelectSkus ? formatPlanTime : time,
            },
          ]}
        />
      </RecordModal>
    </Card>
  );
}
/** 渠道价管理与基础售价分开，显示有效窗口和不可变历史。 */
export function ChannelPrices({
  store,
  sku,
  onClose,
}: {
  store: string;
  sku?: JobSku;
  onClose: () => void;
}) {
  const [historyAfter, setHistoryAfter] = useCursorState(
    "CatalogScheduling.historyAfter",
    0,
  );
  const [channel, setChannel] = useState<string>();
  const prices = useResource<Price[]>(
    sku
      ? `/operations/skus/${encode(sku.skuId)}/channel-prices?storeId=${encode(store)}`
      : null,
  );
  const history = useResource<Price[]>(
    sku && channel
      ? `/operations/skus/${encode(sku.skuId)}/channel-prices/${channel}/history?storeId=${encode(store)}&after=${historyAfter}`
      : null,
  );
  return (
    <RecordModal
      title={`${sku?.title ?? "商品"} · 渠道价格`}
      open={!!sku}
      onCancel={() => {
        setChannel(undefined);
        onClose();
      }}
      width={760}
    >
      <Alert
        type="info"
        title="未配置、停用或有效期外，自动使用基础售价"
        description="渠道由登录凭据确定；新价格不会重写已生成且仍有效的报价。"
      />
      <ErrorNotice error={prices.error} onRetry={prices.refresh} />
      {sku &&
        ["WEB", "MINI_APP"].map((c) => {
          const row = prices.data?.find((p) => p.channel === c);
          return (
            <Card
              key={c}
              size="small"
              title={c === "WEB" ? "网站渠道" : "小程序渠道"}
              style={{ marginTop: 16 }}
            >
              <Space direction="vertical">
                <Typography.Text>
                  {row
                    ? `${money(row.unitPrice)} · v${row.version} · ${row.active ? "已启用" : "已停用"}`
                    : "使用基础价"}
                </Typography.Text>
                {row && (
                  <Typography.Text type="secondary">
                    {time(row.validFrom)} — {time(row.validTo)}
                  </Typography.Text>
                )}
                <Space>
                  <CommandModal
                    key={`${sku.skuId}-${c}-${row?.version ?? 0}`}
                    title={c === "WEB" ? "设置网站价" : "设置小程序价"}
                    path={`/operations/skus/${encode(sku.skuId)}/channel-prices`}
                    disabled={prices.loading || !!prices.error}
                    fields={[
                      {
                        name: "unitPrice",
                        label: "渠道售价（元）",
                        type: "money",
                      },
                      {
                        name: "validFrom",
                        label: "生效时间",
                        type: "datetime",
                      },
                      { name: "validTo", label: "失效时间", type: "datetime" },
                      {
                        name: "active",
                        label: "启用价格",
                        type: "switch",
                        required: false,
                      },
                      { name: "reason", label: "变更原因" },
                    ]}
                    initialValues={{
                      unitPrice: row?.unitPrice ?? sku.unitPrice,
                      validFrom: row
                        ? localDateTime(row.validFrom)
                        : initialDate(0),
                      validTo: row
                        ? localDateTime(row.validTo)
                        : initialDate(86400 * 7),
                      active: row?.active ?? true,
                    }}
                    build={(v) => ({
                      ...v,
                      storeId: store,
                      channel: c,
                      expectedVersion: row?.version ?? 0,
                      validFrom: instant(v.validFrom),
                      validTo: instant(v.validTo),
                    })}
                    onDone={() => {
                      prices.refresh();
                      history.refresh();
                    }}
                  />
                  <Button
                    onClick={() => {
                      setHistoryAfter(0);
                      setChannel(c);
                    }}
                  >
                    查看{c === "WEB" ? "网站" : "小程序"}价历史
                  </Button>
                </Space>
              </Space>
            </Card>
          );
        })}
      {channel && (
        <>
          <Typography.Title level={4}>渠道价历史</Typography.Title>
          <ErrorNotice error={history.error} onRetry={history.refresh} />
          <Table<Price>
            rowKey="version"
            dataSource={history.data}
            pagination={false}
            loading={history.loading}
            columns={[
              { title: "版本", dataIndex: "version" },
              { title: "价格", dataIndex: "unitPrice", render: money },
              {
                title: "有效期",
                render: (_, r) => (
                  <>
                    {time(r.validFrom)}
                    <br />
                    {time(r.validTo)}
                  </>
                ),
              },
              { title: "原因", dataIndex: "reason" },
              { title: "操作人", dataIndex: "actorId" },
            ]}
          />
          <PagerActions>
            <CursorBack
              name={"CatalogScheduling.historyAfter"}
              after={historyAfter}
              onPrevious={setHistoryAfter}
              initial={0}
              disabled={history.loading || !!history.error}
              count={history.data?.length}
              pageSize={50}
            />
            <Button disabled={!historyAfter} onClick={() => setHistoryAfter(0)}>
              最早渠道记录
            </Button>
            <Button
              disabled={
                history.loading ||
                !!history.error ||
                history.data?.length !== 100
              }
              onClick={() => setHistoryAfter(history.data!.at(-1)!.version)}
            >
              下一页渠道记录
            </Button>
          </PagerActions>
        </>
      )}
    </RecordModal>
  );
}
