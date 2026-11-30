package com.lrj.commerce.app.http.commerce;

import com.lrj.commerce.app.configuration.security.SecurityConfiguration;
import com.lrj.commerce.runtime.api.identity.Actor;
import com.lrj.commerce.runtime.audit.OperationAudit;
import com.lrj.commerce.store.management.api.StoreOpeningApi;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 开店草稿与确认入口和旧目录命令并存，沿用权威运营身份。 */
@RestController
@RequestMapping("/v1")
public class StoreOpeningController {
	private final StoreOpeningApi openings;
	private final com.lrj.commerce.app.application.store.StoreOpeningReadiness readiness;

	public StoreOpeningController(StoreOpeningApi openings,
			com.lrj.commerce.app.application.store.StoreOpeningReadiness readiness) {
		this.openings = openings;
		this.readiness = readiness;
	}

	/** 新店在拥有门店商品分类前即可获取平台经营类目。 */
	@GetMapping({"/admin/store-opening-categories", "/operations/store-applications/categories"})
	public List<StoreOpeningApi.Category> categories(@AuthenticationPrincipal Actor actor) {
		return openings.categories(actor);
	}

	/** 保存待开店资料。 */
	@PostMapping({"/admin/store-openings", "/operations/store-applications"})
	public StoreOpeningApi.Opening draft(@AuthenticationPrincipal Actor actor,
			@RequestHeader("Idempotency-Key") String key, @RequestBody StoreOpeningApi.Draft input,
			HttpServletRequest request) {
		return openings.draft(actor, key, input, SecurityConfiguration.trace(request));
	}

	/** 读取可继续办理的店铺资料。 */
	@GetMapping({"/admin/store-openings/{storeId}", "/operations/store-applications/{storeId}"})
	public StoreOpeningApi.Opening detail(@AuthenticationPrincipal Actor actor, @PathVariable String storeId) {
		return openings.detail(actor, storeId);
	}

	/** 查本店铺开店动作，租户与实际授权均由开店用例校验。 */
	@GetMapping("/admin/store-openings/{storeId}/operation-audits")
	public OperationAudit.Page history(@AuthenticationPrincipal Actor actor, @PathVariable String storeId,
			@RequestParam(required = false) String cursor, HttpServletRequest request) {
		return openings.history(actor, storeId, SecurityConfiguration.trace(request), cursor);
	}

	/** 按资料版本补正草稿。 */
	@PostMapping({"/admin/store-openings/{storeId}/revise", "/operations/store-applications/{storeId}/revise"})
	public StoreOpeningApi.Opening revise(@AuthenticationPrincipal Actor actor,
			@RequestHeader("Idempotency-Key") String key, @PathVariable String storeId,
			@RequestBody StoreOpeningApi.Revision input, HttpServletRequest request) {
		return openings.revise(actor, key, storeId, input, SecurityConfiguration.trace(request));
	}

	/** 记录审核依据并显式启用门店。 */
	@PostMapping("/admin/store-openings/{storeId}/open")
	public StoreOpeningApi.Opening open(@AuthenticationPrincipal Actor actor,
			@RequestHeader("Idempotency-Key") String key, @PathVariable String storeId,
			@RequestBody StoreOpeningApi.Activation input, HttpServletRequest request) {
		return openings.open(actor, key, storeId, input, SecurityConfiguration.trace(request));
	}

	/** 商家列表只返回获得专项开店授权的对象。 */
	@GetMapping("/operations/store-applications/merchants")
	public List<StoreOpeningApi.MerchantOption> applicantMerchants(@AuthenticationPrincipal Actor actor,
			@RequestParam(defaultValue = "") String after, @RequestParam(defaultValue = "50") int limit,
			@RequestParam(required = false) String q) {
		return openings.applicantMerchants(actor, after, limit, q);
	}

	/** 商家申请保存在其商家范围内，允许刷新后续办。 */
	@GetMapping("/operations/store-applications")
	public List<StoreOpeningApi.Opening> applications(@AuthenticationPrincipal Actor actor,
			@RequestParam(defaultValue = "") String after, @RequestParam(defaultValue = "50") int limit) {
		return openings.applications(actor, after, limit);
	}

	/** 待审列表仅供具备租户开店权限的员工。 */
	@GetMapping("/admin/store-openings")
	public List<StoreOpeningApi.Opening> reviewQueue(@AuthenticationPrincipal Actor actor,
			@RequestParam(defaultValue = "") String after, @RequestParam(defaultValue = "50") int limit) {
		return openings.reviewQueue(actor, after, limit);
	}

	/** 申请人提交材料引用和当前版本。 */
	@PostMapping({"/admin/store-openings/{storeId}/submit", "/operations/store-applications/{storeId}/submit"})
	public StoreOpeningApi.Opening submit(@AuthenticationPrincipal Actor actor, @RequestHeader("Idempotency-Key") String key,
			@PathVariable String storeId, @RequestBody StoreOpeningApi.Submission input, HttpServletRequest request) {
		return openings.submit(actor, key, storeId, input, SecurityConfiguration.trace(request));
	}

	/** 审核决定交由用例校验授权和独立审核人。 */
	@PostMapping("/admin/store-openings/{storeId}/review")
	public StoreOpeningApi.Opening review(@AuthenticationPrincipal Actor actor, @RequestHeader("Idempotency-Key") String key,
			@PathVariable String storeId, @RequestBody StoreOpeningApi.Review input, HttpServletRequest request) {
		return openings.review(actor, key, storeId, input, SecurityConfiguration.trace(request));
	}

	/** 查询店铺当前真实经营事实，联调与实际成交分别报告。 */
	@GetMapping({"/admin/store-openings/{storeId}/readiness", "/operations/store-applications/{storeId}/readiness"})
	public com.lrj.commerce.app.application.store.StoreOpeningReadiness.Readiness readiness(
			@AuthenticationPrincipal Actor actor, @PathVariable String storeId) {
		return readiness.read(actor, storeId);
	}
}
