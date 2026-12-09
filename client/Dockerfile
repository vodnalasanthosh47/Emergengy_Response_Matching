# Build the static app with Node, then serve it with an unprivileged nginx (runs as a non-root user).
FROM node:20.20-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN npm ci                      # cached until the lockfile changes
COPY . .
# The address-search key is public by nature (it ships in the browser bundle); restrict it to the
# app's domain in the Geoapify dashboard. Empty: the app uses OpenStreetMap's keyless Nominatim.
ARG VITE_GEOAPIFY_KEY=
ENV VITE_GEOAPIFY_KEY=$VITE_GEOAPIFY_KEY
RUN npm run build               # typecheck + Vite build into dist/

FROM nginxinc/nginx-unprivileged:1.31-alpine
# The base image lags behind Alpine's security fixes; take them, then drop back to nginx's user.
USER root
RUN apk upgrade --no-cache
USER 101
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY security-headers.conf /etc/nginx/security-headers.conf
COPY --from=build /src/dist /usr/share/nginx/html
EXPOSE 8080
# nginx-unprivileged already runs as user 101 and listens on 8080.
