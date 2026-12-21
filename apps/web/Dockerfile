ARG IMAGE_REGISTRY_PREFIX=""
# ---- Build stage ----
FROM ${IMAGE_REGISTRY_PREFIX}node:22-alpine AS build

WORKDIR /app

COPY package.json package-lock.json ./
RUN npm ci

COPY . .
RUN npm run build

# ---- Runtime stage ----
FROM ${IMAGE_REGISTRY_PREFIX}nginx:1.27-alpine

COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html

EXPOSE 80

CMD ["nginx", "-g", "daemon off;"]
