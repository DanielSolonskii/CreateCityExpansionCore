import { defineConfig, loadEnv } from "vite";
import react from "@vitejs/plugin-react";

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), "VITE_");
  const target = process.env.VITE_ACCOUNT_API_BASE_URL ?? env.VITE_ACCOUNT_API_BASE_URL;
  return {
    plugins: [react()],
    clearScreen: false,
    build: {
      rollupOptions: {
        output: { manualChunks: { react: ["react", "react-dom/client"] } },
      },
    },
    server: {
      fs: { allow: [".", "../website/public/server-rules.md", "../website/public/server-rules.md?raw",
        "../website/public/rules.js", "../website/public/rules.css",
        "../website/public/assets/route-explore.png", "../website/public/assets/route-city.png",
        "../website/public/assets/route-community.png", "../website/public/city-card.js",
        "../website/public/assets/post-build.png", "../website/public/assets/post-rail.png",
        "../website/public/assets/post-industry.png", "../website/public/assets/post-community.png"] },
      port: 1420,
      strictPort: true,
      watch: { ignored: ["**/src-tauri/**"] },
      proxy: target ? { "/account-api": { target, changeOrigin: true, rewrite: path => path.replace(/^\/account-api/, "") } } : undefined,
    },
    envPrefix: ["VITE_", "TAURI_ENV_*"],
  };
});
