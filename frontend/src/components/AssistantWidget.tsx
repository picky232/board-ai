"use client";

import { useEffect, useRef, useState } from "react";

/**
 * 모든 화면 오른쪽 아래에 떠 있는 AI 도우미.
 * 페이지를 옮기지 않고 게시판을 보면서 바로 질문할 수 있게 한다. RAG 연결은 Day 3.
 */
export default function AssistantWidget() {
  const [open, setOpen] = useState(false);
  const launcherRef = useRef<HTMLButtonElement>(null);
  const closeRef = useRef<HTMLButtonElement>(null);
  const wasOpen = useRef(false);

  // 열면 패널로, 닫으면 원형 버튼으로 포커스를 옮긴다(키보드 사용자가 길을 잃지 않게).
  useEffect(() => {
    if (open) closeRef.current?.focus();
    else if (wasOpen.current) launcherRef.current?.focus();
    wasOpen.current = open;
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") setOpen(false);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [open]);

  return (
    <>
      {open && (
        <section
          id="assistant-panel"
          role="dialog"
          aria-labelledby="assistant-title"
          className="fixed bottom-24 right-4 z-50 flex max-h-[70vh] w-[min(24rem,calc(100vw-2rem))] flex-col rounded-2xl border border-gray-200 bg-white shadow-xl"
        >
          <header className="flex items-center justify-between border-b border-gray-200 px-4 py-3">
            <h2 id="assistant-title" className="font-semibold">AI 도우미</h2>
            <button
              ref={closeRef}
              type="button"
              onClick={() => setOpen(false)}
              aria-label="AI 도우미 닫기"
              className="rounded p-1 text-gray-500 hover:bg-gray-100"
            >
              <svg aria-hidden="true" viewBox="0 0 20 20" className="h-5 w-5" fill="currentColor">
                <path d="M5.3 4.3a1 1 0 0 1 1.4 0L10 7.6l3.3-3.3a1 1 0 1 1 1.4 1.4L11.4 9l3.3 3.3a1 1 0 0 1-1.4 1.4L10 10.4l-3.3 3.3a1 1 0 0 1-1.4-1.4L8.6 9 5.3 5.7a1 1 0 0 1 0-1.4Z" />
              </svg>
            </button>
          </header>

          <div className="flex-1 space-y-4 overflow-y-auto px-4 py-3 text-sm">
            <p className="rounded-lg bg-gray-100 px-3 py-2">
              안녕하세요! 게시판 글을 찾아보고 정리하는 걸 도와드릴게요.
            </p>
            <p role="status" className="rounded-lg bg-amber-50 px-3 py-2 text-amber-800">
              Day 3에 RAG가 연결되면 사용할 수 있어요
            </p>
            <section aria-labelledby="assistant-sources" className="space-y-1">
              <h3 id="assistant-sources" className="font-medium text-gray-700">참고 게시글</h3>
              <p className="text-gray-400">답변에 참고한 게시글이 여기에 표시돼요.</p>
            </section>
          </div>

          <form className="border-t border-gray-200 p-3">
            <fieldset disabled className="flex gap-2">
              <label htmlFor="assistant-question" className="sr-only">질문</label>
              <input
                id="assistant-question"
                name="question"
                placeholder="게시판 내용에 대해 질문해 보세요"
                className="min-w-0 flex-1 rounded-lg border border-gray-300 px-3 py-2 text-sm disabled:cursor-not-allowed disabled:bg-gray-50"
              />
              <button
                type="submit"
                className="rounded-lg bg-indigo-600 px-3 py-2 text-sm text-white disabled:cursor-not-allowed disabled:opacity-50"
              >
                질문
              </button>
            </fieldset>
          </form>
        </section>
      )}

      <button
        ref={launcherRef}
        type="button"
        onClick={() => setOpen((v) => !v)}
        aria-label={open ? "AI 도우미 닫기" : "AI 도우미 열기"}
        aria-expanded={open}
        aria-controls="assistant-panel"
        className="fixed bottom-6 right-4 z-50 flex h-14 w-14 items-center justify-center rounded-full bg-indigo-600 text-white shadow-lg hover:bg-indigo-700 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-indigo-600"
      >
        <svg aria-hidden="true" viewBox="0 0 24 24" className="h-7 w-7" fill="none" stroke="currentColor" strokeWidth="1.8">
          <path strokeLinejoin="round" d="M4 5.5A2.5 2.5 0 0 1 6.5 3h11A2.5 2.5 0 0 1 20 5.5v8a2.5 2.5 0 0 1-2.5 2.5H10l-4.5 4v-4h0A1.5 1.5 0 0 1 4 14.5z" />
          <path strokeLinecap="round" d="M9 9.5h.01M12 9.5h.01M15 9.5h.01" strokeWidth="2.4" />
        </svg>
      </button>
    </>
  );
}
