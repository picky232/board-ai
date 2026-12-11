import Link from "next/link";
import Tags from "@/components/Tags";
import { getPosts } from "@/lib/api";
import { formatListDate } from "@/lib/format";

const PAGE_LINKS = 5; // 페이지 번호를 한 번에 몇 개 보여 줄지

export default async function PostListPage({ searchParams }: PageProps<"/">) {
  const { page: pageParam } = await searchParams;
  const page = Math.max(0, Math.floor(Number(pageParam)) || 0);
  const data = await getPosts(page);
  const first = Math.max(0, Math.min(page - Math.floor(PAGE_LINKS / 2), data.totalPages - PAGE_LINKS));
  const pages = Array.from({ length: Math.min(PAGE_LINKS, data.totalPages) }, (_, i) => first + i);

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div className="flex items-baseline gap-3">
          <h1 className="text-2xl font-bold">학습 게시판</h1>
          <span className="text-sm text-gray-500">총 {data.totalElements.toLocaleString("ko-KR")}개</span>
        </div>
        <Link
          href="/write"
          className="rounded-lg bg-gray-900 px-4 py-2 text-sm font-medium text-white hover:bg-gray-700"
        >
          게시물 작성하기
        </Link>
      </div>

      {data.items.length === 0 ? (
        <p className="border-t-2 border-gray-800 py-16 text-center text-gray-500">
          아직 게시글이 없어요. 첫 글을 써 보세요!
        </p>
      ) : (
        <table className="w-full border-t-2 border-gray-800 text-sm">
          <caption className="sr-only">게시글 목록</caption>
          <thead className="border-b border-gray-300 text-gray-600">
            <tr>
              <th scope="col" className="hidden w-16 py-3 font-medium sm:table-cell">번호</th>
              <th scope="col" className="py-3 font-medium">제목</th>
              <th scope="col" className="w-28 py-3 font-medium">작성자</th>
              <th scope="col" className="hidden w-28 py-3 font-medium sm:table-cell">작성일</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-gray-200">
            {data.items.map((post) => (
              <tr key={post.id} className="hover:bg-gray-50">
                <td className="hidden py-3 text-center text-gray-500 sm:table-cell">{post.id}</td>
                <td className="space-y-1 px-2 py-3">
                  <Link href={`/posts/${post.id}`} className="font-medium hover:underline">
                    {post.title}
                  </Link>
                  <Tags tags={post.tags} />
                </td>
                <td className="py-3 text-center text-gray-700">{post.author}</td>
                <td className="hidden py-3 text-center text-gray-500 sm:table-cell">
                  <time dateTime={post.createdAt}>{formatListDate(post.createdAt)}</time>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      {data.totalPages > 1 && (
        <nav aria-label="페이지 이동" className="flex items-center justify-center gap-1 pt-4 text-sm">
          {page > 0 && (
            <Link href={`/?page=${page - 1}`} className="rounded px-3 py-1.5 hover:bg-gray-100">이전</Link>
          )}
          {pages.map((p) =>
            p === page ? (
              <span key={p} aria-current="page" className="rounded bg-gray-900 px-3 py-1.5 text-white">
                {p + 1}
              </span>
            ) : (
              <Link key={p} href={`/?page=${p}`} className="rounded px-3 py-1.5 hover:bg-gray-100">
                {p + 1}
              </Link>
            ),
          )}
          {page + 1 < data.totalPages && (
            <Link href={`/?page=${page + 1}`} className="rounded px-3 py-1.5 hover:bg-gray-100">다음</Link>
          )}
        </nav>
      )}
    </div>
  );
}
