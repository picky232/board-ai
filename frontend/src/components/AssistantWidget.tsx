"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { saveDraft } from "@/lib/draft";
import { ApiError, getSuggestions, runAgent } from "@/lib/api";
import type { AgentResult, AgentType, AskAnswer, CommentHit, DraftResult, PostSummaryResult, SearchHit } from "@/lib/types";

const MAX_QUESTION = 500; // 백엔드 AskRequest의 @Size(max = 500)과 같아야 한다
const WARN_AT = 400;

/** 입력한 줄 수만큼 높이를 늘린다. 최대 높이(max-h)를 넘으면 안에서 스크롤된다. */
function resize(el: HTMLTextAreaElement) {
  el.style.height = "auto";
  el.style.height = `${el.scrollHeight}px`;
}

type Message =
  | { role: "user"; text: string }
  | { role: "assistant"; pending: boolean; result?: AgentResult; error?: string };

/**
 * 모든 화면 오른쪽 아래에 떠 있는 AI 도우미.
 * 페이지를 옮기지 않고 게시판을 보면서 바로 질문할 수 있게 한다.
 * 서버 에이전트(/api/agent/run)가 요청 유형을 나누고, 화면은 유형마다 다르게 그린다:
 * 찾기는 글 목록, 요약은 원글 링크 + 요약, 글쓰기 도움은 제목·구성·태그 카드, 질문은 답 + 참고한 글.
 * shortcut: 에이전트 응답은 한 번에 와서 예전 RAG 위젯처럼 글자가 흘러나오지 않는다. 질문은 2초 안팎(2026-12-16 측정)이라 일단 둔다.
 */
