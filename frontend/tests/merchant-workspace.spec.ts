import { expect, test } from "@playwright/test";

test("商家有独立操作入口，创建计划成功后重新读取已访问过的计划页签", async ({
  page,
}) => {
  const requests: string[] = [];
  const jobBodies: unknown[] = [];
  let accepted = false;
  const job = {
    definition: {
      jobId: "job-test",
      name: "隔离测试上架",
      action: "PUBLISH",
      runAt: "2026-11-29T01:00:00Z",
      deadline: "2026-11-29T02:00:00Z",
      targets: [{ skuId: "sku-test", expectedRevision: 1 }],
    },
    status: "SCHEDULED",
    processed: 0,
    succeeded: 0,
    conflicted: 0,
    attempts: 0,
    version: 1,
  };
  await page.route("**/v1/**", async (route) => {
    const { pathname, searchParams } = new URL(route.request().url());
    requests.push(pathname);
    if (pathname === "/v1/me")
      return route.fulfill({
        json: { tenantId: "test", actorId: "operator", role: "OPERATOR" },
      });
    if (pathname === "/v1/operations/stores")
      return route.fulfill({
        json: [
          {
            storeId: "store-test",
            merchantId: "merchant-test",
            name: "授权测试门店",
            status: "ACTIVE",
          },
        ],
      });
    if (pathname === "/v1/runtime-capabilities")
      return route.fulfill({ json: { sandboxEnabled: false } });
    if (pathname === "/v1/operations/catalog-search") {
      expect(searchParams.get("storeId")).toBe("store-test");
      return route.fulfill({
        json: [
          {
            skuId: "sku-test",
            storeId: "store-test",
            title: "测试规格",
            unitPrice: "12.00",
            status: "ACTIVE",
            revision: 1,
            specifications: [],
          },
        ],
      });
    }
    if (pathname === "/v1/operations/catalog-jobs") {
      if (route.request().method() === "POST") {
        jobBodies.push(route.request().postDataJSON());
        accepted = true;
        return route.fulfill({ json: job });
      }
      return route.fulfill({ json: accepted ? [job] : [] });
    }
    return route.fulfill({ json: [] });
  });

  await page.goto("/");
  await page.getByLabel("访问凭据", { exact: true }).fill("isolated-operator");
  await page.getByRole("button", { name: "进入平台", exact: true }).click();
  await expect(page.getByText("商家后台", { exact: true })).toBeVisible();
  await expect(page.locator(".sidebar")).toHaveCount(0);

  const jobs = page.getByRole("tab", { name: "批量计划", exact: true });
  await jobs.click();
  await expect(
    page.getByRole("columnheader", { name: "计划编号", exact: true }),
  ).toBeVisible();
  await page.getByRole("button", { name: "选择销售规格", exact: true }).click();
  await page
    .getByRole("row")
    .filter({ hasText: "测试规格" })
    .getByRole("checkbox")
    .check();
  await page.getByRole("button", { name: "创建批量计划", exact: true }).click();
  const dialog = page.getByRole("dialog", {
    name: "创建批量计划",
    exact: true,
  });
  await dialog
    .getByLabel("计划名称", { exact: true })
    .fill(job.definition.name);
  await dialog.getByRole("combobox", { name: "经营动作", exact: true }).click();
  await page
    .locator(".ant-select-dropdown:visible")
    .getByText("批量上架", { exact: true })
    .click();
  await dialog.getByLabel("经营原因", { exact: true }).fill("验收计划");
  await dialog.getByRole("button", { name: "确认提交", exact: true }).click();

  await expect(jobs).toHaveAttribute("aria-selected", "true");
  await expect(
    page.getByRole("cell", { name: job.definition.name, exact: true }),
  ).toBeVisible();
  expect(jobBodies).toEqual([
    expect.objectContaining({
      name: job.definition.name,
      action: "PUBLISH",
      storeId: "store-test",
      targets: [{ skuId: "sku-test", expectedRevision: 1 }],
    }),
  ]);

  await page.evaluate(() => {
    location.hash = "recovery?store=store-test";
  });
  await expect(
    page.getByRole("button", { name: "进入商品经营", exact: true }),
  ).toBeVisible();
  expect(requests.some((path) => path.startsWith("/v1/admin/"))).toBe(false);
});
