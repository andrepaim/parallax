# Build with the repository root as the context.
FROM node:24.24.0-bookworm-slim
WORKDIR /opt/web
COPY server/src/static.ts ./
COPY web/ public/
USER 10001:10001
CMD ["node","static.ts"]
