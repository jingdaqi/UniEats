FROM node:22-alpine AS build
WORKDIR /src
COPY web/package*.json ./
RUN npm ci
COPY web/ ./
ARG VITE_DEMO_ACCOUNTS=false
ARG VITE_DEMO_PAYMENT=false
ENV VITE_DEMO_PAYMENT=${VITE_DEMO_PAYMENT}
ENV VITE_DEMO_ACCOUNTS=${VITE_DEMO_ACCOUNTS}
RUN npm run build
FROM nginx:stable-alpine
COPY deploy/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /src/dist/ /usr/share/nginx/html/
