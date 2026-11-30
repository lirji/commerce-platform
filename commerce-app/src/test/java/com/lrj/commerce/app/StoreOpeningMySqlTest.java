package com.lrj.commerce.app;

import static org.junit.jupiter.api.Assertions.*;

import com.lrj.commerce.runtime.serialization.JsonCodec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 用真实 MySQL 和 HTTP 保护待开店隔离、并发开通、幂等以及旧客户端兼容。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "commerce.store-opening.fixture-provisioning=false")
class StoreOpeningMySqlTest {
	private static final String OPENINGS = "/v1/admin/store-openings";
	private static final String STORE_PATH = OPENINGS + "/fresh-store";
	private static final String MERCHANT = "housewares";
	private static final Map<String, Object> DRAFT = Map.of("storeId", "fresh-store", "merchantId", MERCHANT,
			"name", "新店", "subjectType", "INDIVIDUAL", "category", "家居");

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		String url = System.getenv("COMMERCE_TEST_DB_URL");
		if (url == null || !url.contains("/commerce_test_20260923?"))
			throw new IllegalStateException("必须使用隔离测试库");
		registry.add("spring.datasource.url", () -> url);
		registry.add("spring.datasource.username", () -> System.getenv("COMMERCE_DB_USER"));
		registry.add("spring.datasource.password", () -> System.getenv("COMMERCE_DB_PASSWORD"));
		registry.add("commerce.workers-enabled", () -> false);
	}

	@Autowired JdbcTemplate jdbc;
	@LocalServerPort int port;

	private final HttpClient http = HttpClient.newHttpClient();
	private final JsonMapper json = JsonMapper.builder().build();
	private String admin;
	private String tenant;
	private String reviewer;
	private String member;
	private String otherAdmin;

	record Reply(int status, JsonNode body) {
	}

	@BeforeEach
	void prepareMerchant() throws Exception {
		tenant = "store-opening-" + UUID.randomUUID();
		admin = credential(tenant, "owner", "ADMIN");
		reviewer = credential(tenant, "reviewer", "ADMIN");
		member = credential(tenant, "buyer", "MEMBER");
		otherAdmin = credential("other-" + UUID.randomUUID(), "other-owner", "ADMIN");
		assertEquals(200, post("/v1/admin/merchants", "merchant", Map.of("merchantId", MERCHANT, "name", "家居商家")).status());
	}

	@Test
	void draftIsRecoverableAndOpeningRequiresCurrentReviewedVersion() throws Exception {
		var categories = get("/v1/admin/store-opening-categories", admin);
		assertEquals(200, categories.status());
		assertTrue(categories.body().toString().contains("家居百货 / 家居收纳"));
		assertEquals(403, get("/v1/admin/store-opening-categories", member).status());
		assertEquals(400, post(OPENINGS, "root-category", Map.of("storeId", "bad-root", "merchantId", MERCHANT,
				"name", "大类", "subjectType", "ENTERPRISE", "categoryCode", "HOME")).status());
		assertEquals(400, post(OPENINGS, "unknown-category", Map.of("storeId", "bad-code", "merchantId", MERCHANT,
				"name", "未知类目", "subjectType", "ENTERPRISE", "categoryCode", "UNKNOWN")).status());
		assertEquals(400, post(OPENINGS, "bad-subject", Map.of("storeId", "invalid", "merchantId", MERCHANT,
				"name", "错误类型", "subjectType", 0, "category", "家居")).status());
		var draft = post(OPENINGS, "draft", DRAFT);
		assertEquals(200, draft.status(), draft.body().toString());
		assertEquals("PENDING_OPEN", draft.body().path("status").asText());
		assertEquals("家居", draft.body().path("category").asText());
		assertEquals(draft, post(OPENINGS, "draft", DRAFT));
		assertEquals("PENDING_OPEN", get("/v1/admin/stores?status=PENDING_OPEN", admin).body().path(0).path("status").asText());
		assertEquals(0, get("/v1/stores", member).body().size());
		assertEquals(409, get("/v1/catalog?storeId=fresh-store", member).status());
		assertEquals(403, get(STORE_PATH, member).status());
		assertEquals(404, get(STORE_PATH, otherAdmin).status());
		assertEquals(409, post(STORE_PATH + "/open", "no-review", Map.of("expectedVersion", 0)).status());
		var revise = post(STORE_PATH + "/revise", "revise", Map.of("expectedVersion", 0, "name", "修订后新店",
				"subjectType", "ENTERPRISE", "categoryCode", "HOME_STORAGE", "category", "由客户端伪造的名称"));
		assertEquals(200, revise.status(), revise.body().toString());
		var detail = get(STORE_PATH, admin).body();
		assertEquals("家居百货 / 家居收纳", detail.path("category").asText());
		assertEquals("HOME_STORAGE", detail.path("categoryCode").asText());
		assertEquals(409, post(STORE_PATH + "/open", "stale", Map.of("expectedVersion", 0, "reviewReference", "REVIEW-1")).status());

		String decision = approve(STORE_PATH, 1, "review");
		var request = Map.of("expectedVersion", 3, "reviewReference", decision);
		var first = send("POST", STORE_PATH + "/open", admin, "open-1", request);
		var second = send("POST", STORE_PATH + "/open", admin, "open-2", request);
		var replies = List.of(first.get(), second.get());
		assertEquals(List.of(200, 409), replies.stream().map(Reply::status).sorted().toList());
		var accepted = replies.stream().filter(reply -> reply.status() == 200).findFirst().orElseThrow();
		assertEquals("owner", accepted.body().path("openedBy").asText());
		assertEquals(decision, accepted.body().path("reviewReference").asText());
		assertEquals(accepted, post(STORE_PATH + "/open", first.get().status() == 200 ? "open-1" : "open-2", request));
		assertEquals(409, post(STORE_PATH + "/revise", "revise-opened", Map.of("expectedVersion", 2,
				"name", "不可修改", "subjectType", "ENTERPRISE", "category", "家居")).status());
		assertEquals("fresh-store", get("/v1/stores", member).body().path(0).path("storeId").asText());
		assertEquals(200, get("/v1/catalog?storeId=fresh-store", member).status());
		var history = get(STORE_PATH + "/operation-audits", admin);
		assertEquals(200, history.status(), history.body().toString());
		assertTrue(history.body().path("items").toString().contains("store.opening.draft"));
		assertTrue(history.body().path("items").toString().contains("store.opening.revise"));
		assertTrue(history.body().path("items").toString().contains("store.opening.open"));
		assertTrue(history.body().path("items").toString().contains("HOME_STORAGE"));
		assertEquals(404, get(STORE_PATH + "/operation-audits", otherAdmin).status());
		assertEquals(403, get(STORE_PATH + "/operation-audits", member).status());
	}

	@Test
	void legacyCreateCannotBypassReviewAndHistoricalActiveStoreIsReadable() throws Exception {
		var legacy = post("/v1/admin/stores", "legacy", Map.of("storeId", "legacy-store", "merchantId", MERCHANT,
				"name", "存量直建"));
		assertEquals(409, legacy.status(), legacy.body().toString());
		assertEquals(0, get("/v1/stores", member).body().size());
		jdbc.update("INSERT INTO store_record(tenant_id,store_id,merchant_id,name,status,version) VALUES(?,?,?,?,?,0)",
				tenant, "legacy-store", MERCHANT, "存量直建", "ACTIVE");
		assertEquals(404, get(OPENINGS + "/legacy-store", admin).status());
		assertEquals("legacy-store", get("/v1/stores", member).body().path(0).path("storeId").asText());
	}

	/** 同一平台树驱动开店和商品分类。归档分支后旧引用仍能读取，新引用被拒绝。 */
	@Test
	void platformDictionaryMaintainsThreeLevelsAndPreservesReferences() throws Exception {
		String tenant = "platform-" + UUID.randomUUID();
		String curator = credential(tenant, "category-owner", "PLATFORM_OPERATOR");
		String observer = credential(tenant, "category-observer", "PLATFORM_OPERATOR");
		jdbc.update("INSERT INTO platform_category_curator(tenant_id,actor_id) VALUES(?,'category-owner')", tenant);
		String platform = "/v1/platform/commerce-categories";
		String root = "TEST_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT);
		String group = root + "_GROUP";
		String leaf = root + "_LEAF";
		Map<String, Object> rootInput = Map.of("code", root, "name", root, "kind", "BRANCH", "sortOrder", 10, "reason", "增加一级分组");
		assertEquals(403, get(platform, admin).status());
		assertFalse(get(platform, observer).body().path("canEdit").asBoolean());
		assertEquals(403, send("POST", platform, observer, "denied", rootInput).get().status());
		assertTrue(get(platform, curator).body().path("canEdit").asBoolean());
		var created = send("POST", platform, curator, "root", rootInput).get();
		assertEquals(200, created.status(), created.body().toString());
		assertEquals(created, send("POST", platform, curator, "root", rootInput).get());
		assertEquals(200, send("POST", platform, curator, "group", Map.of(
				"code", group, "parentCode", root, "name", "二级分组", "kind", "BRANCH", "sortOrder", 10, "reason", "增加分组")).get().status());
		var terminal = send("POST", platform, curator, "leaf", Map.of(
				"code", leaf, "parentCode", group, "name", "三级细类", "kind", "LEAF", "sortOrder", 10, "reason", "增加末级")).get();
		assertEquals(200, terminal.status(), terminal.body().toString());
		assertEquals(3, terminal.body().path("depth").asInt());
		String optionPath = "/v1/admin/store-opening-categories";
		assertTrue(get(optionPath, admin).body().toString().contains(root + " / 二级分组 / 三级细类"));
		var draft = post(OPENINGS, "structured-draft", Map.of("storeId", "fresh-store", "merchantId", MERCHANT,
				"name", "开店测试", "subjectType", "ENTERPRISE", "categoryCode", leaf));
		assertEquals(200, draft.status(), draft.body().toString());
		String decision = approve(STORE_PATH, 0, "dictionary");
		assertEquals(200, post(STORE_PATH + "/open", "confirm", Map.of("expectedVersion", 2, "reviewReference", decision)).status());
		String localPath = "/v1/operations/catalog-categories";
		var mapped = post(localPath, "store-category", Map.of("storeId", "fresh-store", "categoryId", "local-category",
				"name", "店铺导航", "platformCategoryCode", leaf));
		assertEquals(200, mapped.status(), mapped.body().toString());
		assertEquals(leaf, mapped.body().path("platformCategoryCode").asText());
		var change = Map.of("name", "新分组名称", "expectedVersion", 0, "sortOrder", 15, "enabled", false, "reason", "暂停该分支");
		var stopped = send("POST", platform + "/" + group, curator, "stop", change).get();
		assertEquals(200, stopped.status(), stopped.body().toString());
		assertEquals(409, send("POST", platform + "/" + group, curator, "stale", change).get().status());
		assertFalse(get(optionPath, admin).body().toString().contains(leaf));
		assertEquals(400, post(localPath, "new-disabled-binding", Map.of("storeId", "fresh-store", "categoryId", "another",
				"name", "新的导航", "platformCategoryCode", leaf)).status());
		assertEquals(leaf, get(localPath + "?storeId=fresh-store", admin).body().path(0).path("platformCategoryCode").asText());
		var unbind = Map.of("storeId", "fresh-store", "expectedVersion", 0, "name", "店铺导航", "status", "ACTIVE",
				"reason", "解除已有平台引用", "clearPlatformCategory", true);
		assertEquals(200, post(localPath + "/local-category", "unbind", unbind).status());
		assertEquals(200, post(localPath + "/local-category", "unbind", unbind).status());
		String bindingHistory = localPath + "/local-category/operation-audits?storeId=fresh-store";
		var bindingAttempts = get(bindingHistory, admin);
		assertEquals(200, bindingAttempts.status(), bindingAttempts.body().toString());
		var bindingItems = bindingAttempts.body().path("items");
		assertEquals(3, bindingItems.size(), bindingItems.toString());
		assertEquals("REPLAYED", bindingItems.path(0).path("result").asText());
		assertEquals("catalog.category.unbind", bindingItems.path(1).path("action").asText());
		assertEquals(leaf, bindingItems.path(1).path("changes").path(0).path("before").asText());
		assertEquals("catalog.category.bind", bindingItems.path(2).path("action").asText());
		assertEquals(404, get(bindingHistory, otherAdmin).status());
		assertEquals(403, get(bindingHistory, member).status());
		assertEquals(root + " / 二级分组 / 三级细类", get(STORE_PATH, admin).body().path("category").asText());
		var history = get(platform + "/" + group + "/history", curator).body();
		assertEquals(2, history.size());
		assertEquals("暂停该分支", history.path(0).path("reason").asText());
		jdbc.update("UPDATE platform_category_curator SET active=FALSE WHERE tenant_id=?", tenant);
		assertEquals(403, send("POST", platform, curator, "root", rootInput).get().status());
	}

	/** 真实租户验证商家送审、补件、再次审核与就绪检查。 */
	@Test
	void merchantApplicationRequiresExplicitScopeAndReviewedEvidence() throws Exception {
		String applicant = credential(tenant, "merchant-operator", "OPERATOR");
		String applications = "/v1/operations/store-applications";
		var body = Map.of("merchantId", MERCHANT, "name", "门店自助申请", "subjectType", "ENTERPRISE", "categoryCode", "HOME_STORAGE");
		assertEquals(403, send("POST", applications, applicant, "no-grant", body).get().status());
		assertEquals(200, post("/v1/admin/store-grants", "grant", Map.of("grantId", "opening", "actorId", "merchant-operator",
				"resourceId", MERCHANT, "resourceType", "MERCHANT", "permission", "STORE_OPENING", "reason", "商家开店")).status());
		assertEquals(MERCHANT, get(applications + "/merchants?q=house", applicant).body().path(0).path("merchantId").asText());
		var draft = send("POST", applications, applicant, "merchant-draft", body).get();
		assertEquals(200, draft.status(), draft.body().toString());
		assertEquals(draft, send("POST", applications, applicant, "merchant-draft", body).get());
		String storeId = draft.body().path("storeId").asText();
		assertTrue(storeId.startsWith("store-"));
		String adminPath = OPENINGS + "/" + storeId;
		String applicantPath = applications + "/" + storeId;
		assertEquals(200, send("POST", applicantPath + "/submit", applicant, "first-submit",
				Map.of("expectedVersion", 0, "evidenceReference", "MATERIAL-REQ-1")).get().status());
		assertEquals(storeId, get(OPENINGS, reviewer).body().path(0).path("storeId").asText());
		var returned = send("POST", adminPath + "/review", reviewer, "return", Map.of("expectedVersion", 1,
				"decision", "RETURN", "reason", "请补充最新材料")).get();
		assertEquals(200, returned.status(), returned.body().toString());
		assertEquals("CHANGES_REQUESTED", get(applicantPath, applicant).body().path("reviewStatus").asText());
		assertEquals(409, post(adminPath + "/open", "premature", Map.of("expectedVersion", 2)).status());
		assertEquals(200, send("POST", applicantPath + "/submit", applicant, "second-submit",
				Map.of("expectedVersion", 2, "evidenceReference", "MATERIAL-REQ-2")).get().status());
		var reviewed = send("POST", adminPath + "/review", reviewer, "approve", Map.of("expectedVersion", 3,
				"decision", "APPROVE", "reason", "资料已核验")).get();
		assertEquals(200, reviewed.status(), reviewed.body().toString());
		assertEquals(409, post(adminPath + "/open", "forged", Map.of("expectedVersion", 4, "reviewReference", "OTHER")).status());
		assertEquals(200, post(adminPath + "/open", "open-approved", Map.of("expectedVersion", 4)).status());
		var readiness = get(applicantPath + "/readiness", applicant);
		assertEquals(200, readiness.status(), readiness.body().toString());
		assertTrue(readiness.body().path("active").asBoolean());
		assertFalse(readiness.body().path("facts").path("activeSku").asBoolean());
		assertEquals(200, post("/v1/admin/skus", "add-sku", Map.of("storeId", storeId, "skuId", "opening-sku", "title", "新店商品", "unitPrice", "9.00")).status());
		assertEquals(200, post("/v1/admin/inventory/receipts", "add-inventory", Map.of("storeId", storeId, "skuId", "opening-sku", "quantity", 1)).status());
		assertTrue(get(applicantPath + "/readiness", applicant).body().path("facts").path("sellableSku").asBoolean());
		assertEquals(200, post("/v1/admin/store-grants/opening/status", "revoke", Map.of("expectedVersion", 0, "active", false, "reason", "测试撤销")).status());
		assertEquals(403, get(applicantPath, applicant).status());
		assertEquals(0, get(applications, applicant).body().size());
	}

	private String approve(String path, int version, String key) throws Exception {
		assertEquals(200, post(path + "/submit", key + "-submit", Map.of("expectedVersion", version,
				"evidenceReference", "MATERIAL-VERIFIED")).status());
		var decision = Map.of("expectedVersion", version + 1, "decision", "APPROVE", "reason", "资料已核验");
		assertEquals(403, post(path + "/review", key + "-self", decision).status());
		var approved = send("POST", path + "/review", reviewer, key + "-approve", decision).get();
		assertEquals(200, approved.status(), approved.body().toString());
		assertEquals(approved, send("POST", path + "/review", reviewer, key + "-approve", decision).get());
		return approved.body().path("decisionId").asText();
	}

	private String credential(String tenant, String actor, String role) {
		String value = UUID.randomUUID().toString();
		jdbc.update("INSERT INTO platform_credential(token_hash,tenant_id,actor_id,role,expires_at) VALUES(?,?,?,?,?)",
				JsonCodec.hash(value), tenant, actor, role, Timestamp.from(Instant.now().plusSeconds(3600)));
		return value;
	}

	private Reply post(String path, String key, Object body) throws Exception {
		return send("POST", path, admin, key, body).get();
	}

	private Reply get(String path, String credential) throws Exception {
		return send("GET", path, credential, null, null).get();
	}

	private CompletableFuture<Reply> send(String method, String path, String token, String key, Object body) {
		var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(15));
		request.header("Authorization", "Bearer " + token);
		if (body != null) {
			request.header("Idempotency-Key", key);
			request.header("Content-Type", "application/json");
			request.method(method, HttpRequest.BodyPublishers.ofString(JsonCodec.write(body)));
		}
		return http.sendAsync(request.build(), HttpResponse.BodyHandlers.ofString())
				.thenApply(response -> new Reply(response.statusCode(), json.readTree(response.body())));
	}
}
