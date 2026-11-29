import { DateTimeField } from "../shared/DateTimeField";
import { Table } from "../shared/BusinessTable";
import {
  tradeFieldValue,
  tradeNumberColumnWidth,
  tradeNumberFields,
} from "../shared/tradeNumbers";
import {
  ListPanel,
  RecordModal,
  RowActions,
  Status,
  formatField,
} from "../shared/ui";
import { useListFilters } from "../shared/listFilters";
import { useCursorState } from "../shared/routeState";
import { WorkspaceSectionNav } from "../shared/WorkspaceSectionNav";
import { OrderEventLink, TradeLinks } from "../shared/workspaceLinks";
import { compactTradeFields, TradeRowFacts } from "../shared/TradeRowFacts";
import {
  Alert,
  App,
  Button,
  Card,
  Checkbox,
  Descriptions,
  Form,
  Grid,
  Input,
  InputNumber,
  Popover,
  Select,
  Space,
  Tag,
  Typography,
} from "antd";
import type { ColumnsType } from "antd/es/table";
import { useId, useMemo, useState, type ReactNode } from "react";
import { RequestContext, useResource, type request } from "../shared/api";
import { ErrorNotice, PageHead, money, time } from "../shared/ui";
import type { Context } from "./api";
import {
  identifier,
  operationsClient,
  type OperationFamily,
} from "./operationsClient";
import { useOperationsCommand, useOperationsLeave } from "./operationsCommand";
import { useTradeListPreferences } from "./tradeListPreferences";

export type OperationsProps = {
  context: Context;
  onLogout: () => Promise<void>;
};
export type OperationRow = Record<string, unknown>;
const tradeRelated = {
  "/admin/orders": ["payments", "fulfillments", "aftersales", "refunds"],
  "/admin/fulfillments": ["orders", "aftersales"],
  "/admin/aftersales": ["orders", "fulfillments", "refunds"],
  "/admin/refunds": ["orders", "payments", "aftersales"],
} as const;
export type Field = {
  name: string;
  label: string;
  kind?: "id" | "number" | "text" | "select" | "time";
  required?: boolean;
  min?: number;
  max?: number;
  options?: string[];
  initial?: unknown;
};
const text = (v: unknown) =>
  v == null ? "—" : typeof v === "boolean" ? (v ? "是" : "否") : String(v);
