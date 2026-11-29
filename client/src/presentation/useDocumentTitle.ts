import { useEffect } from 'react';

/** Each screen names itself in the tab and for screen readers announcing the page change. */
export function useDocumentTitle(title: string): void {
  useEffect(() => {
    document.title = `${title} · ReliefLink`;
  }, [title]);
}
