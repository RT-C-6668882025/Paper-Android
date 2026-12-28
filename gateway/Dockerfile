FROM node:24-alpine
WORKDIR /app
COPY package*.json ./
RUN npm ci --omit=dev --ignore-scripts --no-audit --no-fund
COPY server.mjs test.mjs ./
USER node
RUN node test.mjs
CMD ["node","server.mjs"]
