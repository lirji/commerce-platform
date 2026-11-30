import {
  Button,
  Card,
  Descriptions,
  Form,
  Input,
  Select,
  Space,
  Spin,
  Typography,
} from "antd";
import { useDeferredValue, useEffect, useRef, useState } from "react";
import { ApiError, encode, useResource } from "../shared/api";
import { BusinessId, Table } from "../shared/BusinessTable";
import { HTTP } from "../shared/http";
import { RecordModal, useRowAction } from "../shared/interactions";
import { ResourceAuditHistory } from "./OperationAudits";
import {
  CommandModal,
  ErrorNotice,
  PageHead,
  Status,
  time,
  type Field,
  Workbench,
} from "../shared/ui";

export const STORE_OPENINGS = "/admin/store-openings";
export const STORE_OPENING_CATEGORIES = "/admin/store-opening-categories";
const STORE_APPLICATIONS = "/operations/store-applications";
const ACTIVE_STORE = "ACTIVE";
const OPENING_PAGE_SIZE = 50;
const OpeningStage = {
  DRAFT: "DRAFT",
  SUBMITTED: "SUBMITTED",
  CHANGES_REQUESTED: "CHANGES_REQUESTED",
  REJECTED: "REJECTED",
  APPROVED: "APPROVED",
  LEGACY_OPENED: "LEGACY_OPENED",
} as const;
export const PENDING_OPEN = "PENDING_OPEN";
export const openingStoreNumber: Field = {
  name: "storeId",
  label: "店铺编号",
  required: false,
  help: "留空自动生成",
};
export const openingSubjects = [
  { value: "PERSONAL", label: "个人" },
  { value: "INDIVIDUAL", label: "个体工商户" },
  { value: "ENTERPRISE", label: "企业" },
];
export const openingProfile: Field[] = [
  { name: "name", label: "店铺名称" },
  {
    name: "subjectType",
    label: "经营主体类型",
    type: "select",
    options: openingSubjects,
  },
];

/** 两个开店入口使用同一份平台类目，表单提交二级类目的稳定代码。 */
export function OpeningCategoryField({
  disabled,
  previousCategory,
  merchant,
}: {
  disabled?: boolean;
  previousCategory?: string;
  merchant?: boolean;
}) {
  const categories = useResource<{ code: string; label: string }[]>(
    merchant ? STORE_APPLICATIONS + "/categories" : STORE_OPENING_CATEGORIES,
  );
  return (
    <>
      <ErrorNotice error={categories.error} onRetry={categories.refresh} />
      <Form.Item
        name="categoryCode"
        label="经营类目"
        extra={
          previousCategory ? `原申报类目 · ${previousCategory}` : undefined
        }
        rules={[{ required: true, message: "请选择经营类目" }]}
      >
        <Select
          placeholder="搜索大类或细类"
          showSearch={{ optionFilterProp: "label" }}
          loading={categories.loading}
          disabled={disabled || !categories.data}
          options={categories.data?.map(({ code, label }) => ({
            value: code,
            label,
          }))}
        />
      </Form.Item>
    </>
  );
}

