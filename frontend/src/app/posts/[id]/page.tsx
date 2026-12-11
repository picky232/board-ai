import Link from "next/link";
import { notFound } from "next/navigation";
import Tags from "@/components/Tags";
import { getPost } from "@/lib/api";
import { formatDate } from "@/lib/format";
import CommentForm from "./CommentForm";

export default async function PostDetailPage({ params }: PageProps<"/posts/[id]">) {
  const { id } = await params;
  if (!/^\d+$/.test(id)) notFound();
  const post = await getPost(id);
  if (!post) notFound();

  return (
    <article className="space-y-8">
      <Link href="/" className="text-sm text-gray-500 hover:underline">← 목록으로</Link>
      <header className="space-y-2">
        <h1 className="text-2xl font-bold">{post.title}</h1>
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm text-gray-500">
          <span>{post.author}</span>
          <time dateTime={post.createdAt}>{formatDate(post.createdAt)}</time>
          <Tags tags={post.tags} />
        </div>
      </header>

      <p className="whitespace-pre-wrap leading-7">{post.body}</p>

      <div className="flex items-center gap-2">
        <button
          type="button"
          disabled
          aria-describedby="summary-hint"
          className="rounded border border-gray-300 px-3 py-1.5 text-sm disabled:cursor-not-allowed disabled:opacity-50"
        >
          AI 요약
        </button>
        <span id="summary-hint" className="text-sm text-gray-500">Day 4에 연결 예정</span>
      </div>

      <section className="space-y-4">
        <h2 className="text-lg font-semibold">댓글 {post.comments.length}개</h2>
        {post.comments.length > 0 && (
          <ul className="divide-y divide-gray-200 border-y border-gray-200">
            {post.comments.map((c) => (
              <li key={c.id} className="space-y-1 py-3">
                <div className="flex gap-3 text-sm text-gray-500">
                  <span className="font-medium text-gray-800">{c.author}</span>
                  <time dateTime={c.createdAt}>{formatDate(c.createdAt)}</time>
                </div>
                <p className="whitespace-pre-wrap">{c.body}</p>
              </li>
            ))}
          </ul>
        )}
        <CommentForm postId={post.id} />
      </section>
    </article>
  );
}
