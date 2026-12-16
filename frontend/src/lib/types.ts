// 백엔드 PostDtos.java와 짝을 이루는 타입. 시각은 ISO-8601 UTC 문자열이다.

export type PostSummary = {
  id: number;
  title: string;
  author: string;
  tags: string[];
  createdAt: string;
};

export type PostPage = {
  items: PostSummary[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
};

export type Comment = {
  id: number;
  author: string;
  body: string;
  createdAt: string;
};

export type PostDetail = {
  id: number;
  title: string;
  body: string;
  author: string;
  tags: string[];
  createdAt: string;
  comments: Comment[];
};

export type CreatePostRequest = {
  title: string;
  body: string;
  author: string;
  tags: string[];
};

export type CreateCommentRequest = {
  author: string;
  body: string;
};

// RFC 9457 Problem Details. errors는 검증 실패(400)일 때만 온다.
export type ProblemDetail = {
  status: number;
  title?: string;
  detail?: string;
  errors?: Record<string, string>;
};

// 백엔드 RagAnswerService.Answer와 짝. grounded=true면 게시글 근거로 만든 답이다.
export type AskStatus = "ANSWERED" | "GENERAL" | "NO_MATCH" | "BLOCKED" | "SMALL_TALK";

export type RagSource = {
  postId: number;
  title: string;
  distance: number;
};

export type AskAnswer = {
  status: AskStatus;
  grounded: boolean;
  answer: string;
  sources: RagSource[];
  citedPostIds: number[];
  cached: boolean;
  elapsedMs: number;
};

export type PostSummaryResult = {
  postId: number;
  summary: string;
  cached: boolean;
};

// 백엔드 AgentService.Result와 짝. check는 작성 점검(WRITE_CHECK)일 때만 온다.
export type AgentType = "WRITE_CHECK" | "SEARCH" | "COMMENTS" | "READ" | "QUESTION" | "WRITE_HELP" | "OUT_OF_SCOPE";

export type AgentStep = {
  tool: string;
  args: Record<string, unknown>;
  ok: boolean;
  error: string | null; // 원문 "[코드] 안내" (개발자용)
  message: string | null; // 사용자에게 보여 줄 문장
  millis: number;
};

export type DuplicateCandidate = {
  postId: number;
  title: string;
  distance: number;
  level: "DUPLICATE" | "SIMILAR";
  snippet: string;
};

export type WriteCheckReport = {
  verdict: "DUPLICATE_SUSPECTED" | "SIMILAR_EXISTS" | "NO_SIMILAR" | null;
  candidates: DuplicateCandidate[] | null;
  closestPost: PostDetail | null;
  suggestedTitle: string | null;
  outline: string[] | null;
  tags: { name: string; existing: boolean }[] | null;
};

export type AgentResult = {
  runId: number | null;
  type: AgentType;
  answer: string;
  check: WriteCheckReport | null;
  // 규칙 분류(ROUTED)일 때 도구 결과 원본. 모양은 type마다 다르다(아래 타입들).
  data: unknown;
  steps: AgentStep[];
  toolsUsed: string[];
  stopReason: "ROUTED" | "DONE" | "REPEATED" | "MAX_STEPS" | "BLOCKED" | "AI_UNAVAILABLE";
  modelCalls: number;
  millis: number;
};

// search_posts 결과 한 줄
export type SearchHit = {
  id: number;
  title: string;
  author: string;
  tags: string[];
  createdAt: string;
  snippet: string;
  match?: "KEYWORD" | "MEANING"; // MEANING: 글자는 없지만 뜻이 가까워 찾은 글
};

// search_comments 결과 한 줄. postId·postTitle은 댓글이 달린 글, 나머지는 댓글의 것
export type CommentHit = {
  postId: number;
  postTitle: string;
  author: string;
  body: string;
  createdAt: string;
};

// create_post_draft 결과
export type DraftResult = {
  title: string;
  outline: string[];
  tags: { name: string; existing: boolean }[];
};
