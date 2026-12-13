import { existsSync, readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { svelte } from '@sveltejs/vite-plugin-svelte';
import { defineConfig } from 'vitest/config';

/**
 * The shared Kotlin domain compiled to JavaScript by Gradle (`npm run domain`). Imported by path rather than as an
 * npm package, so Kotlin upgrades can't put package-lock.json out of step.
 */
const DOMAIN_DIR = fileURLToPath(new URL('../domain/build/dist/js/productionLibrary/', import.meta.url));
const DOMAIN_ENTRY = `${DOMAIN_DIR}shopsync-domain.mjs`;
if (!existsSync(DOMAIN_ENTRY)) {
  throw new Error(`The shared domain module isn't built (${DOMAIN_ENTRY}). Run: npm run domain`);
}

interface HostingHeaders {
  hosting: { headers: { source: string; headers: { key: string; value: string }[] }[] };
}

/** Emulator origins the emulator build talks to (see .env.emulator and src/lib/firebase.ts). */
const EMULATOR_ORIGINS = 'http://127.0.0.1:9099 http://127.0.0.1:8080';

/**
 * The headers Firebase Hosting sends for every page, read from firebase.json so that `vite preview` (and with it the
 * end-to-end tests) runs under the same Content-Security-Policy as the live site. The emulator build may also reach
 * the local emulators; nothing else is added.
 */
function hostingHeaders(mode: string): Record<string, string> {
  const config = JSON.parse(
    readFileSync(new URL('../firebase.json', import.meta.url), 'utf8'),
  ) as HostingHeaders;
  const all = config.hosting.headers.find((rule) => rule.source === '**')?.headers ?? [];
  return Object.fromEntries(
    all.map(({ key, value }) => [
      key,
      key === 'Content-Security-Policy' && mode === 'emulator'
        ? value.replace('connect-src ', `connect-src ${EMULATOR_ORIGINS} `)
        : value,
    ]),
  );
}

export default defineConfig(({ mode }) => ({
  plugins: [svelte()],
  resolve: {
    alias: [{ find: /^shopsync-domain$/, replacement: DOMAIN_ENTRY }],
  },
  server: {
    fs: { allow: ['.', DOMAIN_DIR] },
  },
  build: {
    target: 'es2022',
    sourcemap: true,
    // Firestore and Auth are most of the bundle (~220 kB gzipped in all), and the first screen needs both.
    chunkSizeWarningLimit: 900,
  },
  preview: {
    port: 4173,
    strictPort: true,
    headers: hostingHeaders(mode),
  },
  test: {
    include: ['tests/**/*.test.ts'],
  },
}));
