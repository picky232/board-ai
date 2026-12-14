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
