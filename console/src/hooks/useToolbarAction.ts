import { useEffect, useRef } from 'react';
import { useCustomEventListener } from 'react-custom-events';

export type ToolbarAction = (() => void | Promise<void>) | undefined;

// Zone Items own presentation; each screen supplies its action and availability.
export function useToolbarAction(signal: string, action: ToolbarAction) {
  const mountedButtons = useRef(new Set<HTMLButtonElement>());
  useCustomEventListener(signal, () => { if (action) void action(); });
  useCustomEventListener<{ instance?: HTMLButtonElement | null }>(`${signal}_load`, ({ instance }) => {
    if (instance) { mountedButtons.current.add(instance); instance.disabled = !action; }
  });
  useEffect(() => {
    // Toolbar nodes can survive navigation between screens.
    const buttons = document.querySelectorAll<HTMLButtonElement>('button[data-toolbar-signal]');
    buttons.forEach(button => {
      if (button.dataset.toolbarSignal === signal) mountedButtons.current.add(button);
    });
    const mounted = mountedButtons.current;
    mounted.forEach(button => { button.disabled = !action; });
    return () => { mounted.forEach(button => { button.disabled = true; }); };
  }, [signal, action]);
}
