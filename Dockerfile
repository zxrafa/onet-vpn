FROM alpine:3.21 AS downloader

ARG XRAY_VERSION=v26.11.9
ARG TARGETARCH=amd64

RUN apk add --no-cache curl unzip ca-certificates \
    && case "${TARGETARCH}" in \
        amd64) XRAY_ARCH="64" ;; \
        arm64) XRAY_ARCH="arm64-v8a" ;; \
        *) echo "Unsupported TARGETARCH: ${TARGETARCH}" && exit 1 ;; \
       esac \
    && curl -fsSL "https://github.com/XTLS/Xray-core/releases/download/${XRAY_VERSION}/Xray-linux-${XRAY_ARCH}.zip" -o /tmp/xray.zip \
    && unzip -o /tmp/xray.zip xray -d /tmp/xray-bin \
    && chmod +x /tmp/xray-bin/xray \
    && rm -f /tmp/xray.zip

FROM alpine:3.21

RUN apk add --no-cache ca-certificates tzdata nginx

COPY --from=downloader /tmp/xray-bin/xray /usr/local/bin/xray
COPY docker-entrypoint.sh /usr/local/bin/docker-entrypoint.sh
RUN chmod +x /usr/local/bin/docker-entrypoint.sh

ENV PORT=8080 \
    WS_PATH=/ws \
    VLESS_UUID=4ad08bb6-4f7a-4553-a085-a91b19e63a25 \
    GOMEMLIMIT=100MiB \
    GOGC=50 \
    TZ=America/Sao_Paulo

EXPOSE 8080

CMD ["/usr/local/bin/docker-entrypoint.sh"]
