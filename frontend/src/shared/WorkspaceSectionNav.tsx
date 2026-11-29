import { Button } from "antd";
/** 页内定位保留路由、查询和表单值，并将键盘焦点交给目标标题。 */
export function WorkspaceSectionNav({
  label,
  sections,
  current,
  onSelect,
}: {
  label: string;
  sections: ReadonlyArray<{ id: string; label: string }>;
  current?: string;
  onSelect: (id: string) => void;
}) {
  return (
    <nav className="workspace-section-nav" aria-label={label}>
      {sections.map(({ id, label: text }) => (
        <Button
          key={id}
          type="text"
          aria-controls={id}
          aria-current={current === id ? "location" : undefined}
          onClick={() => {
            const heading = document.getElementById(id);
            if (!heading) return;
            onSelect(id);
            heading.focus({ preventScroll: true });
            heading.scrollIntoView({ block: "start" });
          }}
        >
          {text}
        </Button>
      ))}
    </nav>
  );
}
