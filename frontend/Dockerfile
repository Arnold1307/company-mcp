# Frontend: build the Nx/Angular admin app, serve the static bundle with nginx.

# Stage 1: Build
# Angular 22 requires Node ^22.22.3 || ^24.15.0 || >=26. Node 24 is the current LTS line.
FROM node:24-alpine AS builder
WORKDIR /build

# Install dependencies first so this layer is cached across source-only changes.
COPY package.json package-lock.json ./
RUN npm ci

# Build configuration: "docker" (same-origin + demo login) by default.
# Use --build-arg NG_CONFIGURATION=production for a hardened bundle without
# demo accounts.
ARG NG_CONFIGURATION=docker

COPY . .
RUN npx nx build admin --configuration=${NG_CONFIGURATION}

# Stage 2: Runtime
FROM nginx:1.31.0-alpine
RUN apk upgrade --no-cache
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=builder /build/dist/apps/admin/browser /usr/share/nginx/html

EXPOSE 80

# Probe 127.0.0.1 explicitly: busybox wget resolves "localhost" to ::1, which
# nginx does not listen on.
HEALTHCHECK --interval=15s --timeout=5s --retries=3 --start-period=10s \
  CMD wget --no-verbose --tries=1 --spider http://127.0.0.1/ || exit 1

CMD ["nginx", "-g", "daemon off;"]
