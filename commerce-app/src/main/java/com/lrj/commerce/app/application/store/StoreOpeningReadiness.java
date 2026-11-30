package com.lrj.commerce.app.application.store;

import com.lrj.commerce.fulfillment.api.FulfillmentApi;
import com.lrj.commerce.runtime.api.identity.Actor;
import com.lrj.commerce.store.management.api.StoreOpeningApi;
import com.lrj.commerce.store.management.api.StoreApi;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.stereotype.Service;

/** 就绪面板只读经营事实，启用店铺与各经营能力分别展示。 */
@Service
public class StoreOpeningReadiness {

	private final StoreOpeningApi openings;
	private final FactsMapper mapper;

	public StoreOpeningReadiness(StoreOpeningApi openings, FactsMapper mapper) {
		this.openings = openings;
		this.mapper = mapper;
	}

	public record Facts(boolean catalogGrant, boolean activeSku, boolean sellableSku,
			boolean sandboxPayment, boolean realPayment, boolean sandboxDelivery, boolean realDelivery) {
	}

	public record Readiness(String storeId, boolean active, boolean centralActor, Facts facts) {
	}

	/** 同一份开店授权定义可见范围，读取后再核对授权，防止撤权后返回结果。 */
	public Readiness read(Actor actor, String storeId) {
		var opening = openings.detail(actor, storeId);
		var facts = mapper.forStore(actor.tenantId(), storeId, opening.merchantId(), FulfillmentApi.SANDBOX_PROVIDER);
		var current = openings.detail(actor, storeId);
		return new Readiness(storeId, StoreApi.Status.ACTIVE.name().equals(current.status()), actor.executionId() != null, facts);
	}

	/** 同库经营就绪投影，当前门店范围由开店用例按可信身份决定。 */
	@Mapper
	public interface FactsMapper {
		Facts forStore(@Param("tenant") String tenant, @Param("store") String store, @Param("merchant") String merchant,
				@Param("sandboxFulfillmentProvider") String sandboxFulfillmentProvider);
	}
}