/** 商家名称搜索在授权目录内执行，只有创建权的中央账号可以填写已知编号。 */
export function OpeningMerchantField({
  merchant,
  disabled,
}: {
  merchant?: boolean;
  disabled?: boolean;
}) {
  const [search, setSearch] = useState("");
  const term = useDeferredValue(search.trim());
  const records = useResource<
    { merchantId: string; name: string; status?: string }[]
  >(
    `${merchant ? STORE_APPLICATIONS + "/merchants" : "/admin/merchants"}?limit=${OPENING_PAGE_SIZE}&q=${encode(term)}`,
  );
  const manual =
    !merchant &&
    records.error instanceof ApiError &&
    records.error.status === HTTP.FORBIDDEN;
  const [selected, setSelected] = useState<{ value: string; label: string }>();
  const options = (records.data ?? [])
    .filter((record) => !record.status || record.status === ACTIVE_STORE)
    .map(({ merchantId, name }) => ({
      value: merchantId,
      label: `${name} · ${merchantId}`,
    }));
  if (selected && !options.some(({ value }) => value === selected.value))
    options.push(selected);
  return (
    <>
      {!manual && (
        <ErrorNotice error={records.error} onRetry={records.refresh} />
      )}
      <Form.Item
        name="merchantId"
        label={manual ? "所属商家编号" : "所属商家"}
        extra={manual ? "当前权限允许开店，可填写已知商家编号。" : undefined}
        rules={[
          {
            required: true,
            message: manual ? "请输入所属商家编号" : "请选择所属商家",
          },
        ]}
      >
        {manual ? (
          <Input disabled={disabled} maxLength={64} />
        ) : (
          <Select
            disabled={disabled || !!records.error}
            placeholder="搜索商家名称或编号"
            loading={records.loading}
            showSearch={{ filterOption: false, onSearch: setSearch }}
            onSelect={(_value, option) => setSelected(option)}
            options={options}
          />
        )}
      </Form.Item>
    </>
  );
}

type Opening = {
  storeId: string;
  merchantId: string;
  name: string;
  status: string;
  version: number;
  subjectType: string;
  category: string;
  categoryCode?: string;
  reviewReference?: string;
  openedBy?: string;
  openedAt?: string;
  reviewStatus?: string;
  evidenceReference?: string;
  submittedBy?: string;
  submittedAt?: string;
  decisionId?: string;
  reviewedBy?: string;
  reviewedAt?: string;
  reviewReason?: string;
};

const reviewLabels: Record<string, string> = {
  [OpeningStage.DRAFT]: "草稿",
  [OpeningStage.SUBMITTED]: "待审核",
  [OpeningStage.CHANGES_REQUESTED]: "待补件",
  [OpeningStage.REJECTED]: "已驳回",
  [OpeningStage.APPROVED]: "审核通过",
  [OpeningStage.LEGACY_OPENED]: "历史开通",
};

