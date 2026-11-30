package com.lrj.commerce.fulfillment.api;

import com.lrj.commerce.runtime.api.validation.ListFilter;
import com.lrj.commerce.runtime.api.identity.Actor;
import java.util.List;

/** 履约单与售后阻拦共用数据库行锁，避免退款获批后又发货。 */
public interface FulfillmentApi {

	/** 本地履约适配器写入的渠道代码，用于区分沙箱签收和真实签收。 */
	String SANDBOX_PROVIDER = "SANDBOX_WMS";

	record View(String orderId, String status, String trackingNo, String provider, boolean blocked, long version) {
	}

	/** 运营详情沿用本域读权限，归属从原订单获取。 */
	record Detail(String orderId, String status, String trackingNo, String provider, boolean blocked,
			long version, String storeId) {
	}

	/** 以原编号读取当前事实，写岗位资格独立。 */
	Detail adminDetail(Actor actor, String id);

	record Ship(String trackingNo) {
	}

	View read(Actor actor, String order);

	List<View> list(Actor actor, String after, int limit);

	/** 只读查询条件，不改变既有数据权限或业务记录。 */
	List<View> list(Actor actor, String after, int limit, ListFilter filter);

	View ship(Actor actor, String key, String order, Ship input);

	View deliver(Actor actor, String key, String order);

	/** 售后在同事务内先锁履约，再创建申请；返回是否必须退货。 */
	boolean holdForAftersale(String tenant, String order);

	/** 驳回解除阻拦；未发货退款成功后永久取消履约。 */
	void finishAftersale(String tenant, String order, boolean refunded);

}
