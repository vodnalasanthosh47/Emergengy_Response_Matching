# Build the static app with Node, then serve it with an unprivileged nginx (runs as a non-root user).
FROM node:20.20-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN npm ci                      # cached until the lockfile changes
COPY . .
RUN npm run build               # typecheck + Vite build into dist/

FROM nginxinc/nginx-unprivileged:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY security-headers.conf /etc/nginx/security-headers.conf
COPY --from=build /src/dist /usr/share/nginx/html
EXPOSE 8080
# nginx-unprivileged already runs as user 101 and listens on 8080.
