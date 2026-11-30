package com.lrj.commerce.store.management.infrastructure.persistence;

import com.lrj.commerce.store.management.api.StoreOpeningApi;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 只访问当前租户的开店资料，写入由门店状态及乐观版本约束。 */
@Mapper
public interface StoreOpeningMapper {

	void insert(@Param("tenant") String tenant, @Param("input") StoreOpeningApi.Draft input,
			@Param("category") String category);

	StoreOpeningApi.Opening find(@Param("tenant") String tenant, @Param("id") String id);

	/** 锁住当前版本，避免把并发更新之前的快照当作本次变更前值。 */
	StoreOpeningApi.Opening lock(@Param("tenant") String tenant, @Param("id") String id);

	int revise(@Param("tenant") String tenant, @Param("id") String id,
			@Param("input") StoreOpeningApi.Revision input, @Param("category") String category);

	int open(@Param("tenant") String tenant, @Param("id") String id,
			@Param("actor") String actor, @Param("input") StoreOpeningApi.Activation input);

	/** 提交动作只能使用可编辑版本，材料和提交身份与阶段一并落库。 */
	int submit(@Param("tenant") String tenant, @Param("id") String id, @Param("actor") String actor,
			@Param("input") StoreOpeningApi.Submission input);

	/** 保存当前轮次决定，SQL也核对阶段、提交人和版本。 */
	int review(@Param("tenant") String tenant, @Param("id") String id, @Param("actor") String actor,
			@Param("input") StoreOpeningApi.Review input, @Param("status") StoreOpeningApi.ReviewStatus status,
			@Param("decisionId") String decisionId);

	/** 只查受托商家下通过开店流程保存的记录。 */
	List<StoreOpeningApi.Opening> applications(@Param("tenant") String tenant, @Param("actor") String actor,
			@Param("after") String after, @Param("limit") int limit);

	/** 查询同租户待办并限制返回量。 */
	List<StoreOpeningApi.Opening> reviewQueue(@Param("tenant") String tenant, @Param("after") String after,
			@Param("limit") int limit);

	/** 读取平台字典的二级叶子，两级都需要启用。 */
	List<StoreOpeningApi.Category> categories();

	/** 锁定有效类目及父级直到写入结束，避免审核记录引用已停用定义。 */
	String categoryLabel(@Param("code") String code);
}