export default function AssistantWidget() {
  const [open, setOpen] = useState(false);
  const [messages, setMessages] = useState<Message[]>([]);
  const [suggestions, setSuggestions] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [length, setLength] = useState(0);
  const inputRef = useRef<HTMLTextAreaElement>(null);
  const logRef = useRef<HTMLDivElement>(null);
  const launcherRef = useRef<HTMLButtonElement>(null);
  const closeRef = useRef<HTMLButtonElement>(null);
  const wasOpen = useRef(false);

  // 열면 패널로, 닫으면 원형 버튼으로 포커스를 옮긴다(키보드 사용자가 길을 잃지 않게).
  useEffect(() => {
    if (open) closeRef.current?.focus();
    else if (wasOpen.current) launcherRef.current?.focus();
    wasOpen.current = open;
  }, [open]);

  // 처음 열 때 추천 질문을 한 번만 받아 온다.
  useEffect(() => {
    if (!open || suggestions.length > 0) return;
    getSuggestions().then(setSuggestions).catch(() => {});
  }, [open, suggestions.length]);

  // 새 글자가 붙으면 맨 아래로 스크롤
  useEffect(() => {
    logRef.current?.scrollTo({ top: logRef.current.scrollHeight });
  }, [messages]);

  // 마지막(답변 중인) 메시지를 결과로 바꾼다.
  function finishLast(done: Message) {
    setMessages((prev) => [...prev.slice(0, -1), done]);
  }

  async function ask(question: string) {
    const q = question.trim();
    if (!q || busy) return;
    setBusy(true);
    setMessages((prev) => [...prev, { role: "user", text: q }, { role: "assistant", pending: true }]);
    try {
      finishLast({ role: "assistant", pending: false, result: await runAgent(q) });
    } catch (e) {
      const detail = e instanceof ApiError ? e.problem.detail : undefined;
      finishLast({ role: "assistant", pending: false, error: detail ?? "답변을 가져오지 못했어요. 잠시 후 다시 시도해 주세요." });
    } finally {
      setBusy(false);
      inputRef.current?.focus();
    }
  }

  function send() {
    const input = inputRef.current;
    if (!input || busy) return;
    ask(input.value);
    input.value = "";
    setLength(0);
    resize(input);
  }

  function handleSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    send();
  }

  // Enter = 보내기, Shift+Enter = 줄바꿈. 한글 조합 중 Enter는 글자 확정이라 보내지 않는다.
  function handleKeyDown(e: React.KeyboardEvent<HTMLTextAreaElement>) {
    if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
      e.preventDefault();
      send();
    }
  }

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
          className="fixed bottom-24 right-4 z-50 flex h-[min(44rem,calc(100dvh-8rem))] w-[min(28rem,calc(100vw-2rem))] flex-col rounded-2xl border border-gray-200 bg-white shadow-xl"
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

          <div
            ref={logRef}
            role="log"
            aria-live="polite"
            aria-label="대화 내용"
            className="flex-1 space-y-3 overflow-y-auto px-4 py-3 text-sm"
          >
            <p className="rounded-lg bg-gray-100 px-3 py-2">
              안녕하세요! 개발 공부 질문에 답하고, 글을 찾거나 요약하고, 글쓰기를 도와드려요.
            </p>
            {messages.length === 0 && suggestions.length > 0 && (
              <ul aria-label="추천 질문" className="flex flex-wrap gap-2">
                {suggestions.map((s) => (
                  <li key={s}>
                    <button
                      type="button"
                      onClick={() => ask(s)}
                      className="rounded-full border border-indigo-200 px-3 py-1 text-left text-indigo-700 hover:bg-indigo-50"
                    >
                      {s}
                    </button>
                  </li>
                ))}
              </ul>
            )}
            {messages.map((m, i) =>
              m.role === "user" ? (
                <p key={i} className="ml-8 rounded-lg bg-indigo-600 px-3 py-2 text-white">
                  {m.text}
                </p>
              ) : (
                <Reply key={i} message={m} />
              ),
            )}
          </div>

          <form onSubmit={handleSubmit} className="border-t border-gray-200 p-3">
            <div className="flex items-end gap-2">
              <label htmlFor="assistant-question" className="sr-only">질문 (Enter로 보내기, Shift+Enter로 줄바꿈)</label>
              <textarea
                ref={inputRef}
                id="assistant-question"
                name="question"
                rows={1}
                maxLength={MAX_QUESTION}
                autoComplete="off"
                onChange={(e) => {
                  setLength(e.target.value.length);
                  resize(e.target);
                }}
                onKeyDown={handleKeyDown}
                aria-describedby={length >= WARN_AT ? "assistant-count" : undefined}
                placeholder="질문, 글 찾기, 요약, 글쓰기 도움을 요청해 보세요"
                className="max-h-36 min-w-0 flex-1 resize-none overflow-y-auto rounded-lg border border-gray-300 px-3 py-2 text-sm leading-5"
              />
              <button
                type="submit"
                disabled={busy}
                className="rounded-lg bg-indigo-600 px-3 py-2 text-sm text-white disabled:cursor-not-allowed disabled:opacity-50"
              >
                {busy ? "답변 중" : "질문"}
              </button>
            </div>
            {/* 거의 다 찼을 때만 보여 준다. 서버도 500자 넘으면 400으로 거절한다. */}
            {length >= WARN_AT && (
              <p
                id="assistant-count"
                aria-live="polite"
                className={`mt-1 text-xs ${length >= MAX_QUESTION ? "text-red-600" : "text-gray-500"}`}
              >
                {length >= MAX_QUESTION
                  ? `최대 ${MAX_QUESTION}자까지 입력할 수 있어요`
                  : `남은 글자 ${MAX_QUESTION - length}자`}
              </p>
            )}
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
        <svg aria-hidden="true" viewBox="0 0 24 24" className="h-7 w-7" fill="currentColor">
          {/* 반짝임 세 개: 많은 서비스가 AI 기능 표시로 쓰는 모양 */}
          <path d="M10 3.5c.3 0 .5.2.6.5l1 3.4a5 5 0 0 0 3.5 3.5l3.4 1c.3.1.5.3.5.6s-.2.5-.5.6l-3.4 1a5 5 0 0 0-3.5 3.5l-1 3.4a.6.6 0 0 1-1.2 0l-1-3.4a5 5 0 0 0-3.5-3.5l-3.4-1a.6.6 0 0 1 0-1.2l3.4-1a5 5 0 0 0 3.5-3.5l1-3.4c.1-.3.3-.5.6-.5Z" />
          <path d="M18.5 2c.2 0 .4.1.4.3l.4 1.3a2 2 0 0 0 1.4 1.4l1.3.4a.4.4 0 0 1 0 .8l-1.3.4a2 2 0 0 0-1.4 1.4l-.4 1.3a.4.4 0 0 1-.8 0l-.4-1.3a2 2 0 0 0-1.4-1.4l-1.3-.4a.4.4 0 0 1 0-.8l1.3-.4a2 2 0 0 0 1.4-1.4l.4-1.3c0-.2.2-.3.4-.3Z" />
          <path d="M18 15.5c.2 0 .3.1.3.2l.3 1a1.5 1.5 0 0 0 1 1l1 .3a.3.3 0 0 1 0 .6l-1 .3a1.5 1.5 0 0 0-1 1l-.3 1a.3.3 0 0 1-.6 0l-.3-1a1.5 1.5 0 0 0-1-1l-1-.3a.3.3 0 0 1 0-.6l1-.3a1.5 1.5 0 0 0 1-1l.3-1c0-.1.2-.2.3-.2Z" />
        </svg>
      </button>
    </>
  );
}

