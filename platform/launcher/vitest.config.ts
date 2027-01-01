import { defineConfig } from "vitest/config";
import react from "@vitejs/plugin-react";
export default defineConfig({
  plugins: [react()],
  server: { fs: { allow: [".", "../website/public/server-rules.md", "../website/public/server-rules.md?raw",
    "../website/public/rules.js", "../website/public/rules.css",
    "../website/public/assets/route-explore.png", "../website/public/assets/route-city.png",
    "../website/public/assets/route-community.png", "../website/public/city-card.js",
    "../website/public/assets/post-build.png", "../website/public/assets/post-rail.png",
    "../website/public/assets/post-industry.png", "../website/public/assets/post-community.png"] } },
  test: { environment: "jsdom", clearMocks: true, minWorkers: 1, maxWorkers: 3 },
});
