import {
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
  type RefObject,
} from 'react';
import { createPortal } from 'react-dom';

export type PopupPosition = 'top' | 'bottom' | 'left' | 'right';

export interface PopupRectangle {
  top: number;
  left: number;
  width: number;
  height: number;
}

export interface PopupCoordinates {
  top: number;
  left: number;
}

interface PopupProps {
  visible: boolean;
  onClose: () => void;
  children: React.ReactNode;
  position?: PopupPosition;
  targetRef: RefObject<HTMLElement>;
  scrollable?: boolean;
}

const POPUP_GAP = 8;
const VIEWPORT_PADDING = 12;

const clamp = (value: number, minimum: number, maximum: number): number =>
  Math.min(Math.max(value, minimum), Math.max(minimum, maximum));

export function calculatePopupCoordinates(
  target: PopupRectangle,
  popup: Pick<PopupRectangle, 'width' | 'height'>,
  viewport: { width: number; height: number },
  position: PopupPosition,
  gap = POPUP_GAP,
  padding = VIEWPORT_PADDING
): PopupCoordinates {
  const targetCenterX = target.left + target.width / 2;
  const targetCenterY = target.top + target.height / 2;
  let top = target.top + target.height + gap;
  let left = targetCenterX - popup.width / 2;

  if (position === 'top') {
    top = target.top - popup.height - gap;
  } else if (position === 'left') {
    top = targetCenterY - popup.height / 2;
    left = target.left - popup.width - gap;
  } else if (position === 'right') {
    top = targetCenterY - popup.height / 2;
    left = target.left + target.width + gap;
  }

  if (position === 'bottom' && top + popup.height > viewport.height - padding) {
    top = target.top - popup.height - gap;
  } else if (position === 'top' && top < padding) {
    top = target.top + target.height + gap;
  } else if (
    position === 'right' &&
    left + popup.width > viewport.width - padding
  ) {
    left = target.left - popup.width - gap;
  } else if (position === 'left' && left < padding) {
    left = target.left + target.width + gap;
  }

  return {
    top: clamp(top, padding, viewport.height - popup.height - padding),
    left: clamp(left, padding, viewport.width - popup.width - padding),
  };
}

export const CustomPopup = ({
  visible,
  onClose,
  children,
  position = 'bottom',
  targetRef,
  scrollable = false,
}: PopupProps) => {
  const popupRef = useRef<HTMLDivElement>(null);
  const [popupStyle, setPopupStyle] = useState<PopupCoordinates | null>(null);

  useLayoutEffect(() => {
    const updatePosition = () => {
      const targetElement = targetRef.current;
      const popupElement = popupRef.current;
      if (!targetElement || !popupElement) return;

      setPopupStyle(
        calculatePopupCoordinates(
          targetElement.getBoundingClientRect(),
          popupElement.getBoundingClientRect(),
          { width: window.innerWidth, height: window.innerHeight },
          position
        )
      );
    };

    if (visible) {
      setPopupStyle(null);
      updatePosition();
      window.addEventListener('scroll', updatePosition, true);
      window.addEventListener('resize', updatePosition);
    }

    return () => {
      window.removeEventListener('scroll', updatePosition, true);
      window.removeEventListener('resize', updatePosition);
    };
  }, [visible, targetRef, position]);

  useEffect(() => {
    const handleOutsideClick = (event: MouseEvent) => {
      if (
        popupRef.current &&
        !popupRef.current.contains(event.target as Node) &&
        !targetRef.current?.contains(event.target as Node)
      ) {
        onClose();
      }
    };

    if (visible) {
      document.addEventListener('mousedown', handleOutsideClick);
    } else {
      document.removeEventListener('mousedown', handleOutsideClick);
    }

    return () => document.removeEventListener('mousedown', handleOutsideClick);
  }, [visible, onClose, targetRef]);

  if (!visible) return null;

  return createPortal(
    <div
      ref={popupRef}
      className={`fixed z-50 rounded-lg border bg-white p-4 text-sm shadow-lg${scrollable ? ' max-h-[calc(100dvh-24px)] max-w-[calc(100vw-24px)] overflow-auto overscroll-contain [overflow-wrap:anywhere]' : ''}`}
      tabIndex={scrollable ? 0 : undefined}
      style={
        popupStyle
          ? popupStyle
          : { top: 0, left: 0, visibility: 'hidden' as const }
      }
    >
      {children}
    </div>,
    document.body
  );
};
