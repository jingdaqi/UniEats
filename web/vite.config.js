import { defineConfig } from "vite";
const target = process.env.UNIEATS_GATEWAY || "http://127.0.0.1:8080";
export default defineConfig({
  server: {
    host: "127.0.0.1",
    proxy: {
      "/media": { target, changeOrigin: true },
      "/api": { target, changeOrigin: true },
      "/ws": { target, changeOrigin: true, ws: true },
    },
  },
});
