FROM golang:1.26.10-alpine3.24
WORKDIR /src
COPY go.mod go.sum container-oracle.go ./
RUN CGO_ENABLED=0 GOTOOLCHAIN=local go build -trimpath -o /usr/local/bin/container-oracle . && rm -rf /root/go /root/.cache
