import { Button, Segmented } from "antd";
import type { ReactNode } from "react";
import { useRouteState } from "../shared/routeState";

const designs = {
  minimal: { label: "现代简约", purpose: "快速概览，直接查找目标记录。" },
  operations: { label: "高密度运营", purpose: "优先查看异常和处理队列。" },
  analytics: { label: "数据驱动", purpose: "先看经营趋势或当前结果组成。" },
} as const;

type Design = keyof typeof designs;

export function useDesignPreview(defaultDesign?: Design) {
  const [value, setDesign] = useRouteState("design", "");
  const comparison =
    defaultDesign && Object.hasOwn(designs, value)
      ? (value as Design)
      : undefined;
  return {
    design: comparison ?? defaultDesign,
    comparison,
    open: () => setDesign(defaultDesign ?? ""),
    close: () => setDesign(""),
    select: (next: string) => setDesign(next),
  };
}

export function DesignPreviewBar({
  comparison,
  close,
  select,
  extra,
}: ReturnType<typeof useDesignPreview> & { extra?: ReactNode }) {
  if (!comparison) return null;
  return (
    <div className="design-preview-switch">
      <span>方案比较</span>
      <Segmented
        aria-label="设计方案"
        options={Object.entries(designs).map(([value, design]) => ({
          label: design.label,
          value,
        }))}
        value={comparison}
        onChange={select}
      />
      <span className="design-preview-purpose">
        {designs[comparison].purpose}
      </span>
      {extra}
      <Button type="text" onClick={close}>
        退出预览
      </Button>
    </div>
  );
}
