# Runs the web app's own code (web/ submodule), with its exact dependencies.
FROM node:24-alpine
WORKDIR /web
COPY web/package.json web/package-lock.json ./
RUN npm ci
COPY web/src ./src
COPY web/public ./public
COPY web/tsconfig.json ./
COPY tools/golden/vitest.config.ts tools/golden/golden.test.ts ./golden/
CMD ["npx", "vitest", "run", "--config", "golden/vitest.config.ts"]
