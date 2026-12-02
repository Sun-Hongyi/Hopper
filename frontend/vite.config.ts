import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

//in development, forward API calls to the Hopper server so the browser sees one site
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      "/collections": "http://localhost:8080",
      "/health": "http://localhost:8080",
    },
  },
});