/** 详情只呈现批准的业务字段；载荷/地址/凭据不通过通用JSON视图泄露。 */
export function OperationDetails({
  row,
  fields,
  lineItemsFirst = false,
}: {
  row: OperationRow;
  fields: readonly [string, string][];
  lineItemsFirst?: boolean;
}) {
  const lines = Array.isArray(row.items) ? (row.items as OperationRow[]) : [];
  const sectionId = useId();
  const [activeSection, setActiveSection] = useState<string>();
  const sections = [
    { id: `${sectionId}-items`, label: "商品明细" },
    { id: `${sectionId}-facts`, label: "业务信息" },
  ];
  const sectioned = lineItemsFirst && lines.length > 0;
  const amounts = (
    [
      ["unitPrice", "单价"],
      ["refundAmount", "退款金额"],
    ] as const
  ).filter(([key]) => lines.some((line) => line[key] != null));
  const facts = (
    <Descriptions
      title={
        sectioned && (
          <h3 id={sections[1].id} tabIndex={-1} className="order-section-title">
            {sections[1].label}
          </h3>
        )
      }
      column={{ xs: 1, sm: 2 }}
      bordered
      size="small"
      items={fields.map(([key, label]) => ({
        key,
        label,
        children: formatField(key, row[key]),
      }))}
    />
  );
  const lineItems = lines.length > 0 && (
    <section className="workspace-detail-lines" aria-label="商品明细">
      <h3
        id={sectioned ? sections[0].id : undefined}
        tabIndex={sectioned ? -1 : undefined}
        className={sectioned ? "order-section-title" : undefined}
      >
        商品明细
      </h3>
      <Table<OperationRow>
        tools={false}
        size="small"
        rowKey={(r, i) => `${r.skuId}-${i}`}
        pagination={false}
        scroll={{ x: amounts.length > 1 ? 440 : 300 }}
        dataSource={lines}
        columns={[
          { title: "商品规格", dataIndex: "skuId" },
          { title: "数量", dataIndex: "quantity", align: "right" },
          ...amounts.map(([dataIndex, title]) => ({
            dataIndex,
            title,
            align: "right" as const,
            render: (v: unknown) => (v == null ? "—" : money(v)),
          })),
        ]}
      />
    </section>
  );
  return (
    <>
      {sectioned && (
        <WorkspaceSectionNav
          label="业务详情分区"
          sections={sections}
          current={activeSection}
          onSelect={setActiveSection}
        />
      )}
      {lineItemsFirst && lineItems}
      {facts}
      {!lineItemsFirst && lineItems}
    </>
  );
}
export function OperationsWorkspace({
  family,
  title,
  description,
  context,
  onLogout,
  children,
}: {
  family: OperationFamily;
  title: string;
  description: string;
  children: (
    client: typeof request,
    dirty: (key: string, value: boolean) => void,
  ) => ReactNode;
} & OperationsProps) {
  const [expired, setExpired] = useState(false),
    [pending, setPending] = useState<Record<string, boolean>>({});
  const { modal } = App.useApp();
  const client = useMemo(
    () => operationsClient(context, family, () => setExpired(true)),
    [context.token, context.tenant, family],
  );
  const dirty = (key: string, value: boolean) =>
    setPending((previous) => ({ ...previous, [key]: value }));
  const hasPending = Object.values(pending).some(Boolean);
  useOperationsLeave(hasPending);
  async function logout() {
    if (hasPending) {
      modal.warning({
        title: "还有未确认的操作",
        content:
          "请保留当前页面，先核对原目标结果；未知意图不会转换为新的命令。",
      });
      return;
    }
    await onLogout();
  }
  return (
    <RequestContext.Provider value={client}>
      <div className="operations-workspace">
        <PageHead
          title={title}
          eyebrow="中央经营操作"
          description={description}
          extra={
            <Button onClick={logout}>
              {expired ? "重新登录" : "退出登录"}
            </Button>
          }
        />
        {expired && (
          <Alert
            type="warning"
            showIcon
            title="登录已失效"
            description="页面保留原操作意图；重新登录后仍需核对实际结果。"
          />
        )}
        {children(client, dirty)}
      </div>
    </RequestContext.Provider>
  );
}
export function OperationsList({
  path,
  idField,
  columns,
  fields,
  detailPath,
}: {
  path: string;
  idField: string;
  columns: readonly [string, string][];
  fields: readonly [string, string][];
  detailPath?: (id: string) => string;
}) {
  const related = tradeRelated[path as keyof typeof tradeRelated];
  const numberFields = tradeNumberFields[path];
  const screens = Grid.useBreakpoint();
  const compact = screens.md === false && !!related;
  const [after, setAfter] = useCursorState("OperationsWorkspace.after", ""),
    [selected, setSelected] = useState<OperationRow>(),
    [detailId, setDetailId] = useState<string>();
  const filters = useListFilters(
    `OperationsList.${path}`,
    path,
    () => setAfter(""),
    compact,
  );
  const list = useResource<OperationRow[]>(
      `${path}?after=${encodeURIComponent(after)}&${filters.query}`,
    ),
    detail = useResource<OperationRow>(
      detailId && detailPath ? detailPath(detailId) : null,
    );
  const record = detailPath ? detail.data : selected;
  const detailRecord =
    record && numberFields
      ? {
          ...record,
          ...Object.fromEntries(
            Object.entries(numberFields)
              .filter(([field]) => field !== idField)
              .map(([field, numberField]) => [
                numberField,
                tradeFieldValue(path, field, record),
              ]),
          ),
        }
      : record;
  const preferences = useTradeListPreferences(path, columns);
  const openDetail = (row: OperationRow) => {
    setSelected(row);
    setDetailId(String(row[idField]));
  };
  // 以同视口下的默认列作为偏好标识，开关可选列时保留已打开的设置面板。
  const layoutColumnKeys = columns
    .filter(([key]) => !compact || !compactTradeFields.has(key))
    .map(([key]) => key)
    .concat("details");
  const table: ColumnsType<OperationRow> = preferences.columns
    .filter(([key]) => layoutColumnKeys.includes(key))
    .map(([key, title]) => {
      if (compact && key === idField) {
        return {
          key,
          title,
          width: 202,
          render: (_, row) => (
            <div className="trade-row-identity">
              <Button type="link" onClick={() => openDetail(row)}>
                {String(row.businessNo ?? row[idField])}
              </Button>
              <TradeRowFacts row={row} />
            </div>
          ),
        };
      }
      return {
        key,
        title,
        dataIndex: key,
        className: numberFields?.[key]
          ? "trade-business-number-cell"
          : undefined,
        ellipsis: !numberFields?.[key],
        width: numberFields?.[key]
          ? tradeNumberColumnWidth
          : key.endsWith("At")
            ? 180
            : key.toLowerCase().includes("amount") || key === "payable"
              ? 120
              : 150,
        align:
          key.toLowerCase().includes("amount") || key === "payable"
            ? "right"
            : "left",
        render: (v, row) =>
          key === "businessNo" ? (
            <Typography.Text copyable>
              {String(v ?? row[idField])}
            </Typography.Text>
          ) : (
            formatField(key, tradeFieldValue(path, key, row))
          ),
      };
    });
  table.push({
    title: "操作",
    width: 100,
    key: "details",
    fixed: screens.md ? "right" : undefined,
    className: "row-actions-cell",
    render: (_, r) => (
      <RowActions>
        <Button type="link" onClick={() => openDetail(r)}>
          查看详情
        </Button>
      </RowActions>
    ),
  });
  return (
    <ListPanel
      toolbar={
        <>
          <div className="list-toolbar-head">
            <h2>当前授权范围内记录</h2>
            <Button loading={list.loading} onClick={list.refresh}>
              刷新列表
            </Button>
          </div>
          <ErrorNotice error={list.error} onRetry={list.refresh} />
          {filters.toolbar}
        </>
      }
      after={after}
      cursorName="OperationsWorkspace.after"
      count={list.data?.length ?? 0}
      pageSize={filters.limit}
      loading={list.loading}
      error={list.error}
      onHome={() => setAfter("")}
      onNext={() => setAfter(String(list.data?.at(-1)?.[idField] ?? ""))}
    >
      <Table<OperationRow>
        tableId={layoutColumnKeys}
        toolbarActions={
          preferences.ready && (
            <Space wrap>
              {preferences.optional.length > 0 && (
                <Popover
                  trigger="click"
                  title="可选列"
                  content={
                    <Space orientation="vertical" size="small">
                      {preferences.optional.map(([id, label]) => (
                        <Checkbox
                          key={id}
                          checked={!preferences.hidden.includes(id)}
                          onChange={(event) =>
                            preferences.save({
                              hidden: event.target.checked
                                ? preferences.hidden.filter(
                                    (field) => field !== id,
                                  )
                                : [...preferences.hidden, id],
                            })
                          }
                        >
                          {label}
                        </Checkbox>
                      ))}
                      <Button onClick={() => preferences.save({ hidden: [] })}>
                        恢复全部列
                      </Button>
                    </Space>
                  }
                >
                  <Button>表格列</Button>
                </Popover>
              )}
              <Popover
                content="保存已应用的状态、售后阻拦和每页条数，仅在当前浏览器使用。"
                trigger={["hover", "focus"]}
              >
                <Button
                  onClick={() => preferences.save({ preset: filters.preset })}
                >
                  保存状态筛选
                </Button>
              </Popover>
              {preferences.preset && (
                <>
                  <Button
                    onClick={() => filters.applyPreset(preferences.preset!)}
                  >
                    应用已保存筛选
                  </Button>
                  <Button
                    type="link"
                    onClick={() => preferences.save({ preset: undefined })}
                  >
                    清除已保存筛选
                  </Button>
                </>
              )}
              {preferences.failure && (
                <Typography.Text type="warning" role="status">
                  {preferences.failure}
                </Typography.Text>
              )}
            </Space>
          )
        }
        columnSettings={!preferences.ready || !preferences.optional.length}
        rowKey={(r) => String(r[idField])}
        dataSource={list.data}
        loading={list.loading}
        readError={list.error}
        columns={table}
        scroll={{ x: Math.max(560, table.length * 150) }}
        pagination={false}
        locale={{
          emptyText: filters.active
            ? "暂无符合筛选条件的记录"
            : "当前范围暂无记录",
        }}
      />
      <RecordModal
        className="operations-modal"
        open={!!selected}
        title="业务详情"
        width={640}
        onCancel={() => {
          setSelected(undefined);
          setDetailId(undefined);
        }}
      >
        <ErrorNotice error={detail.error} onRetry={detail.refresh} />
        {detailPath && detail.loading ? (
          <Typography.Text>正在核对详情权限…</Typography.Text>
        ) : (
          selected &&
          record &&
          detailRecord &&
          record[idField] === selected[idField] && (
            <Space orientation="vertical" style={{ width: "100%" }}>
              {related && (
                <TradeLinks orderId={record.orderId} pages={related} />
              )}
              {path === "/admin/events" && (
                <OrderEventLink
                  eventType={record.eventType}
                  aggregateId={record.aggregateId}
                />
              )}
              <OperationDetails
                row={detailRecord}
                fields={fields}
                lineItemsFirst={!!related}
              />
            </Space>
          )
        )}
      </RecordModal>
    </ListPanel>
  );
}
/** 独立动作资格只决定入口提示，提交仍重验实际对象、原键、CAS及资金事实。 */
export function OperationAction({
  client,
  family,
  action,
  label,
  fields = [],
  path,
  body = () => undefined,
  keyed = true,
  dirty,
  onSuccess,
  note,
  readOnly = false,
}: {
  client: typeof request;
  family: OperationFamily;
  action: string;
  label: string;
  fields?: Field[];
  path: (v: Record<string, unknown>) => string;
  body?: (v: Record<string, unknown>) => unknown;
  keyed?: boolean;
  dirty: (key: string, value: boolean) => void;
  onSuccess?: (v: unknown) => void;
  note?: string;
  readOnly?: boolean;
}) {
  const access = useResource<{ allowed: boolean }>(
      `/operations/${family}/${action}-access`,
    ),
    [open, setOpen] = useState(false),
    [changed, setChanged] = useState(false),
    [result, setResult] = useState<unknown>(),
    [formError, setFormError] = useState<Error>();
  const [form] = Form.useForm();
  const { modal } = App.useApp();
  const command = useOperationsCommand(client, family, (v) => dirty(action, v));
  function close() {
    if (command.busy || command.frozen) return;
    const finish = () => {
      setOpen(false);
      setChanged(false);
      dirty(action, false);
      command.clear();
    };
    if (changed) modal.confirm({ title: "放弃尚未提交的输入？", onOk: finish });
    else finish();
  }
  async function submit() {
    if (command.frozen) {
      const value = await command.run(path({}), undefined, action, keyed);
      if (value !== undefined) {
        setResult(value);
        setChanged(false);
        onSuccess?.(value);
      }
      return;
    }
    const v = await form.validateFields();
    const value = await command.run(path(v), body(v), action, keyed);
    if (value !== undefined) {
      setResult(value);
      setChanged(false);
      onSuccess?.(value);
    }
  }
  return (
    <>
      <Space wrap>
        <Button
          disabled={
            access.loading ||
            access.error != null ||
            access.data?.allowed !== true
          }
          onClick={() => {
            setResult(undefined);
            setOpen(true);
            form.resetFields();
          }}
        >
          {label}
        </Button>
        <Button loading={access.loading} onClick={access.refresh}>
          核验{label}资格
        </Button>
      </Space>
      <ErrorNotice error={access.error} onRetry={access.refresh} />
      <RecordModal
        className="operations-modal"
        open={open}
        title={label}
        width={560}
        expandable={false}
        closable={!command.busy && !command.frozen}
        keyboard={!command.busy && !command.frozen}
        mask={{ closable: false }}
        onCancel={close}
        styles={{ body: { maxHeight: "66vh", overflowY: "auto" } }}
        footer={
          <Space wrap>
            <Button disabled={command.busy || command.frozen} onClick={close}>
              关闭
            </Button>
            <Button
              type="primary"
              loading={command.busy}
              disabled={result !== undefined}
              onClick={() => {
                setFormError(undefined);
                void submit().catch((e) => {
                  if (e instanceof Error) setFormError(e);
                });
              }}
            >
              {command.frozen
                ? "按原意图重试"
                : readOnly
                  ? "读取预览"
                  : "确认操作"}
            </Button>
          </Space>
        }
      >
        <Space orientation="vertical" style={{ width: "100%" }}>
          {note && <Alert type="info" showIcon title={note} />}
          <Alert
            type="info"
            title="提交时将重新核对权限及实际业务事实"
            description="资格提示不承诺任意目标可操作；数据冲突时请重新读取。"
          />
          {command.frozen && (
            <Alert
              type="warning"
              showIcon
              title="结果未知，原目标及输入已冻结"
              description={
                keyed
                  ? "保留当前弹层，重试复用原幂等键；撤权不会释放原意图。"
                  : "保留原目标，再次确认会核对同一笔原渠道事实，资金终态由服务端CAS保护。"
              }
            />
          )}
          <ErrorNotice error={command.error} />
          <ErrorNotice error={formError} />
          <Form
            form={form}
            layout="vertical"
            disabled={command.busy || command.frozen || result !== undefined}
            initialValues={Object.fromEntries(
              fields
                .filter((f) => f.initial !== undefined)
                .map((f) => [f.name, f.initial]),
            )}
            onValuesChange={() => {
              setChanged(true);
              dirty(action, true);
            }}
          >
            {fields.map((f) => (
              <Form.Item
                key={f.name}
                name={f.name}
                label={f.label}
                rules={[
                  {
                    required: f.required !== false,
                    message: `请输入${f.label}`,
                  },
                  ...(f.kind === "id"
                    ? [
                        {
                          pattern: identifier,
                          message: "使用1—64位安全业务编号",
                        },
                      ]
                    : []),
                  ...(f.kind === "number"
                    ? [
                        {
                          type: "integer" as const,
                          min: f.min ?? 0,
                          max: f.max ?? Number.MAX_SAFE_INTEGER,
                        },
                      ]
                    : []),
                ]}
              >
                {f.kind === "number" ? (
                  <InputNumber
                    min={f.min ?? 0}
                    max={f.max ?? Number.MAX_SAFE_INTEGER}
                    style={{ width: "100%" }}
                  />
                ) : f.kind === "select" ? (
                  <Select
                    options={f.options?.map((value) => ({
                      value,
                      label: formatField("mode", value),
                    }))}
                  />
                ) : f.kind === "time" ? (
                  <DateTimeField />
                ) : (
                  <Input maxLength={f.kind === "id" ? 64 : 256} />
                )}
              </Form.Item>
            ))}
          </Form>
          {result !== undefined && <OperationResult value={result} />}
        </Space>
      </RecordModal>
    </>
  );
}
export function OperationResult({ value }: { value: unknown }) {
  if (typeof value === "number")
    return <Alert type="success" title={`本次已处理 ${value} 项`} />;
  if (!value || typeof value !== "object")
    return <Alert type="success" title="操作已确认" />;
  const r = value as OperationRow;
  if (r.gate && typeof r.gate === "object") {
    const gate = r.gate as OperationRow;
    return (
      <>
        <Alert
          type={gate.allowed ? "success" : "warning"}
          showIcon
          title={gate.allowed ? "安全门允许该只读范围" : "安全门拒绝该范围"}
          description={String(gate.detail ?? "请核对原消费者副作用声明")}
        />
        <Descriptions
          column={1}
          items={[
            ["events", "范围内事件"],
            ["alreadyProcessed", "原已处理"],
            ["wouldExecute", "预计执行"],
            ["limitExceeded", "超过有界上限"],
          ].map(([key, label]) => ({ key, label, children: text(r[key]) }))}
        />
      </>
    );
  }
  return (
    <>
      <Alert
        type="success"
        title={
          r.status
            ? `当前业务状态：${r.status}`
            : r.applied != null
              ? `已恢复 ${r.applied} 项，拒绝 ${r.rejected} 项`
              : r.kind
                ? `业务动作已受理：${r.kind}`
                : "读取已完成"
        }
      />
      <OperationDetails
        row={r}
        fields={[
          ...(
            [
              ["orderId", "订单编号"],
              ["caseId", "售后编号"],
              ["refundId", "退款编号"],
              ["jobId", "任务编号"],
              ["resourceId", "业务对象"],
              ["status", "当前状态"],
              ["version", "业务版本"],
              ["examined", "已核验"],
              ["executed", "已执行"],
              ["failed", "失败数量"],
              ["reason", "处理原因"],
            ] as [string, string][]
          ).filter(([key]) => r[key] != null),
        ]}
      />
    </>
  );
}
