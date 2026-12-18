FROM node:24-alpine
WORKDIR /app
COPY package*.json ./
RUN npm ci --omit=dev --ignore-scripts
COPY gateway.js ./
USER node
CMD ["node", "gateway.js"]
