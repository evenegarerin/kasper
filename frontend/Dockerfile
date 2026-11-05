# syntax=docker/dockerfile:1
#
# Kasper frontend: Vite build served by unprivileged nginx on port 8080.
#   docker build -t kasper-frontend:local \
#     --build-arg VITE_HOOK_URL=https://kasper.example/hook/v1.sh \
#     --build-arg VITE_HOOK_SHA256=<sha256 of hook/v1.sh> \
#     frontend
# Runtime env: BACKEND_URL (default http://backend:8080, scheme://host:port with no path),
#              TRUSTED_PROXY_CIDR (default 127.0.0.1/32, the TLS terminator's address or range).

# ---- build: platform-independent static output, so build natively on the build host ----
FROM --platform=$BUILDPLATFORM node:24.22.2-slim AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
# Public values baked into the bundle (shown in the landing-page snippet). Not secrets.
ARG VITE_HOOK_URL=""
ARG VITE_HOOK_SHA256=""
ENV VITE_HOOK_URL=${VITE_HOOK_URL} \
    VITE_HOOK_SHA256=${VITE_HOOK_SHA256} \
    VITE_USE_MOCKS=false
# Fail the build if any MSW mock code or the service worker made it into dist/.
RUN npm run build \
 && test ! -e dist/mockServiceWorker.js \
 && ! grep -rqE 'mockServiceWorker|setupWorker|startMockWorker' dist

# ---- runtime ----
FROM nginxinc/nginx-unprivileged:1.30.6-alpine3.24

LABEL org.opencontainers.image.title="kasper-frontend" \
      org.opencontainers.image.description="Kasper landing page and dashboard (SPA) with reverse proxy to the backend"

# Only these variables are substituted into the templates, so nginx $variables are never touched.
# TRUSTED_PROXY_CIDR: address/range of the TLS terminator allowed to set X-Forwarded-* headers;
# the default 127.0.0.1/32 effectively trusts no upstream.
ENV BACKEND_URL=http://backend:8080 \
    TRUSTED_PROXY_CIDR=127.0.0.1/32 \
    NGINX_ENVSUBST_FILTER=^(BACKEND_URL|TRUSTED_PROXY_CIDR)$

# Drop the stock welcome/50x pages. Everything below is owned by root and only readable by nginx.
USER root
RUN rm -rf /usr/share/nginx/html/*
USER 101

COPY docker/nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY docker/nginx/security-headers.conf docker/nginx/proxy.conf /etc/nginx/kasper/
COPY --from=build /app/dist /usr/share/nginx/html

EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
  CMD wget -qO /dev/null http://127.0.0.1:8080/healthz || exit 1
