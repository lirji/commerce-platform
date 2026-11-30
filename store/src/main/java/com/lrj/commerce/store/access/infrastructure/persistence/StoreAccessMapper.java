package com.lrj.commerce.store.access.infrastructure.persistence;

import org.apache.ibatis.annotations.*;
import java.util.List;
import com.lrj.commerce.store.access.api.StoreAccessApi;
import com.lrj.commerce.store.management.api.StoreApi;

/** 授权及范围过滤均在SQL绑定可信主体，避免先查全店再在页面过滤。 */
@Mapper
public interface StoreAccessMapper {

	void insert(@Param("tenant") String tenant, @Param("input") StoreAccessApi.Create input);

	StoreAccessApi.Grant find(@Param("tenant") String tenant, @Param("id") String id);

	int change(@Param("tenant") String tenant, @Param("id") String id, @Param("input") StoreAccessApi.Change input);

	List<StoreAccessApi.Grant> list(@Param("tenant") String tenant, @Param("after") String after,
			@Param("limit") int limit, @org.apache.ibatis.annotations.Param("filter") com.lrj.commerce.runtime.api.validation.ListFilter filter);

	/** 既有内部读取保留无筛选语义。 */
	default List<StoreAccessApi.Grant> list(@Param("tenant") String tenant, @Param("after") String after,
			@Param("limit") int limit) {
		return list(tenant, after, limit, com.lrj.commerce.runtime.api.validation.ListFilter.none());
	}

	boolean allowed(@Param("tenant") String tenant, @Param("actor") String actor, @Param("store") String store,
			@Param("merchant") String merchant);

	List<StoreApi.View> stores(@Param("tenant") String tenant, @Param("actor") String actor,
			@Param("after") String after, @Param("limit") int limit);

	/** 按可信身份读取显式授予的商家开店权限。 */
	String openingGrant(@Param("tenant") String tenant, @Param("actor") String actor,
			@Param("merchant") String merchant, @Param("lock") boolean lock);

	/** 只投影已授权商家的选择项。 */
	List<com.lrj.commerce.store.management.api.StoreOpeningApi.MerchantOption> openingMerchants(
			@Param("tenant") String tenant, @Param("actor") String actor, @Param("after") String after,
			@Param("limit") int limit, @Param("query") String query);

}
