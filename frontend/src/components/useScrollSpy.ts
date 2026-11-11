import { useEffect, useState } from 'react';

export interface ScrollSpyOptions {
  offset?: number;
  enabled?: boolean;
  refreshKey?: unknown;
}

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

    const observer = new IntersectionObserver(update, {
      rootMargin: `-${offset}px 0px 0px 0px`,
      threshold: Array.from({ length: 21 }, (_, i) => i / 20),
    });
    elements.forEach((el) => observer.observe(el));
    return () => observer.disconnect();
  }, [key, offset, enabled, refreshKey]);

  return enabled ? active : undefined;
}
