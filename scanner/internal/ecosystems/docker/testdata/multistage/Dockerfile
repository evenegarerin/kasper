# syntax=docker/dockerfile:1
ARG NODE_VERSION=18-alpine
ARG REGISTRY="ghcr.io/acme"
ARG UNSET

FROM --platform=$BUILDPLATFORM node:${NODE_VERSION} AS deps
ARG STAGE_ONLY=ignored
RUN npm ci

FROM golang:1.22@sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef as Build
RUN go build \
    # comment inside continuation
    -o /app .

FROM deps AS test
FROM build
FROM $REGISTRY/base-image
FROM docker.io/library/alpine@sha256:fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210
FROM localhost:5000/tools:2.1
FROM ${UNSET}/whatever:1
FROM ${MISSING:-debian}:bookworm-slim
FROM node:18-alpine
FROM scratch
COPY --from=build /app /app
