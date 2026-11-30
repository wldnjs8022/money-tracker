import { useEffect } from "react";

const APP_NAME = "가계부";

/**
 * Names the page in the tab and history ("계좌 · 가계부"). Screen readers announce client
 * navigations through the title change, so every route sets one.
 */
export function useDocumentTitle(title: string | null) {
  useEffect(() => {
    document.title = title ? `${title} · ${APP_NAME}` : APP_NAME;
  }, [title]);
}