const TYPE_LABEL: Record<AgentType, string> = {
  QUESTION: "질문",
  SEARCH: "글 찾기",
  COMMENTS: "댓글 찾기",
  READ: "글 요약",
  WRITE_HELP: "글쓰기 도움",
  OUT_OF_SCOPE: "범위 밖",
  WRITE_CHECK: "작성 점검",
};

const bubble = "whitespace-pre-wrap rounded-lg bg-gray-100 px-3 py-2";

function PostLink({ id, title, cited }: { id: number; title: string; cited?: boolean }) {
  return (
    <Link
      href={`/posts/${id}`}
      className={`block truncate rounded border px-2 py-1 hover:bg-gray-50 ${
        cited ? "border-indigo-300 text-indigo-800" : "border-gray-200 text-gray-600"
      }`}
    >
      <span className="font-mono text-xs">#{id}</span> {title}
      {cited && <span className="ml-1 text-xs">(인용)</span>}
    </Link>
  );
}

/** 에이전트 답 하나. 규칙 분류(ROUTED)로 도구 결과(data)가 있으면 유형별 모양으로, 없으면 글로 보여 준다. */
function Reply({ message }: { message: Extract<Message, { role: "assistant" }> }) {
  if (message.pending) return <p className={`mr-4 ${bubble} text-gray-500`}>요청을 살펴보는 중…</p>;
  if (message.error || !message.result) {
    return <p className="mr-4 whitespace-pre-wrap rounded-lg bg-red-50 px-3 py-2 text-red-700">{message.error}</p>;
  }
  const r = message.result;
  // 도구 이름·걸린 시간은 사용자에게 의미가 없어 보여 주지 않는다(실행 로그 agent_runs에는 남는다).
  return (
    <div className="mr-4 space-y-1">
      <span className="inline-block rounded bg-indigo-50 px-1.5 py-0.5 text-xs text-indigo-700">{TYPE_LABEL[r.type]}</span>
      <ReplyBody r={r} />
      {r.steps
        .filter((s) => !s.ok && s.message && s.message !== r.answer)
        .map((s, i) => (
          <p key={i} className="text-xs text-red-600">{s.message}</p>
        ))}
    </div>
  );
}

