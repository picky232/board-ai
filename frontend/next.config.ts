import type { NextConfig } from "next";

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
  // 브라우저는 같은 출처의 /api/...를 부르고, Next 서버가 백엔드로 넘겨 준다(CORS 불필요).
  async rewrites() {
    return [{ source: "/api/:path*", destination: `${API_BASE_URL}/api/:path*` }];
  },
};

export default nextConfig;
