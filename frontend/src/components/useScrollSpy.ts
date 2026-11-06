import { useEffect, useState } from 'react';

export interface ScrollSpyOptions {
  /** Height of the sticky app header in px; sections count as "in view" only below it. */
  offset?: number;
  /** Turn the observer off, e.g. while the nav is hidden. Default true. */
  enabled?: boolean;
  /** Change this when sections mount late (after loading) so they get observed. */
  refreshKey?: unknown;
}

/**
 * Returns the id of the section currently in view: the last section whose top has passed a line
 * at `offset` plus 30% of the viewport. At the bottom of the page the last visible section wins, so short
 * final sections can still become active. IntersectionObserver only triggers the recalculation;
 * there are no scroll listeners. Returns `undefined` until something is measured or when disabled.
 */
export function useScrollSpy(ids: readonly string[], { offset = 0, enabled = true, refreshKey }: ScrollSpyOptions = {}) {
  const [active, setActive] = useState<string | undefined>(undefined);
  const key = ids.join('|');

  useEffect(() => {
    if (!enabled || typeof IntersectionObserver === 'undefined') return;
    const sectionIds = key.split('|');
    const elements = sectionIds.map((id) => document.getElementById(id)).filter((el): el is HTMLElement => el !== null);
    if (elements.length === 0) return;

    const update = () => {
      const line = offset + window.innerHeight * 0.3;
      const atBottom = window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 2;
      let current: string | undefined;
      for (const el of elements) {
        const { top } = el.getBoundingClientRect();
        if (top <= line || (atBottom && top < window.innerHeight)) current = el.id;
      }
      setActive(current ?? elements[0].id);
    };

    // Many thresholds so the callback fires as sections move through the viewport, not just on entry and exit.
    const observer = new IntersectionObserver(update, {
      rootMargin: `-${offset}px 0px 0px 0px`,
      threshold: Array.from({ length: 21 }, (_, i) => i / 20),
    });
    elements.forEach((el) => observer.observe(el));
    return () => observer.disconnect();
  }, [key, offset, enabled, refreshKey]);

  return enabled ? active : undefined;
}
