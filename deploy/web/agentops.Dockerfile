FROM node:20-alpine AS build
WORKDIR /repo
COPY package.json package-lock.json ./
COPY web/admin-console/package.json web/admin-console/package.json
COPY web/agentops-console/package.json web/agentops-console/package.json
RUN npm install --no-audit --no-fund
COPY web ./web
RUN npm run build -w agentops-console

FROM nginx:1.27-alpine
COPY deploy/web/agentops.conf /etc/nginx/conf.d/default.conf
COPY --from=build /repo/web/agentops-console/dist /usr/share/nginx/html
EXPOSE 80
