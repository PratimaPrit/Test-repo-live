# Serves the website and passes API calls on, so both share one address.
# Build it from the root of the repository: docker build -f frontend/Dockerfile .
FROM node:22-alpine AS build
WORKDIR /workspace
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend .
RUN npm run build

FROM caddy:2.10-alpine
COPY frontend/Caddyfile /etc/caddy/Caddyfile
COPY --from=build /workspace/dist /srv
