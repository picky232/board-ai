import type { NextConfig } from "next";

// 브라우저용 /api 프록시 주소는 next build 때 .next/routes-manifest.json에 기록된다(2026-12-14 확인).
// 운영 이미지는 빌드할 때 API_BASE_URL을 넣어야 한다. 빠뜨리면 위젯·작성·댓글만 localhost로 가서 깨지므로 아예 멈춘다.
if (process.env.NODE_ENV === "production" && !process.env.API_BASE_URL) {
  throw new Error("API_BASE_URL이 없습니다. 운영 빌드와 실행 때는 백엔드 주소를 넣어 주세요.");
}
const API_BASE_URL = process.env.API_BASE_URL ?? "http://localhost:8080";

// cacheComponents(템플릿 기본값)는 끈다: 켜 두면 상세 페이지의 notFound()가 404가 아니라 200으로 응답된다.
const nextConfig: NextConfig = {
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
  // 프록시 기본 대기는 30초다. "AI로 점검"은 reasoning 모델 호출이 끼어 1분을 넘길 수 있다(2026-12-15 실측 13~37초/회).
  experimental: { proxyTimeout: 180_000 },
  // 브라우저는 같은 출처의 /api/...를 부르고, Next 서버가 백엔드로 넘겨 준다(CORS 불필요).
  async rewrites() {
    return [{ source: "/api/:path*", destination: `${API_BASE_URL}/api/:path*` }];
  },
};

export default nextConfig;
