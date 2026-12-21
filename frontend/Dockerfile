FROM node:22-alpine
WORKDIR /app
ENV NODE_ENV=production HOST=0.0.0.0 PORT=5173
COPY package.json server.js mock.js mock-scope.js ./
COPY public ./public
USER node
EXPOSE 5173
CMD ["node", "server.js"]
