package com.lrj.commerce.store.access.application;

import com.lrj.commerce.runtime.api.validation.ListFilter;
import com.lrj.commerce.store.access.infrastructure.persistence.StoreAccessMapper;
import com.lrj.commerce.merchant.api.MerchantApi;
import com.lrj.commerce.kernel.*;
import org.springframework.stereotype.Service;
import java.util.List;
import com.lrj.commerce.store.access.api.StoreAccessApi;
import com.lrj.commerce.store.management.api.StoreApi;
import com.lrj.commerce.store.management.api.StoreOpeningApi.MerchantOption;
import com.lrj.commerce.runtime.api.identity.Actor;
import com.lrj.commerce.runtime.api.identity.OperatorDirectory;
import com.lrj.commerce.runtime.api.validation.Inputs;
import com.lrj.commerce.runtime.command.Commands;

/** 平台管理员授予资源范围，运营主体没有转授或读取全租户数据的权力。 */
@Service
public class StoreAccessService implements StoreAccessApi {

	private final StoreAccessMapper mapper;

	private final StoreApi stores;

	private final MerchantApi merchants;

	private final OperatorDirectory identities;

	private final Commands commands;

	private final CatalogAuthority authority;

	public StoreAccessService(StoreAccessMapper mapper, StoreApi stores, MerchantApi merchants,
			OperatorDirectory identities, Commands commands, CatalogAuthority authority) {
		this.mapper = mapper;
		this.stores = stores;
		this.merchants = merchants;
		this.identities = identities;
		this.commands = commands;
		this.authority = authority;
	}

	/** 商家范围包含后续新增店铺，选择时必须显式声明资源类型。 */
	public Grant create(Actor actor, String key, Create input) {
		authority.requireLegacyWrite(actor);
		actor.requireAdmin();
		Inputs.require(input != null, "授权不能为空");
		Identifiers.require(input.grantId());
		Identifiers.require(input.actorId());
		Identifiers.require(input.resourceId());
		Inputs.text(input.reason(), 256);
		boolean merchant = ResourceType.MERCHANT.name().equals(input.resourceType());
		Inputs.require(Permission.CATALOG.name().equals(input.permission()) && (merchant || ResourceType.STORE.name().equals(input.resourceType()))
				|| Permission.STORE_OPENING.name().equals(input.permission()) && merchant, "授权类型无效");
		return commands.run(actor, "store.grant", key, input, Grant.class, () -> {
			Inputs.require(identities.active(actor.tenantId(), input.actorId()), "需要本租户有效运营身份");
			if (input.resourceType().equals("STORE"))
				stores.requireActive(actor, input.resourceId());
			else
				merchants.requireActive(actor, input.resourceId());
			mapper.insert(actor.tenantId(), input);
			return mapper.find(actor.tenantId(), input.grantId());
		});
	}

	/** 撤销直接修改权威库，不依赖缓存失效通知。 */
	public Grant change(Actor actor, String key, String id, Change input) {
		authority.requireLegacyWrite(actor);
		actor.requireAdmin();
		Identifiers.require(id);
		Inputs.require(input != null && input.expectedVersion() >= 0, "版本无效");
		Inputs.text(input.reason(), 256);
		return commands.run(actor, "store.grant.status", key, new Object[] { id, input }, Grant.class, () -> {
			var old = Inputs.found(mapper.find(actor.tenantId(), id));
			if (input.active())
				Inputs.require(identities.active(actor.tenantId(), old.actorId()), "运营身份已失效");
			if (mapper.change(actor.tenantId(), id, input) != 1)
				throw new DomainException(DomainException.Code.CONFLICT, "授权版本已变化");
			return mapper.find(actor.tenantId(), id);
		});
	}

	/** 全租户授权列表仅平台管理员可见。 */
	public List<Grant> list(Actor actor, String after, int limit) {
		return list(actor, after, limit, ListFilter.none());
	}

	/** 只读条件先筛选再分页，保持原用例的权限复核。 */
	public List<Grant> list(Actor actor, String after, int limit, ListFilter filter) {
		filter.requireNoStatus();
		filter.requireNoTime();
		actor.requireAdmin();
		Inputs.page(after, limit);
		return mapper.list(actor.tenantId(), after, limit, filter);
	}

	/** 查询在数据库中过滤范围，撤销后不会返回旧目录。 */
	public List<StoreApi.View> stores(Actor actor, String after, int limit) {
		authority.requireLegacyRead(actor);
		Inputs.page(after, limit);
		if (actor.role() == Actor.Role.ADMIN)
			return stores.list(actor, after, limit);
		operator(actor);
		return mapper.stores(actor.tenantId(), actor.actorId(), after, limit);
	}

	/** 不可见店铺与跨租户资源由店铺API统一拒绝。 */
	public void requireCatalog(Actor actor, String id) {
		var store = stores.requireActive(actor, id);
		if (authority.require(actor, store)) return;
		if (actor.role() == Actor.Role.ADMIN)
			return;
		operator(actor);
		if (!mapper.allowed(actor.tenantId(), actor.actorId(), id, store.merchantId()))
			throw new DomainException(DomainException.Code.FORBIDDEN, "没有该店铺商品经营权限");
	}

	/** 列表只提供本租户授权商家的名称和标识。 */
	public List<MerchantOption> openingMerchants(Actor actor, String after, int limit, String query) {
		openingOperator(actor);
		Inputs.page(after, limit);
		return mapper.openingMerchants(actor.tenantId(), actor.actorId(), after, limit,
				query == null || query.isBlank() ? null : Inputs.text(query, 128).strip());
	}

	/** 开店授权独立检查，商品授权、尚未创建的店铺和跨租户身份不能借用。 */
	public void requireOpening(Actor actor, String merchantId, boolean lock) {
		openingOperator(actor);
		Identifiers.require(merchantId);
		if (mapper.openingGrant(actor.tenantId(), actor.actorId(), merchantId, lock) == null)
			throw new DomainException(DomainException.Code.FORBIDDEN, "没有该商家的开店申请权限");
	}

	private void openingOperator(Actor actor) {
		operator(actor);
		if (actor.executionId() != null)
			throw new DomainException(DomainException.Code.FORBIDDEN, "需要商家运营身份");
	}

	private void operator(Actor actor) {
		if (actor.role() != Actor.Role.OPERATOR)
			throw new DomainException(DomainException.Code.FORBIDDEN, "需要运营身份");
	}

}
