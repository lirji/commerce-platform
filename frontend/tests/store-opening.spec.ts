import { expect, test } from "@playwright/test";
import { readFileSync } from "node:fs";
import { accessPath } from "./access";
import { navigate } from "./navigation";

const access = JSON.parse(readFileSync(accessPath("e2e-access.json"), "utf8"));

test("店铺开通草稿可续办，确认后买家目录可见", async ({ page, request }) => {
  const suffix = Date.now().toString(36);
  const storeId = `atelier-${suffix}`;
  const name = `栖木家居 ${suffix}`;
  const buyerStores = async () => {
    const reply = await request.get(`${access.baseUrl}/v1/stores`, {
      headers: { Authorization: `Bearer ${access.memberToken}` },
    });
    expect(reply.ok()).toBeTruthy();
    return (await reply.json()).map(
      (store: { storeId: string }) => store.storeId,
    );
  };
  async function post(path: string, data: unknown, token = access.adminToken) {
    const reply = await request.post(`${access.baseUrl}/v1${path}`, {
      headers: {
        Authorization: `Bearer ${token}`,
        "Idempotency-Key": `${suffix}-${path.split("/").at(-1)}`,
      },
      data,
    });
    expect(reply.ok(), await reply.text()).toBeTruthy();
    return reply.json();
  }

  await page.goto("/");
  await page.getByLabel("访问凭据", { exact: true }).fill(access.adminToken);
  await page.getByRole("button", { name: "进入平台", exact: true }).click();
  await navigate(page, "店铺管理");
  await page.getByRole("button", { name: "新建店铺", exact: true }).click();
  const create = page.getByRole("dialog", { name: "新建店铺", exact: true });
  await create.getByLabel("店铺编号", { exact: true }).fill(storeId);
  const merchant = create.getByRole("combobox", {
    name: "所属商家",
    exact: true,
  });
  await merchant.click();
  await merchant.fill("browser-merchant");
  await page
    .getByText("全链路验收商家 · browser-merchant", { exact: true })
    .click();
  await create.getByLabel("店铺名称", { exact: true }).fill(name);
  await create.getByRole("combobox", { name: "经营主体类型" }).click();
  await page
    .locator(".ant-select-item-option-content")
    .filter({ hasText: /^企业$/ })
    .click();
  const category = create.getByRole("combobox", { name: "经营类目" });
  await category.click();
  await category.fill("收纳");
  await page
    .locator(".ant-select-item-option-content")
    .filter({ hasText: /^家居百货 \/ 家居收纳$/ })
    .click();
  await create.getByRole("button", { name: "保存开店草稿" }).click();
  await expect(page.getByText(`开店草稿已保存 · ${storeId}`)).toBeVisible();
  expect(await buyerStores()).not.toContain(storeId);

  await page.reload();
  const row = page.getByRole("row", { name: new RegExp(storeId) });
  await expect(
    row.getByRole("cell", { name: "待开店", exact: true }),
  ).toBeVisible();
  await row.getByRole("button", { name: "继续开店" }).click();
  const profile = page.getByRole("dialog", { name: "开店资料", exact: true });
  await profile.getByRole("button", { name: "修改开店资料" }).click();
  const revise = page.getByRole("dialog", {
    name: "修改开店资料",
    exact: true,
  });
  const newCategory = revise.getByRole("combobox", { name: "经营类目" });
  await newCategory.click();
  await newCategory.fill("餐具");
  await page
    .locator(".ant-select-item-option-content")
    .filter({ hasText: /^家居百货 \/ 厨具餐具$/ })
    .click();
  await revise.getByRole("button", { name: "确认提交", exact: true }).click();
  await expect(
    profile.getByText("家居百货 / 厨具餐具", { exact: true }),
  ).toBeVisible();
  await profile
    .getByRole("button", { name: "提交开店审核", exact: true })
    .click();
  const submit = page.getByRole("dialog", {
    name: "提交开店审核",
    exact: true,
  });
  await submit
    .getByLabel("资质材料编号", { exact: true })
    .fill(`MATERIAL-${suffix}`);
  await submit.getByRole("button", { name: "提交审核", exact: true }).click();
  await expect(profile.getByText("待审核", { exact: true })).toBeVisible();

  const reviewer = await page
    .context()
    .browser()!
    .newPage({ baseURL: access.baseUrl });
  try {
    await reviewer.goto("/");
    await reviewer
      .getByLabel("访问凭据", { exact: true })
      .fill(access.reviewerToken);
    await reviewer
      .getByRole("button", { name: "进入平台", exact: true })
      .click();
    await navigate(reviewer, "店铺管理");
    await reviewer.getByRole("button", { name: "查看审核队列" }).click();
    await reviewer
      .getByRole("button", { name: "查看申请", exact: true })
      .click();
    await reviewer.getByRole("button", { name: "审核开店申请" }).click();
    const review = reviewer.getByRole("dialog", {
      name: "审核开店申请",
      exact: true,
    });
    await review.getByRole("combobox", { name: "审核决定" }).click();
    await reviewer
      .locator(".ant-select-item-option-content")
      .filter({ hasText: /^通过$/ })
      .click();
    await review.getByLabel("审核理由", { exact: true }).fill("已核验测试材料");
    await review.getByRole("button", { name: "保存审核决定" }).click();
    await expect(reviewer.getByText("审核通过", { exact: true })).toBeVisible();
  } finally {
    await reviewer.close();
  }

  await page.reload();
  await row.getByRole("button", { name: "继续开店" }).click();
  await profile.getByRole("button", { name: "确认开店", exact: true }).click();
  const open = page.getByRole("dialog", { name: "确认开店", exact: true });
  await open.getByRole("button", { name: "确认开店", exact: true }).click();
  await expect(
    profile.getByText("经营就绪检查", { exact: true }),
  ).toBeVisible();
  expect(await buyerStores()).toContain(storeId);
  await expect(
    profile.getByText("已核验测试材料", { exact: true }),
  ).toBeVisible();
  await profile.getByRole("button", { name: "查看开店操作记录" }).click();
  await expect(
    profile.getByRole("cell", { name: "提交开店审核", exact: true }),
  ).toBeVisible();
  await expect(
    profile.getByRole("cell", { name: "记录开店审核决定", exact: true }),
  ).toBeVisible();

  const skuId = `organizer-${suffix}`;
  await post("/admin/skus", {
    storeId,
    skuId,
    title: "木质收纳盒",
    unitPrice: "59.00",
  });
  await post("/admin/inventory/receipts", { storeId, skuId, quantity: 5 });
  const quote = await post(
    "/quotes",
    { storeId, items: [{ skuId, quantity: 2 }] },
    access.memberToken,
  );
  expect(quote).toMatchObject({ storeId, payable: "118.00" });
  await profile.getByRole("button", { name: "刷新检查" }).click();
  await expect(
    profile.getByText("上架规格有可售库存", { exact: true }),
  ).toBeVisible();
});

