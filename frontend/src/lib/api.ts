import type {
  Comment,
  CreateCommentRequest,
  CreatePostRequest,
  PostDetail,
  PostPage,
  ProblemDetail,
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
