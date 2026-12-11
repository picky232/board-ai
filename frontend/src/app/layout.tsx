import type { Metadata } from "next";
import Link from "next/link";
import AssistantWidget from "@/components/AssistantWidget";
import "./globals.css";

export const metadata: Metadata = {
  title: "정글 게시판",
  description: "학습 Q&A 게시판과 AI 도우미",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="ko" className="h-full antialiased">
      <body className="min-h-full flex flex-col">
        <header className="bg-indigo-700 text-white">
          <div className="mx-auto max-w-5xl px-4 py-5">
            <Link href="/" className="text-xl font-bold">정글 게시판</Link>
            <p className="mt-1 text-sm text-indigo-100">공부하다 막힌 것, 회고, 질문을 나누는 곳</p>
          </div>
        </header>
        {/* 아래 여백: 떠 있는 AI 버튼이 마지막 내용을 가리지 않게 */}
        <main className="mx-auto w-full max-w-5xl flex-1 px-4 pt-8 pb-28">{children}</main>
        <AssistantWidget />
      </body>
    </html>
  );
}