test("商家在窄屏提交有授权的新店申请", async ({ page, request }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  const suffix = Date.now().toString(36);
  const grant = await request.post(`${access.baseUrl}/v1/admin/store-grants`, {
    headers: {
      Authorization: `Bearer ${access.adminToken}`,
      "Idempotency-Key": `opening-${suffix}`,
    },
    data: {
      grantId: `opening-${suffix}`,
      actorId: "browser-operator",
      resourceType: "MERCHANT",
      resourceId: "browser-merchant",
      permission: "STORE_OPENING",
      reason: "浏览器开店验收",
    },
  });
  expect(grant.ok(), await grant.text()).toBeTruthy();
  await page.goto("/");
  await page.getByLabel("访问凭据", { exact: true }).fill(access.operatorToken);
  await page.getByRole("button", { name: "进入平台", exact: true }).click();
  await page.getByRole("button", { name: "开店申请", exact: true }).click();
  await page.getByRole("button", { name: "申请新店铺", exact: true }).click();
  const form = page.getByRole("dialog", { name: "申请新店铺", exact: true });
  await form
    .getByLabel("店铺名称", { exact: true })
    .fill(`商家自助申请 ${suffix}`);
  await form.getByRole("combobox", { name: "经营主体类型" }).click();
  await page
    .locator(".ant-select-item-option-content")
    .filter({ hasText: /^企业$/ })
    .click();
  await form.getByRole("combobox", { name: "所属商家" }).click();
  await page
    .getByText("全链路验收商家 · browser-merchant", { exact: true })
    .click();
  const category = form.getByRole("combobox", { name: "经营类目" });
  await category.click();
  await category.fill("收纳");
  await page
    .locator(".ant-select-item-option-content")
    .filter({ hasText: /^家居百货 \/ 家居收纳$/ })
    .click();
  await form.getByRole("button", { name: "保存开店草稿" }).click();
  await page.getByRole("button", { name: "继续开店", exact: true }).click();
  const profile = page.getByRole("dialog", { name: "开店资料", exact: true });
  await profile.getByRole("button", { name: "提交开店审核" }).click();
  const submit = page.getByRole("dialog", {
    name: "提交开店审核",
    exact: true,
  });
  await submit
    .getByLabel("资质材料编号", { exact: true })
    .fill(`MERCHANT-MATERIAL-${suffix}`);
  await submit.getByRole("button", { name: "提交审核", exact: true }).click();
  await expect(profile.getByText("待审核", { exact: true })).toBeVisible();
  await expect(
    profile.getByRole("button", { name: "确认开店", exact: true }),
  ).toHaveCount(0);
});
