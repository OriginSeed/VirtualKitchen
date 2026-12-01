import { fileURLToPath } from 'node:url'
import { defineConfig, searchForWorkspaceRoot } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

const coreSrc = fileURLToPath(new URL('../packages/core/src', import.meta.url))

// https://vite.dev/config/
export default defineConfig({
  plugins: [
    react(),
    tailwindcss(),
  ],
  resolve: {
    // Code shared with the mobile app (see packages/core/README.md); also reachable by relative path.
    alias: { '@vk/core': coreSrc },
  },
  server: {
    // packages/core sits outside this folder: let the dev server serve it.
    fs: { allow: [searchForWorkspaceRoot(process.cwd()), coreSrc] },
  },
})


