import { useEffect, useRef } from 'react';

interface UseSwipeNavigationOptions {
  tabs: readonly string[];
  activeTab: string;
  onSelectTab: (tab: string) => void;
  disabled?: boolean;
  minSwipeDistance?: number;
  edgeZonePx?: number;
  allowButtons?: boolean;
  allowInsideDialog?: boolean;
}

const STRICT_INTERACTIVE_TAGS = new Set(['INPUT', 'TEXTAREA', 'SELECT', 'OPTION']);
const DEFAULT_EDGE_ZONE_PX = 40;

function isScreenEdgeTouch(clientX: number, viewportWidth: number, edgeZonePx: number): boolean {
  if (viewportWidth <= 0) return false;
  return clientX <= edgeZonePx || clientX >= viewportWidth - edgeZonePx;
}

function isInsideEdgeSwipeOnlyTarget(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false;
  let el: HTMLElement | null = target;
  while (el) {
    if (el.dataset.edgeSwipeOnly === 'true') {
      return true;
    }
    el = el.parentElement;
  }
  return false;
}

function isInsideBlockedTarget(
  target: EventTarget | null,
  containerEl: HTMLElement,
  allowButtons: boolean,
  allowInsideDialog: boolean
): boolean {
  if (!(target instanceof HTMLElement)) return false;

  let el: HTMLElement | null = target;
  while (el) {
    if (
      STRICT_INTERACTIVE_TAGS.has(el.tagName) ||
      (!allowButtons && el.tagName === 'BUTTON') ||
      el.isContentEditable ||
      el.getAttribute('role') === 'slider' ||
      (!allowInsideDialog && el.getAttribute('role') === 'dialog') ||
      (el !== containerEl && el.dataset.noSwipe === 'true')
    ) {
      return true;
    }

    // Ignore horizontally scrollable regions
    if (el.scrollWidth > el.clientWidth + 4) {
      const style = window.getComputedStyle(el);
      const overflowX = style.overflowX;
      if (overflowX === 'auto' || overflowX === 'scroll') {
        return true;
      }
    }

    if (el === containerEl) break;
    el = el.parentElement;
  }

  return false;
}

/**
 * Lightweight horizontal swipe navigation between tabs, modals, and option switchers.
 * Never interferes with vertical scrolling, inputs, numeric keypads, sliders,
 * or horizontally scrollable elements.
 * Inside `data-edge-swipe-only="true"` regions (such as transaction history),
 * tab switching only activates when the swipe begins near the left or right screen edge.
 */
export function useSwipeNavigation(
  containerRef: React.RefObject<HTMLElement | null>,
  {
    tabs,
    activeTab,
    onSelectTab,
    disabled = false,
    minSwipeDistance = 64,
    edgeZonePx = DEFAULT_EDGE_ZONE_PX,
    allowButtons = false,
    allowInsideDialog = false,
  }: UseSwipeNavigationOptions
) {
  const activeTabRef = useRef(activeTab);
  const onSelectTabRef = useRef(onSelectTab);
  const disabledRef = useRef(disabled);

  useEffect(() => {
    activeTabRef.current = activeTab;
  }, [activeTab]);

  useEffect(() => {
    onSelectTabRef.current = onSelectTab;
  }, [onSelectTab]);

  useEffect(() => {
    disabledRef.current = disabled;
  }, [disabled]);

  useEffect(() => {
    const el = containerRef.current;
    if (!el) return;

    let startX = 0;
    let startY = 0;
    let startTime = 0;
    let tracking = false;

    const onTouchStart = (e: TouchEvent) => {
      if (disabledRef.current || e.touches.length !== 1) {
        tracking = false;
        return;
      }
      if (isInsideBlockedTarget(e.target, el, allowButtons, allowInsideDialog)) {
        tracking = false;
        return;
      }
      const touch = e.touches[0];
      const viewportWidth = window.innerWidth || el.clientWidth || 0;
      if (
        isInsideEdgeSwipeOnlyTarget(e.target) &&
        !isScreenEdgeTouch(touch.clientX, viewportWidth, edgeZonePx)
      ) {
        tracking = false;
        return;
      }
      startX = touch.clientX;
      startY = touch.clientY;
      startTime = Date.now();
      tracking = true;
    };

    const onTouchMove = (e: TouchEvent) => {
      if (!tracking || e.touches.length !== 1) return;
      const touch = e.touches[0];
      const dx = Math.abs(touch.clientX - startX);
      const dy = Math.abs(touch.clientY - startY);

      // Cancel horizontal swipe tracking early if user intends to scroll vertically
      if (dy > 16 && dy > dx * 0.9) {
        tracking = false;
      }
    };

    const onTouchEnd = (e: TouchEvent) => {
      if (!tracking || disabledRef.current || e.changedTouches.length !== 1) {
        tracking = false;
        return;
      }
      tracking = false;

      const touch = e.changedTouches[0];
      const deltaX = touch.clientX - startX;
      const deltaY = touch.clientY - startY;
      const elapsed = Date.now() - startTime;

      // Must be deliberate horizontal swipe and not too slow
      if (elapsed > 600) return;
      if (Math.abs(deltaX) < minSwipeDistance) return;
      if (Math.abs(deltaY) > Math.abs(deltaX) * 0.6) return;

      const currentIndex = tabs.indexOf(activeTabRef.current);
      if (currentIndex === -1) return;

      if (deltaX < 0 && currentIndex < tabs.length - 1) {
        // Swipe left -> next tab
        onSelectTabRef.current(tabs[currentIndex + 1]);
      } else if (deltaX > 0 && currentIndex > 0) {
        // Swipe right -> previous tab
        onSelectTabRef.current(tabs[currentIndex - 1]);
      }
    };

    const onTouchCancel = () => {
      tracking = false;
    };

    el.addEventListener('touchstart', onTouchStart, { passive: true });
    el.addEventListener('touchmove', onTouchMove, { passive: true });
    el.addEventListener('touchend', onTouchEnd, { passive: true });
    el.addEventListener('touchcancel', onTouchCancel, { passive: true });

    return () => {
      el.removeEventListener('touchstart', onTouchStart);
      el.removeEventListener('touchmove', onTouchMove);
      el.removeEventListener('touchend', onTouchEnd);
      el.removeEventListener('touchcancel', onTouchCancel);
    };
  }, [containerRef, tabs, minSwipeDistance, edgeZonePx, allowButtons, allowInsideDialog]);
}