/** 两个管理入口复用同一份开店资料和命令，刷新后按店铺找回草稿。 */
export function StoreOpeningActions({
  storeId,
  onDone,
  onOpened,
  buttonLabel = "继续开店",
  merchant,
}: {
  storeId: string;
  onDone: () => void;
  onOpened?: () => void;
  buttonLabel?: string;
  merchant?: boolean;
}) {
  const [open, setOpen] = useState(false);
  const revised = useRef(false);
  const activated = useRef(false);
  const lastOpening = useRef<Opening | undefined>(undefined);
  const rowAction = useRowAction();
  const path = `${merchant ? STORE_APPLICATIONS : STORE_OPENINGS}/${encode(storeId)}`;
  const detail = useResource<Opening>(open ? path : null);
  useEffect(() => {
    if (detail.data) lastOpening.current = detail.data;
  }, [detail.data]);
  const opening =
    detail.data ??
    (detail.loading && lastOpening.current?.storeId === storeId
      ? lastOpening.current
      : undefined);
  const pending = opening?.status === PENDING_OPEN;
  const stage =
    opening?.reviewStatus ??
    (pending ? OpeningStage.DRAFT : OpeningStage.LEGACY_OPENED);
  const editable =
    pending &&
    (stage === OpeningStage.DRAFT || stage === OpeningStage.CHANGES_REQUESTED);
  function refreshOpening() {
    revised.current = true;
    detail.refresh();
  }
  function close() {
    setOpen(false);
    lastOpening.current = undefined;
    if (revised.current) {
      revised.current = false;
      onDone();
    }
    if (activated.current) {
      activated.current = false;
      onOpened?.();
    }
  }
  return (
    <>
      <Button
        type={rowAction ? "link" : "default"}
        onClick={() => setOpen(true)}
      >
        {buttonLabel}
      </Button>
      <RecordModal
        title="开店资料"
        open={open}
        footer={null}
        expandable={false}
        onCancel={close}
      >
        {detail.error instanceof ApiError &&
        detail.error.status === HTTP.NOT_FOUND ? (
          <Typography.Text type="secondary">
            此店铺暂无开店资料。
          </Typography.Text>
        ) : (
          <ErrorNotice error={detail.error} onRetry={detail.refresh} />
        )}
        {detail.loading && <Spin />}
        {opening && (
          <Space orientation="vertical" size="middle">
            <Descriptions
              column={1}
              size="small"
              items={[
                { label: "店铺名称", children: opening.name },
                { label: "店铺编号", children: opening.storeId },
                { label: "所属商家", children: opening.merchantId },
                {
                  label: "经营主体",
                  children: openingSubjects.find(
                    ({ value }) => value === opening.subjectType,
                  )?.label,
                },
                { label: "经营类目", children: opening.category },
                { label: "审核阶段", children: reviewLabels[stage] },
                {
                  label: "店铺状态",
                  children: <Status value={opening.status} />,
                },
                ...(opening.evidenceReference
                  ? [
                      {
                        label: "资质材料编号",
                        children: opening.evidenceReference,
                      },
                      { label: "提交人", children: opening.submittedBy },
                      {
                        label: "提交时间",
                        children: time(opening.submittedAt),
                      },
                    ]
                  : []),
                ...(opening.decisionId
                  ? [
                      { label: "审核决定编号", children: opening.decisionId },
                      { label: "审核人", children: opening.reviewedBy },
                      { label: "审核时间", children: time(opening.reviewedAt) },
                      { label: "审核理由", children: opening.reviewReason },
                    ]
                  : []),
                ...(opening.reviewReference
                  ? [
                      { label: "审核记录", children: opening.reviewReference },
                      { label: "开店操作人", children: opening.openedBy },
                      { label: "开店时间", children: time(opening.openedAt) },
                    ]
                  : []),
              ]}
            />
            {!merchant && (
              <ResourceAuditHistory
                key={opening.version}
                path={path + "/operation-audits"}
                kind="opening"
                subjectLabels={openingSubjects}
              />
            )}
            {opening.status === ACTIVE_STORE && (
              <StoreReadiness
                path={path}
                storeId={storeId}
                merchant={!!merchant}
              />
            )}
            {pending && (
              <Space wrap>
                {editable && (
                  <CommandModal
                    title="修改开店资料"
                    path={`${path}/revise`}
                    disabled={detail.loading}
                    fields={openingProfile}
                    initialValues={{
                      name: opening.name,
                      subjectType: opening.subjectType,
                      categoryCode: opening.categoryCode,
                    }}
                    build={(values) => ({
                      ...values,
                      expectedVersion: opening.version,
                    })}
                    onDone={refreshOpening}
                    onConflict={refreshOpening}
                  >
                    <OpeningCategoryField
                      merchant={merchant}
                      previousCategory={
                        opening.categoryCode ? undefined : opening.category
                      }
                    />
                  </CommandModal>
                )}
                {editable && (
                  <CommandModal
                    title="提交开店审核"
                    submitLabel="提交审核"
                    path={`${path}/submit`}
                    disabled={detail.loading}
                    fields={[
                      {
                        name: "evidenceReference",
                        label: "资质材料编号",
                        help: "填写审核人员可在受控资料系统查到的材料编号。",
                      },
                    ]}
                    initialValues={{
                      evidenceReference: opening.evidenceReference,
                    }}
                    build={(values) => ({
                      evidenceReference: String(
                        values.evidenceReference,
                      ).trim(),
                      expectedVersion: opening.version,
                    })}
                    onDone={refreshOpening}
                    onConflict={refreshOpening}
                  />
                )}
                {!merchant && stage === OpeningStage.SUBMITTED && (
                  <CommandModal
                    title="审核开店申请"
                    submitLabel="保存审核决定"
                    path={`${path}/review`}
                    disabled={detail.loading}
                    fields={[
                      {
                        name: "decision",
                        label: "审核决定",
                        type: "select",
                        options: [
                          { value: "APPROVE", label: "通过" },
                          { value: "RETURN", label: "退回补件" },
                          { value: "REJECT", label: "驳回" },
                        ],
                      },
                      { name: "reason", label: "审核理由", type: "textarea" },
                    ]}
                    build={(values) => ({
                      ...values,
                      expectedVersion: opening.version,
                    })}
                    onDone={refreshOpening}
                    onConflict={refreshOpening}
                  >
                    <Typography.Paragraph>
                      请先核验资质材料。申请须由另一位运营人员审核。
                    </Typography.Paragraph>
                  </CommandModal>
                )}
                {!merchant && stage === OpeningStage.APPROVED && (
                  <CommandModal
                    title="确认开店"
                    submitLabel="确认开店"
                    path={`${path}/open`}
                    disabled={detail.loading}
                    fields={[]}
                    build={() => ({
                      reviewReference: opening.decisionId,
                      expectedVersion: opening.version,
                    })}
                    onDone={() => {
                      activated.current = true;
                      refreshOpening();
                    }}
                    onConflict={refreshOpening}
                  >
                    <Typography.Paragraph>
                      确认后店铺在商城启用。商品与库存准备好后可开始销售。
                    </Typography.Paragraph>
                  </CommandModal>
                )}
              </Space>
            )}
          </Space>
        )}
      </RecordModal>
    </>
  );
}

