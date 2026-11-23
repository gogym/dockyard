# Build stage
# Node 22: @babel/core@8.x requires node ^22.18.0 || >=24.11.0
FROM node:22.23.2 AS builder

WORKDIR /app

ARG BUILD_MODE=production
ENV NODE_OPTIONS=--max-old-space-size=4096

COPY package*.json yarn.lock ./
RUN yarn install --frozen-lockfile

COPY . .
RUN if [ "$BUILD_MODE" = "development" ]; then \
      yarn run build:dev; \
    elif [ "$BUILD_MODE" = "preview" ]; then \
      yarn run build:preview; \
    else \
      yarn build; \
    fi

# Production stage
FROM nginx:stable-alpine

COPY deploy/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=builder /app/dist /usr/share/nginx/html

EXPOSE 80
CMD ["nginx", "-g", "daemon off;"]
