ALTER TABLE store_record
  ADD COLUMN opening_review_status VARCHAR(24) NULL COMMENT '独立于门店状态的申请审核阶段，旧记录按现状读取',
  ADD COLUMN opening_evidence_ref VARCHAR(64) NULL COMMENT '受控资质原件所在系统的材料编号',
  ADD COLUMN opening_submitted_by VARCHAR(64) NULL COMMENT '提交当前审核轮次的可信主体',
  ADD COLUMN opening_submitted_at DATETIME(3) NULL COMMENT '当前审核轮次提交时间UTC',
  ADD COLUMN opening_decision_id VARCHAR(64) NULL COMMENT '本轮审核决定的稳定编号',
  ADD COLUMN opening_reviewed_by VARCHAR(64) NULL COMMENT '审核决定操作人',
  ADD COLUMN opening_reviewed_at DATETIME(3) NULL COMMENT '审核决定时间UTC',
  ADD COLUMN opening_review_reason VARCHAR(256) NULL COMMENT '审核通过、退回或驳回的理由',
  ADD KEY ix_store_opening_review(tenant_id,opening_review_status,store_id),
  ADD CONSTRAINT ck_store_opening_review CHECK (
    opening_review_status IS NULL OR (
      opening_subject_type IS NOT NULL
      AND opening_review_status IN ('DRAFT','SUBMITTED','CHANGES_REQUESTED','REJECTED','APPROVED')
      AND (opening_review_status = 'DRAFT' OR (opening_evidence_ref IS NOT NULL AND opening_submitted_by IS NOT NULL AND opening_submitted_at IS NOT NULL))
      AND ((opening_review_status IN ('DRAFT','SUBMITTED') AND opening_decision_id IS NULL)
        OR (opening_review_status IN ('CHANGES_REQUESTED','REJECTED','APPROVED') AND opening_decision_id IS NOT NULL
          AND opening_reviewed_by IS NOT NULL AND opening_reviewed_at IS NOT NULL AND opening_review_reason IS NOT NULL))
    )
  );

ALTER TABLE store_operator_grant
  DROP CHECK ck_operator_grant,
  MODIFY COLUMN permission VARCHAR(32) NOT NULL COMMENT 'CATALOG商品管理或STORE_OPENING商家自助开店',
  ADD CONSTRAINT ck_operator_grant CHECK (
    version>=0 AND ((resource_type IN ('MERCHANT','STORE') AND permission='CATALOG')
      OR (resource_type='MERCHANT' AND permission='STORE_OPENING'))
  );
