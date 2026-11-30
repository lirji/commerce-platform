package com.lrj.commerce.store.management.api;

import com.lrj.commerce.runtime.api.validation.ListFilter;
import com.lrj.commerce.runtime.api.identity.Actor;
import java.util.List;

/** Store边界只暴露不可变业务投影，表由本模块独占。 */
public interface StoreApi {

	/** 门店销售状态的持久化代码。 */
	enum Status { PENDING_OPEN, ACTIVE, FROZEN }

	record Create(String storeId, String merchantId, String name) {
	}

	record View(String storeId, String merchantId, String name, String status, long version) {
	}

	/** 同一命令重试返回原结果。 */
	View create(Actor actor, String key, Create input);

	/** 从可信租户限定资源，禁止跨租户访问。 */
	View requireActive(Actor actor, String id);

	/** 历史责任使用当前真实门店事实，冻结不取消既有订单或资金义务；仅可信 Owner 内部调用。 */
	View fact(Actor actor, String id);

	/** 中央许可提交时由Owner锁定真实门店版本，避免判权后归属变化。 */
	void lockCurrent(Actor actor, View expected);

	/** 历史订单读取专用标签，只接收订单 Owner 已授权的本页门店。 */
	record Label(String storeId, String name) {
	}

	/** 批量补足门店展示，不额外授予目录查询能力。 */
	List<Label> orderLabels(Actor actor, List<String> storeIds);

	/** 有界游标分页。 */
	List<View> list(Actor actor, String after, int limit);

	/** 只读查询条件，不改变既有数据权限或业务记录。 */
	List<View> list(Actor actor, String after, int limit, ListFilter filter);

	/** 认证会员可浏览租户店铺目录，成交另行校验状态。 */
	List<View> browse(Actor actor, String after, int limit);

}
