import {
  useEffect,
  useRef,
  useState,
  type ButtonHTMLAttributes,
  type ReactNode,
} from 'react';
import { createPortal } from 'react-dom';
import { cn } from '../utils';

export const WORKSPACE_TOOLBAR_PRIMARY_ID = 'workspace-toolbar-primary';
export const WORKSPACE_TOOLBAR_ACTIONS_ID = 'workspace-toolbar-actions';

type WorkspaceToolbarProps = {
  primary: ReactNode;
  children?: ReactNode;
};

export function WorkspaceToolbar({ primary, children }: WorkspaceToolbarProps) {
  const [targets, setTargets] = useState<{
    primary: HTMLElement | null;
    actions: HTMLElement | null;
  } | null>(null);
  const targetsRef = useRef(targets);

  useEffect(() => {
    targetsRef.current = targets;
  }, [targets]);

  useEffect(() => {
    const resolveTargets = () => {
      const nextTargets = {
        primary: document.getElementById(WORKSPACE_TOOLBAR_PRIMARY_ID),
        actions: document.getElementById(WORKSPACE_TOOLBAR_ACTIONS_ID),
      };
      const currentTargets = targetsRef.current;

      if (
        currentTargets?.primary !== nextTargets.primary ||
        currentTargets?.actions !== nextTargets.actions
      ) {
        targetsRef.current = nextTargets;
        setTargets(nextTargets);
      }
    };

    resolveTargets();

    // Toolbar metadata and route content load independently. Observe the shell
    // so a DataWindow can attach when its toolbar mounts after the page, and
    // detach cleanly when navigation replaces that toolbar.
    const observer = new MutationObserver(resolveTargets);
    observer.observe(document.body, { childList: true, subtree: true });

    return () => observer.disconnect();
  }, []);

  if (targets?.primary && targets.actions) {
    return (
      <>
        {createPortal(primary, targets.primary)}
        {children ? createPortal(children, targets.actions) : null}
      </>
    );
  }

  return (
    <div className="sticky top-0 z-30 min-h-[64px] border-b border-slate-800 bg-[#252f3e] shadow-sm">
      <div className="flex min-h-[64px] flex-wrap items-center gap-3 px-6 py-3">
        <div className="flex min-w-0 flex-1 flex-wrap items-center gap-3">
          {primary}
        </div>
        {children ? (
          <div className="ml-auto flex flex-wrap items-center justify-end gap-2">
            {children}
          </div>
        ) : null}
      </div>
    </div>
  );
}

type WorkspaceToolbarButtonProps = ButtonHTMLAttributes<HTMLButtonElement> & {
  tone?: 'primary' | 'outline' | 'danger';
};

export function WorkspaceToolbarButton({
  className,
  tone = 'outline',
  type = 'button',
  ...props
}: WorkspaceToolbarButtonProps) {
  return (
    <button
      type={type}
      className={cn(
        'inline-flex h-10 shrink-0 items-center justify-center gap-2 rounded-md border px-4 text-sm font-medium transition disabled:cursor-not-allowed disabled:opacity-45',
        tone === 'primary' &&
          'border-[#FF9935] bg-[#FF9935] text-white hover:bg-[#e7882d]',
        tone === 'outline' &&
          'border-slate-500 bg-transparent text-white hover:bg-white/10',
        tone === 'danger' &&
          'border-rose-400/70 bg-transparent text-rose-100 hover:bg-rose-500/15',
        className
      )}
      {...props}
    />
  );
}
