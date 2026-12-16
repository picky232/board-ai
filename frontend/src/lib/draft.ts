import type { DraftResult } from "./types";

// AI 도우미 → 글쓰기 화면으로 초안을 넘긴다. 주소(query)에 넣지 않는 이유: 본문 구성이 길고 새로고침·공유 때 다시 채워지면 안 된다.
const KEY = "board-draft";
const EVENT = "board-draft";

export function saveDraft(draft: DraftResult) {
  sessionStorage.setItem(KEY, JSON.stringify(draft));
  window.dispatchEvent(new Event(EVENT)); // 이미 글쓰기 화면이면 페이지가 다시 안 열리므로 알린다
}

/** 넘겨받은 초안을 한 번만 꺼낸다. */
export function takeDraft(): DraftResult | null {
  const raw = sessionStorage.getItem(KEY);
  if (!raw) return null;
  sessionStorage.removeItem(KEY);
  try {
    return JSON.parse(raw) as DraftResult;
  } catch {
    return null;
  }
}

/** 초안이 들어올 때마다(처음 열 때 포함) apply를 부른다. 해제 함수를 돌려준다. */
export function onDraft(apply: (draft: DraftResult) => void) {
  const check = () => {
    const draft = takeDraft();
    if (draft) apply(draft);
  };
  check();
  window.addEventListener(EVENT, check);
  return () => window.removeEventListener(EVENT, check);
}