type Readiness = {
  active: boolean;
  centralActor: boolean;
  facts: {
    catalogGrant: boolean;
    activeSku: boolean;
    sellableSku: boolean;
    sandboxPayment: boolean;
    realPayment: boolean;
    sandboxDelivery: boolean;
    realDelivery: boolean;
  };
};

function StoreReadiness({
  path,
  storeId,
  merchant,
}: {
  path: string;
  storeId: string;
  merchant: boolean;
}) {
  const readiness = useResource<Readiness>(path + "/readiness");
  const facts = readiness.data?.facts;
  const local = !readiness.data?.centralActor;
  const store = `?store=${encode(storeId)}`;
  return (
    <Card
      size="small"
      title="经营就绪检查"
      extra={<Button onClick={readiness.refresh}>刷新检查</Button>}
    >
      <ErrorNotice error={readiness.error} onRetry={readiness.refresh} />
      {readiness.loading && <Spin />}
      {facts && (
        <Descriptions
          column={1}
          size="small"
          items={[
            {
              label: "商品经营授权",
              children: facts.catalogGrant ? (
                "已授权"
              ) : local ? (
                merchant ? (
                  "待管理员分配"
                ) : (
                  <a href="#store-grants">配置经营授权</a>
                )
              ) : (
                "待核对中央授权"
              ),
            },
            {
              label: "上架商品",
              children: facts.activeSku ? (
                "已有上架规格"
              ) : local ? (
                <a href={"#skus" + store}>去商品管理</a>
              ) : (
                "待上架"
              ),
            },
            {
              label: "可售库存",
              children: facts.sellableSku ? (
                "上架规格有可售库存"
              ) : local && !merchant ? (
                <a href={"#inventory" + store}>录入可售库存</a>
              ) : (
                "待入库"
              ),
            },
            {
              label: "支付验证",
              children: facts.realPayment
                ? "已有实付记录"
                : facts.sandboxPayment
                  ? "沙箱已验证，实际支付待验收"
                  : "待验证首笔支付",
            },
            {
              label: "履约验证",
              children: facts.realDelivery
                ? "已有实际签收记录"
                : facts.sandboxDelivery
                  ? "沙箱已验证，实际履约待验收"
                  : "待验证首笔发货和签收",
            },
          ]}
        />
      )}
    </Card>
  );
}

