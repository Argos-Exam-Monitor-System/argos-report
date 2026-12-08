ARG GO_VERSION=1.24.6

FROM golang:${GO_VERSION}-alpine3.21 AS minio-builder
ARG MINIO_VERSION
RUN apk add --no-cache git
WORKDIR /src
RUN git clone --depth 1 --branch "${MINIO_VERSION}" https://github.com/minio/minio.git .
RUN go build -trimpath -ldflags="-s -w" -o /out/minio .

FROM alpine:3.20.3 AS server
RUN apk add --no-cache ca-certificates curl
COPY --from=minio-builder /out/minio /usr/local/bin/minio
ENTRYPOINT ["minio"]

FROM golang:${GO_VERSION}-alpine3.21 AS mc-builder
ARG MC_VERSION
RUN apk add --no-cache git
WORKDIR /src
RUN git clone --depth 1 --branch "${MC_VERSION}" https://github.com/minio/mc.git .
RUN go build -trimpath -ldflags="-s -w" -o /out/mc .

FROM alpine:3.20.3 AS client
RUN apk add --no-cache ca-certificates jq
COPY --from=mc-builder /out/mc /usr/local/bin/mc
ENTRYPOINT ["mc"]
