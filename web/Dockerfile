# Build context: repository root
FROM node:24-alpine AS build
WORKDIR /src/web
COPY web/package.json web/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY didine-pictures /src/didine-pictures
COPY web ./
RUN npm run build

FROM nginxinc/nginx-unprivileged:1.30-alpine
ENV NGINX_ENVSUBST_FILTER=^SFD_
COPY web/nginx/security-headers.conf /etc/nginx/security-headers.conf
COPY web/nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /src/web/dist /usr/share/nginx/html
HEALTHCHECK --interval=15s --timeout=3s CMD wget -q -O /dev/null http://127.0.0.1:8080/ || exit 1
