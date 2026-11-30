package com.lrj.commerce.store.access.api;

import com.lrj.commerce.runtime.api.validation.ListFilter;
import com.lrj.commerce.runtime.api.identity.Actor;
import java.util.List;
import com.lrj.commerce.store.management.api.StoreApi;

/** 资源授权是店铺域能力，调用方必须同时限定租户和实际资源。 */
public interface StoreAccessApi {
	/** 商品和开店授权独立授予，已有商品授权不扩权。 */
	enum Permission { CATALOG, STORE_OPENING }

	/** 对门店范围和商家范围使用稳定资源代码。 */
	enum ResourceType { STORE, MERCHANT }

	record Create(String grantId, String actorId, String resourceType, String resourceId, String permission,
			String reason) {
	}

	record Change(long expectedVersion, boolean active, String reason) {
	}

	record Grant(String grantId, String actorId, String resourceType, String resourceId, String permission,
			boolean active, long version, String reason) {
	}

	Grant create(Actor actor, String key, Create input);

	Grant change(Actor actor, String key, String id, Change input);

	List<Grant> list(Actor actor, String after, int limit);

	/** 只读条件保持当前业务授权边界。 */
	List<Grant> list(Actor actor, String after, int limit, ListFilter filter);

	List<StoreApi.View> stores(Actor actor, String after, int limit);

	/** 读取或写入商品前检查；普通会员不能使用经营端口。 */
	void requireCatalog(Actor actor, String storeId);

	/** 只返回拥有开店授权且仍可经营的商家。 */
	List<com.lrj.commerce.store.management.api.StoreOpeningApi.MerchantOption> openingMerchants(Actor actor, String after, int limit, String query);

	/** 修改开店申请时锁住当前授权直到命令提交。 */
	void requireOpening(Actor actor, String merchantId, boolean lock);

}
