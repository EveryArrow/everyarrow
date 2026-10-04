import type { KeyboardEvent, ReactNode } from 'react';
import type {
  ProjectWorkspaceNodeId,
  ProjectWorkspaceTab,
} from '../../../../projects/types';

interface ProjectWorkspaceTabsProps {
  tabs: ProjectWorkspaceTab[];
  activeTabId: ProjectWorkspaceNodeId;
  onSelect: (tabId: ProjectWorkspaceNodeId) => void;
  children: ReactNode;
}

export default function ProjectWorkspaceTabs({
  tabs,
  activeTabId,
  onSelect,
  children,
}: ProjectWorkspaceTabsProps) {
  const handleKeyDown = (
    event: KeyboardEvent<HTMLButtonElement>,
    index: number
  ) => {
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') {
      return;
    }
    event.preventDefault();
    const offset = event.key === 'ArrowRight' ? 1 : -1;
    const nextIndex = (index + offset + tabs.length) % tabs.length;
    onSelect(tabs[nextIndex].id);
    const tabList = event.currentTarget.parentElement;
    const nextButton =
      tabList?.querySelectorAll<HTMLButtonElement>('[role="tab"]')[nextIndex];
    nextButton?.focus();
  };

  return (
    <section
      className="flex min-h-0 flex-1 flex-col"
      aria-label="Project work area"
    >
      <div
        role="tablist"
        aria-label="Open project views"
        className="flex min-h-11 items-end gap-1 overflow-x-auto border-b border-slate-200 bg-white px-3"
      >
        {tabs.map((tab, index) => (
          <button
            key={tab.id}
            type="button"
            role="tab"
            aria-selected={tab.id === activeTabId}
            tabIndex={tab.id === activeTabId ? 0 : -1}
            onClick={() => onSelect(tab.id)}
            onKeyDown={(event) => handleKeyDown(event, index)}
            className={`whitespace-nowrap border-b-2 px-4 py-2 text-sm font-medium focus:outline-none focus-visible:ring-2 focus-visible:ring-orange-500 ${
              tab.id === activeTabId
                ? 'border-orange-500 text-slate-950'
                : 'border-transparent text-slate-500 hover:text-slate-800'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>
      <div
        role="tabpanel"
        aria-label={tabs.find((tab) => tab.id === activeTabId)?.label}
        className="min-h-0 flex-1 overflow-auto bg-slate-50 p-4 sm:p-6"
      >
        {children}
      </div>
    </section>
  );
}
