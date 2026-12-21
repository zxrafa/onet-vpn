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

RUN apk add --no-cache ca-certificates tzdata \
    && adduser -D -H -u 10001 xray \
    && mkdir -p /etc/xray /etc/xray/certs

COPY --from=downloader /tmp/xray-bin/xray /usr/local/bin/xray

ENV GOMEMLIMIT=100MiB \
    GOGC=50 \
    TZ=America/Sao_Paulo

EXPOSE 443 10080

ENTRYPOINT ["/usr/local/bin/xray"]
CMD ["run", "-config", "/etc/xray/config.json"]
