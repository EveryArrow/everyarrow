import { defineConfig, Plugin } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from 'tailwindcss';
import {
  assertLoopbackServerHost,
  resolveLocalServiceProxy,
} from './vite.local-auth';

const backendProxyTarget =
  process.env.VITE_DEV_PROXY_TARGET || 'http://127.0.0.1:18090';

const proxyLogger: Plugin = {
  name: 'proxy-logger',
  configureServer(server) {
    server.middlewares.use((req, res, next) => {
      if (req.url !== '/ea-console/query' && req.url !== '/ea-console/event')
        return next();
      const route = req.url;
      let requestType = route;

      // Buffer request body
      const reqChunks: Buffer[] = [];
      req.on('data', (c: Buffer) => reqChunks.push(c));
      req.on('end', () => {
        try {
          requestType =
            JSON.parse(Buffer.concat(reqChunks).toString())?.type ?? route;
        } catch {
          requestType = route;
        }
      });

      res.on('finish', () => {
        process.stdout.write(
          `\x1b[32m[${route} ← ${requestType}]\x1b[0m status=${res.statusCode}\n`
        );
      });

      next();
    });
  },
};

const localServiceAuthGuard = (enabled: boolean): Plugin => ({
  name: 'local-service-auth-guard',
  configureServer(server) {
    if (enabled) {
      assertLoopbackServerHost(server.config.server.host);
    }
  },
});

// https://vitejs.dev/config/
export default defineConfig(({ command }) => {
  const localAuth = resolveLocalServiceProxy({
    command,
    serverAuthMode: process.env.EA_CONSOLE_AUTH_MODE,
    browserAuthMode: process.env.VITE_CONSOLE_AUTH_MODE,
    proxyTarget: backendProxyTarget,
    serviceApiKey: process.env.EA_CONSOLE_LOCAL_SERVICE_API_KEY,
  });
  const proxyBase = {
    target: backendProxyTarget,
    changeOrigin: true,
    secure: false,
    ...(localAuth.proxyHeaders ? { headers: localAuth.proxyHeaders } : {}),
  };

  return {
    plugins: [
      react(),
      proxyLogger,
      localServiceAuthGuard(localAuth.mode === 'local_service_key'),
    ],
    server: {
      host: '127.0.0.1',
      port: 3000,
      proxy: {
        '/ea-console/query': { ...proxyBase },
        '/ea-console/event': { ...proxyBase },
        '/foundry/query': { ...proxyBase },
        '/foundry/event': { ...proxyBase },
        '/foundry/generated': { ...proxyBase },
        '/ws': {
          ...proxyBase,
          ws: true,
          rewrite: (path) => path.replace(/^\/ws/, '/socket.io'),
        },
      },
    },
    css: {
      postcss: {
        plugins: [tailwindcss()],
      },
    },
  };
});