/** 待审核和商家申请都用真实分页，详情走同一个受控的状态入口。 */
function OpeningList({ merchant }: { merchant?: boolean }) {
  const [after, setAfter] = useState("");
  const list = useResource<Opening[]>(
    `${merchant ? STORE_APPLICATIONS : STORE_OPENINGS}?after=${encode(after)}&limit=${OPENING_PAGE_SIZE}`,
  );
  const rows = list.data ?? [];
  return (
    <Card
      size="small"
      title={merchant ? "我的开店申请" : "待审核申请"}
      extra={<Button onClick={list.refresh}>刷新</Button>}
    >
      <ErrorNotice error={list.error} onRetry={list.refresh} />
      {list.loading && <Spin />}
      {!list.loading && !list.error && !rows.length && (
        <Typography.Text type="secondary">当前页没有申请</Typography.Text>
      )}
      {!!rows.length && (
        <Table<Opening>
          rowKey="storeId"
          dataSource={rows}
          pagination={false}
          columns={[
            { title: "店铺名称", dataIndex: "name" },
            {
              title: "店铺编号",
              dataIndex: "storeId",
              render: (value: string) => <BusinessId value={value} />,
            },
            { title: "所属商家编号", dataIndex: "merchantId" },
            {
              title: "审核阶段",
              dataIndex: "reviewStatus",
              render: (value?: string) =>
                reviewLabels[value ?? OpeningStage.DRAFT],
            },
            {
              title: "提交时间",
              dataIndex: "submittedAt",
              render: (value?: string) => time(value),
            },
            {
              title: "操作",
              render: (_: unknown, row: Opening) => (
                <StoreOpeningActions
                  storeId={row.storeId}
                  onDone={list.refresh}
                  merchant={merchant}
                  buttonLabel="查看申请"
                />
              ),
            },
          ]}
        />
      )}
      {(after || rows.length === OPENING_PAGE_SIZE) && (
        <Space>
          <Button
            disabled={!after || list.loading}
            onClick={() => setAfter("")}
          >
            回到首页
          </Button>
          <Button
            disabled={rows.length !== OPENING_PAGE_SIZE || list.loading}
            onClick={() => setAfter(rows.at(-1)!.storeId)}
          >
            下一页
          </Button>
        </Space>
      )}
    </Card>
  );
}

export function StoreReviewQueue() {
  const [show, setShow] = useState(false);
  return (
    <>
      <Button aria-expanded={show} onClick={() => setShow(!show)}>
        {show ? "收起审核队列" : "查看审核队列"}
      </Button>
      {show && <OpeningList />}
    </>
  );
}

/** 商家只在已有运营身份下提交自己获授权商家的开店资料。 */
export function MerchantStoreApplications() {
  const scope = useResource<{ merchantId: string }[]>(
    STORE_APPLICATIONS + "/merchants?limit=1",
  );
  const [created, setCreated] = useState<string>();
  return (
    <Workbench>
      <PageHead
        title="开店申请"
        description="填写店铺资料，提交审核并查看处理进度。"
        extra={
          !!scope.data?.length && (
            <CommandModal
              title="申请新店铺"
              path={STORE_APPLICATIONS}
              fields={openingProfile}
              submitLabel="保存开店草稿"
              onDone={(result) => setCreated((result as Opening).storeId)}
            >
              <OpeningMerchantField merchant />
              <OpeningCategoryField merchant />
            </CommandModal>
          )
        }
      />
      <ErrorNotice error={scope.error} onRetry={scope.refresh} />
      {scope.loading && <Spin />}
      {scope.data && !scope.data.length && (
        <Typography.Paragraph>
          当前账号没有商家开店授权，可联系运营管理员申请。
        </Typography.Paragraph>
      )}
      {created && (
        <Card size="small" title="开店草稿已保存">
          <StoreOpeningActions
            storeId={created}
            merchant
            onDone={() => setCreated(undefined)}
          />
        </Card>
      )}
      {!!scope.data?.length && <OpeningList key={created} merchant />}
    </Workbench>
  );
}
