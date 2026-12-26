#!/bin/sh
set -eu

PORT="${PORT:-8080}"
WS_PATH="${WS_PATH:-/ws}"
VLESS_UUID="${VLESS_UUID:-4ad08bb6-4f7a-4553-a085-a91b19e63a25}"
PUBLIC_HOST="${PUBLIC_HOST:-SEU-APP.acq.lat}"

# Ensure WS_PATH starts with /
case "${WS_PATH}" in
  /*) ;;
  *) WS_PATH="/${WS_PATH}" ;;
esac

mkdir -p /tmp/nginx/client_body /tmp/nginx/proxy /tmp/nginx/fastcgi /tmp/nginx/uwsgi /tmp/nginx/scgi

cat > /tmp/nginx.conf <<EOF
pid /tmp/nginx.pid;
error_log /dev/stderr warn;
worker_processes 1;

events {
    worker_connections 512;
}

http {
    access_log off;
    client_body_temp_path /tmp/nginx/client_body;
    proxy_temp_path /tmp/nginx/proxy;
    fastcgi_temp_path /tmp/nginx/fastcgi;
    uwsgi_temp_path /tmp/nginx/uwsgi;
    scgi_temp_path /tmp/nginx/scgi;

    map \$http_upgrade \$connection_upgrade {
        default upgrade;
        '' close;
    }

    server {
        listen ${PORT} default_server;
        listen [::]:${PORT} default_server;

        location = / {
            default_type text/plain;
            return 200 "ONet Cloud OK\n";
        }

        location = /health {
            default_type text/plain;
            return 200 "ONet Cloud OK\n";
        }

        location = ${WS_PATH} {
            proxy_redirect off;
            proxy_pass http://127.0.0.1:10080;
            proxy_http_version 1.1;
            proxy_set_header Upgrade \$http_upgrade;
            proxy_set_header Connection \$connection_upgrade;
            proxy_set_header Host \$http_host;
            proxy_set_header X-Real-IP \$remote_addr;
            proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;
            proxy_buffering off;
            proxy_read_timeout 3600s;
            proxy_send_timeout 3600s;
        }
    }
}
EOF

cat > /tmp/xray-config.json <<EOF
{
  "log": {
    "loglevel": "warning"
  },
  "inbounds": [
    {
      "tag": "vless-ws-local",
      "listen": "127.0.0.1",
      "port": 10080,
      "protocol": "vless",
      "settings": {
        "clients": [
          {
            "id": "${VLESS_UUID}"
          }
        ],
        "decryption": "none"
      },
      "streamSettings": {
        "network": "ws",
        "security": "none",
        "wsSettings": {
          "path": "${WS_PATH}"
        }
      },
      "sniffing": {
        "enabled": true,
        "destOverride": [
          "http",
          "tls",
          "quic"
        ]
      }
    }
  ],
  "outbounds": [
    {
      "tag": "direct",
      "protocol": "freedom",
      "streamSettings": {
        "sockopt": {
          "domainStrategy": "UseIP"
        }
      }
    },
    {
      "tag": "block",
      "protocol": "blackhole"
    }
  ],
  "routing": {
    "domainStrategy": "AsIs",
    "rules": [
      {
        "type": "field",
        "ip": [
          "10.0.0.0/8",
          "172.16.0.0/12",
          "192.168.0.0/16",
          "127.0.0.0/8",
          "169.254.0.0/16",
          "::1/128",
          "fc00::/7",
          "fe80::/10"
        ],
        "outboundTag": "block"
      }
    ]
  }
}
EOF

/usr/local/bin/xray run -test -config /tmp/xray-config.json

ENCODED_PATH="$(printf '%s' "${WS_PATH}" | sed 's|/|%2F|g')"

echo "===================================================================="
echo "  ONet VPN PaaS (AcquaCloud) pronto"
echo "  Porta interna: ${PORT} (HTTP/WS) | Health: / e /health"
echo "  WS Path: ${WS_PATH}"
echo "  UUID:    ${VLESS_UUID}"
echo ""
echo "  Link VLESS (troque ${PUBLIC_HOST} pelo domínio HTTPS gerado):"
echo "  vless://${VLESS_UUID}@${PUBLIC_HOST}:443?encryption=none&security=tls&type=ws&path=${ENCODED_PATH}&sni=${PUBLIC_HOST}&host=${PUBLIC_HOST}&fp=chrome#ONet-AcquaCloud"
echo "===================================================================="

nginx -t -c /tmp/nginx.conf
nginx -c /tmp/nginx.conf

exec /usr/local/bin/xray run -config /tmp/xray-config.json