/** 본문 일부를 한 줄로: 마크다운 기호와 줄바꿈을 걷어 낸다. */
function oneLine(s: string) {
  return s.replace(/[#*`>|]+/g, " ").replace(/\s+/g, " ").trim();
}

function ReplyBody({ r }: { r: AgentResult }) {
  if (r.type === "OUT_OF_SCOPE") {
    return <p className="whitespace-pre-wrap rounded-lg bg-amber-50 px-3 py-2 text-amber-800">{r.answer}</p>;
  }
  if (r.stopReason !== "ROUTED" || r.data == null) return <p className={bubble}>{r.answer}</p>;

  if (r.type === "COMMENTS") {
    const hits = r.data as CommentHit[];
    if (hits.length === 0) return <p className={bubble}>조건에 맞는 댓글이 없어요.</p>;
    return (
      <section aria-label="찾은 댓글" className="space-y-1">
        <h3 className="text-xs font-medium text-gray-500">찾은 댓글 {hits.length}개</h3>
        <ul className="space-y-2">
          {hits.map((c, i) => (
            <li key={`${c.postId}-${i}`} className="space-y-1">
              <p className={bubble}>
                <span className="font-medium">{c.author}</span>: {c.body}
              </p>
              <PostLink id={c.postId} title={c.postTitle} />
            </li>
          ))}
        </ul>
      </section>
    );
  }

  if (r.type === "SEARCH") {
    const hits = r.data as SearchHit[];
    if (hits.length === 0) return <p className={bubble}>조건에 맞는 글이 없어요.</p>;
    return (
      <section aria-label="찾은 글" className="space-y-2">
        <div className={`${bubble} space-y-2`}>
          <p>{r.answer.split("\n")[0]}</p>
          <ul className="space-y-1.5">
            {hits.map((h) => (
              <li key={h.id}>
                <p className="font-semibold">{h.title}</p>
                {h.snippet && <p className="text-gray-700">{oneLine(h.snippet)}</p>}
              </li>
            ))}
          </ul>
        </div>
        <h3 className="text-xs font-medium text-gray-500">참고한 글</h3>
        <ul className="space-y-1">
          {hits.map((h) => (
            <li key={h.id}>
              <PostLink id={h.id} title={h.title} />
              {h.match === "MEANING" && <p className="px-2 text-xs text-indigo-600">뜻이 비슷한 글</p>}
              {h.tags.length > 0 && <p className="px-2 text-xs text-gray-400">{h.tags.map((t) => `#${t}`).join(" ")}</p>}
            </li>
          ))}
        </ul>
      </section>
    );
  }

  if (r.type === "READ") {
    const s = r.data as PostSummaryResult;
    return (
      <div className="space-y-1">
        <PostLink id={s.postId} title="원글 보기" />
        <p className={bubble}>{s.summary}</p>
      </div>
    );
  }

  if (r.type === "WRITE_HELP") {
    const d = r.data as DraftResult;
    return (
      <section aria-label="글쓰기 제안" className="space-y-2 rounded-lg border border-gray-200 px-3 py-2">
        <div>
          <h3 className="text-xs font-medium text-gray-500">제목 제안</h3>
          <p className="font-medium">{d.title}</p>
        </div>
        {d.outline.length > 0 && (
          <div>
            <h3 className="text-xs font-medium text-gray-500">구성</h3>
            <ol className="list-decimal space-y-0.5 pl-5">
              {d.outline.map((line) => (
                <li key={line}>{line}</li>
              ))}
            </ol>
          </div>
        )}
        {d.tags.length > 0 && (
          <div>
            <h3 className="text-xs font-medium text-gray-500">태그</h3>
            <p>{d.tags.map((t) => `#${t.name}${t.existing ? "" : "(새 태그)"}`).join(" ")}</p>
          </div>
        )}
        <UseDraftButton draft={d} />
      </section>
    );
  }

  // 질문: 답 + 참고한 글 (예전 RAG 위젯과 같은 모양)
  const a = r.data as AskAnswer;
  return (
    <div className="space-y-2">
      {a.status === "GENERAL" && (
        <p className="text-xs text-amber-700">
          게시판 글에서 답을 찾지 못해 일반 지식으로 답했어요. 틀릴 수 있으니 확인해 주세요.
        </p>
      )}
      <p className={bubble}>{a.answer}</p>
      {a.sources.length > 0 && (
        <section aria-label={a.status === "GENERAL" ? "관련 게시글" : "참고한 게시글"} className="space-y-1">
          <h3 className="text-xs font-medium text-gray-500">{a.status === "GENERAL" ? "관련 게시글" : "참고한 게시글"}</h3>
          <ul className="space-y-1">
            {a.sources.map((src) => (
              <li key={src.postId}>
                <PostLink id={src.postId} title={src.title} cited={a.citedPostIds.includes(src.postId)} />
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  );
}

/** 초안을 글쓰기 화면의 입력칸(제목·본문·태그)에 채운다. 이미 글쓰기 화면이면 그 자리에서 채운다. */
function UseDraftButton({ draft }: { draft: DraftResult }) {
  const router = useRouter();
  return (
    <button
      type="button"
      onClick={() => {
        saveDraft(draft);
        router.push("/write");
      }}
      className="rounded bg-indigo-600 px-3 py-1 text-xs text-white hover:bg-indigo-700"
    >
      이 초안으로 글쓰기
    </button>
  );
}
