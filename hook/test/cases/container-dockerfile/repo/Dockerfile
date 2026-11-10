# syntax=docker/dockerfile:1
ARG NODE_VERSION=20.11.1
ARG BASE="node:${NODE_VERSION}-alpine"
ARG REGISTRY
ARG DISTROLESS_TAG
ARG EMPTY_TAG=

FROM --platform=$BUILDPLATFORM ${BASE} AS Build
ARG NODE_VERSION=99
RUN <<SCRIPT
FROM heredoc-body:1
SCRIPT
RUN cat <<-'NOTE' >/notes
	FROM heredoc-tabbed:1
	NOTE

FROM build AS test
# FROM commented-out:1
FROM ${REGISTRY:-localhost:5000}/team/base-image:1.2 AS registry-default
FROM $REGISTRY/unresolved-name:1.0
FROM gcr.io/distroless/nodejs20-debian12:${DISTROLESS_TAG}
FROM nginx:${EMPTY_TAG:-1.27.0}
FROM docker.io/library/nginx:1.27.0@sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
FROM index.docker.io/library/Memcached@sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
FROM redis@sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
FROM registry-1.docker.io/redis:7.2.4
FROM docker.io/bitnami/kafka:3.6
FROM ghcr.io/library/tool:1
FROM python \
    AS py
FROM scratch
COPY --from=build /app /app
COPY --from=BUILD /x /y
COPY --from=0 /a /b
COPY --from=$TOOLS_IMAGE /c /d
COPY --link --from=ghcr.io/acme/tools:2.1 /bin/tool /bin/tool
COPY --from=busybox /bin/sh /bin/sh
COPY --from=later /e /f
FROM alpine:3.19 AS later
