import type {
  AgentResult,
  AskAnswer,
  Comment,
  CreateCommentRequest,
  CreatePostRequest,
  PostDetail,
  PostPage,
  PostSummaryResult,
  ProblemDetail,
  RagSource,
} from "./types";

// 서버 컴포넌트는 백엔드를 직접 부르고, 브라우저는 next.config.ts의 rewrites를 거쳐 같은 출처로 부른다.
const BASE =
  typeof window === "undefined" ? (process.env.API_BASE_URL ?? "http://localhost:8080") : "";

export class ApiError extends Error {
  problem: ProblemDetail;

  constructor(problem: ProblemDetail) {
    super(problem.detail ?? "요청에 실패했습니다.");
    this.problem = problem;
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(BASE + path, { cache: "no-store", ...init });
  if (!res.ok) {
    // 프록시 오류 등으로 본문이 JSON이 아닐 수도 있다.
    const problem = await res.json().catch(() => ({ status: res.status }));
    throw new ApiError(problem);
  }
  return res.json();
}

function postJson<T>(path: string, body: unknown): Promise<T> {
  return request<T>(path, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
}

export function getPosts(page: number, size = 20): Promise<PostPage> {
  return request(`/api/posts?page=${page}&size=${size}`);
}

/** 없는 글이면 null. */
export async function getPost(id: string): Promise<PostDetail | null> {
  try {
    return await request<PostDetail>(`/api/posts/${id}`);
  } catch (e) {
    if (e instanceof ApiError && e.problem.status === 404) return null;
    throw e;
  }
}

export function createPost(body: CreatePostRequest): Promise<PostDetail> {
  return postJson("/api/posts", body);
}

export function createComment(postId: number, body: CreateCommentRequest): Promise<Comment> {
  return postJson(`/api/posts/${postId}/comments`, body);
}

export function getSuggestions(): Promise<string[]> {
  return request("/api/rag/suggestions");
}

export function getSummary(postId: number): Promise<PostSummaryResult> {
  return request(`/api/rag/summary/${postId}`);
}

/**
 * AI 도우미 질문. 서버가 SSE로 sources → delta(글자 조각)… → done 순서로 보낸다.
 * EventSource는 POST를 못 보내서 fetch 스트림을 직접 읽는다.
 */
export async function askStream(
  question: string,
  on: { sources: (s: RagSource[]) => void; delta: (text: string) => void },
): Promise<AskAnswer> {
  const res = await fetch(BASE + "/api/rag/ask", {
    method: "POST",
    headers: { "Content-Type": "application/json", Accept: "text/event-stream" },
    body: JSON.stringify({ question }),
  });
  if (!res.ok || !res.body) {
    const problem = await res.json().catch(() => ({ status: res.status }));
    throw new ApiError(problem);
  }
  const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
  let buffer = "";
  for (;;) {
    const { value, done } = await reader.read();
    if (done) break;
    buffer += value;
    // 이벤트는 빈 줄로 구분된다. 마지막 조각은 아직 덜 온 것일 수 있어서 남겨 둔다.
    const events = buffer.split("\n\n");
    buffer = events.pop() ?? "";
    for (const raw of events) {
      const event = raw.match(/^event:\s?(.*)$/m)?.[1];
      const data = raw
        .split("\n")
        .filter((line) => line.startsWith("data:"))
        .map((line) => line.replace(/^data:\s?/, ""))
        .join("\n");
      if (!event || !data) continue;
      const payload = JSON.parse(data);
      if (event === "sources") on.sources(payload);
      else if (event === "delta") on.delta(payload.text);
      else if (event === "done") return payload;
      else if (event === "error") throw new ApiError({ status: 503, detail: payload.detail });
    }
  }
  throw new ApiError({ status: 502, detail: "답변이 중간에 끊겼어요. 다시 시도해 주세요." });
}

/** 작성 점검: 비슷한 글(MCP detect_duplicate → get_post), 제목 개선안, 태그 추천. 1분 넘게 걸릴 수 있다. */
export function checkDraft(title: string, body: string): Promise<AgentResult> {
  return postJson("/api/agent/run", { title, body });
}

/** AI 도우미: 서버가 요청 유형(찾기·요약·질문·글쓰기 도움·범위 밖)을 나누고 맞는 MCP 도구로 처리한다. */
export function runAgent(message: string): Promise<AgentResult> {
  return postJson("/api/agent/run", { message });
}
