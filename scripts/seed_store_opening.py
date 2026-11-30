"""用独立演示身份走真实审核流程，支持续跑与历史门店。"""

import json
from urllib.error import HTTPError
from urllib.parse import urlencode, urlsplit
from urllib.request import Request, urlopen


def ensure_demo_store(base, access, store_id, merchant_id, name):
    if urlsplit(base).hostname not in ("127.0.0.1", "localhost"):
        raise SystemExit("Demo store fixtures require a local API.")
    opening = "/v1/admin/store-openings/" + store_id
    reference = "DEMO-" + store_id
    category = "HOME_STORAGE"

    def request(path, body=None, *, step="read", actor="adminToken", optional=False):
        data = json.dumps(body).encode() if body is not None else None
        req = Request(base + path, data=data, headers={
            "Authorization": "Bearer " + access[actor],
            "Content-Type": "application/json",
            "Idempotency-Key": "demo-opening-" + store_id + "-" + step,
        })
        try:
            with urlopen(req, timeout=15) as response:
                return json.load(response)
        except HTTPError as error:
            if optional and error.code == 404:
                return None
            raise SystemExit(f"Demo store {step} failed with HTTP {error.code}; credentials omitted.")

    record = request(opening, optional=True)
    if record is None:
        # V95 前直开的门店没有开店资料，按准确的店铺编号确认后直接沿用。
        directory = request("/v1/admin/stores?" + urlencode({"q": store_id, "limit": 100}))
        existing = next((row for row in directory if row["storeId"] == store_id), None)
        if existing is not None:
            if existing["merchantId"] == merchant_id and existing["status"] == "ACTIVE":
                return existing
            raise SystemExit(f"Demo store {store_id} is already reserved or unavailable.")
        record = request("/v1/admin/store-openings", {
            "storeId": store_id, "merchantId": merchant_id, "name": name,
            "subjectType": "ENTERPRISE", "categoryCode": category,
        }, step="draft")
    if record["merchantId"] != merchant_id:
        raise SystemExit(f"Demo store {store_id} belongs to another merchant.")
    if record["status"] == "ACTIVE":
        return record
    if record["reviewStatus"] == "DRAFT" and record["name"] == name and record.get("categoryCode") == category:
        record = request(opening + "/submit", {
            "expectedVersion": record["version"], "evidenceReference": reference,
        }, step="submit")
    if record["evidenceReference"] != reference:
        raise SystemExit(f"Demo store {store_id} has different application materials.")
    if record["reviewStatus"] == "SUBMITTED":
        record = request(opening + "/review", {
            "expectedVersion": record["version"], "decision": "APPROVE",
            "reason": "独立演示身份确认店铺测试资料",
        }, step="review", actor="reviewerToken")
    if record["reviewStatus"] != "APPROVED":
        raise SystemExit(f"Demo store {store_id} requires manual review before activation.")
    return request(opening + "/open", {"expectedVersion": record["version"]}, step="open")
