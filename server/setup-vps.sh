#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "${SCRIPT_DIR}"

DOMAIN=""
HOST_IP=""
WS_PATH="/ws"
REGENERATE=false
NO_UP=false

usage() {
  cat <<EOF
Uso: ./setup-vps.sh [opções]

Opções:
  --domain <dominio>   Domínio apontando para esta VPS (ex.: vpn.seudominio.com)
  --ip <ip>            IP público ou local para gerar certificado SAN e links vless://
  --ws-path </caminho> Caminho WebSocket (padrão: /ws)
  --regenerate         Regenera UUID e certificado autoassinado (mantém se já existir sem a flag)
  --no-up              Apenas gera .env, certificados e config.json (não sobe o container)
  -h, --help           Exibe esta ajuda
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --domain)
      DOMAIN="${2:-}"
      shift 2
      ;;
    --ip)
      HOST_IP="${2:-}"
      shift 2
      ;;
    --ws-path)
      WS_PATH="${2:-/ws}"
      shift 2
      ;;
    --regenerate)
      REGENERATE=true
      shift
      ;;
    --no-up)
      NO_UP=true
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Opção desconhecida: $1" >&2
      usage
      exit 1
      ;;
  esac
done

# Garante que WS_PATH comece com /
if [[ "${WS_PATH}" != /* ]]; then
  WS_PATH="/${WS_PATH}"
fi

generate_uuid() {
  if [[ -r /proc/sys/kernel/random/uuid ]]; then
    cat /proc/sys/kernel/random/uuid
  elif command -v uuidgen >/dev/null 2>&1; then
    uuidgen | tr '[:upper:]' '[:lower:]'
  elif command -v openssl >/dev/null 2>&1; then
    local hex
    hex="$(openssl rand -hex 16)"
    printf "%s-%s-4%s-%s-%s\n" \
      "${hex:0:8}" "${hex:8:4}" "${hex:13:3}" \
      "$(printf '%x' $(( (0x${hex:16:2} & 0x3f) | 0x80 )))${hex:18:2}" \
      "${hex:20:12}"
  else
    python3 -c 'import uuid; print(uuid.uuid4())'
  fi
}

detect_public_ip() {
  local ip=""
  if command -v curl >/dev/null 2>&1; then
    ip="$(curl -4fsS --max-time 4 https://api.ipify.org 2>/dev/null || true)"
    if [[ -z "${ip}" ]]; then
      ip="$(curl -4fsS --max-time 4 https://ifconfig.me 2>/dev/null || true)"
    fi
  fi
  if [[ -z "${ip}" ]]; then
    ip="$(hostname -I 2>/dev/null | awk '{print $1}' || true)"
  fi
  if [[ -z "${ip}" ]]; then
    ip="127.0.0.1"
  fi
  echo "${ip}"
}

urlencode() {
  local raw="$1"
  local encoded=""
  local i char
  for (( i=0; i<${#raw}; i++ )); do
    char="${raw:i:1}"
    case "${char}" in
      [a-zA-Z0-9.~_-]) encoded+="${char}" ;;
      *) printf -v hex '%%%02X' "'${char}"; encoded+="${hex}" ;;
    esac
  done
  echo "${encoded}"
}

# Carrega ou gera .env
if [[ -f .env && "${REGENERATE}" == false ]]; then
  # shellcheck disable=SC1091
  source .env
fi

if [[ -z "${VLESS_UUID:-}" || "${REGENERATE}" == true ]]; then
  VLESS_UUID="$(generate_uuid)"
fi

if [[ -n "${DOMAIN}" ]]; then
  SERVER_HOST="${DOMAIN}"
  SAN_ENTRY="DNS:${DOMAIN}"
  IS_DOMAIN=true
elif [[ -n "${HOST_IP}" ]]; then
  SERVER_HOST="${HOST_IP}"
  SAN_ENTRY="IP:${HOST_IP}"
  IS_DOMAIN=false
elif [[ -n "${SERVER_HOST:-}" ]]; then
  if [[ "${SERVER_HOST}" =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    SAN_ENTRY="IP:${SERVER_HOST}"
    IS_DOMAIN=false
  else
    SAN_ENTRY="DNS:${SERVER_HOST}"
    IS_DOMAIN=true
  fi
else
  SERVER_HOST="$(detect_public_ip)"
  SAN_ENTRY="IP:${SERVER_HOST}"
  IS_DOMAIN=false
fi

cat > .env <<EOF
VLESS_UUID=${VLESS_UUID}
SERVER_HOST=${SERVER_HOST}
WS_PATH=${WS_PATH}
EOF

mkdir -p certs

# Preserva certificados existentes (ex.: Let's Encrypt) a menos que --regenerate seja informado
if [[ ! -f certs/fullchain.pem || ! -f certs/privkey.pem || "${REGENERATE}" == true ]]; then
  echo "[1/4] Gerando certificado TLS autoassinado ECDSA P-256 para ${SAN_ENTRY}..."
  if command -v openssl >/dev/null 2>&1; then
    openssl req -x509 -nodes -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 \
      -days 3650 \
      -keyout certs/privkey.pem \
      -out certs/fullchain.pem \
      -subj "/CN=${SERVER_HOST}" \
      -addext "subjectAltName=${SAN_ENTRY}" >/dev/null 2>&1
  else
    docker run --rm -v "${SCRIPT_DIR}/certs:/certs" alpine/openssl \
      req -x509 -nodes -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 \
      -days 3650 \
      -keyout /certs/privkey.pem \
      -out /certs/fullchain.pem \
      -subj "/CN=${SERVER_HOST}" \
      -addext "subjectAltName=${SAN_ENTRY}" >/dev/null 2>&1
  fi
  chmod 644 certs/fullchain.pem certs/privkey.pem
else
  echo "[1/4] Certificados TLS existentes encontrados em ./certs (preservados)."
fi

echo "[2/4] Gerando config.json (VLESS + WS + TLS na 443 e VLESS + WS sem TLS na 10080)..."
cat > config.json <<EOF
{
  "log": {
    "loglevel": "warning"
  },
  "inbounds": [
    {
      "tag": "vless-ws-tls",
      "listen": "0.0.0.0",
      "port": 443,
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
        "security": "tls",
        "wsSettings": {
          "path": "${WS_PATH}"
        },
        "tlsSettings": {
          "alpn": [
            "http/1.1"
          ],
          "minVersion": "1.2",
          "certificates": [
            {
              "certificateFile": "/etc/xray/certs/fullchain.pem",
              "keyFile": "/etc/xray/certs/privkey.pem"
            }
          ]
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
    },
    {
      "tag": "vless-ws-test",
      "listen": "0.0.0.0",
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

chmod 644 config.json

ENCODED_PATH="$(urlencode "${WS_PATH}")"
CERT_SHA256=""
if command -v openssl >/dev/null 2>&1 && [[ -f certs/fullchain.pem ]]; then
  CERT_SHA256="$(openssl x509 -in certs/fullchain.pem -noout -fingerprint -sha256 | cut -d= -f2 | tr -d ':' | tr '[:upper:]' '[:lower:]')"
fi
if [[ -n "${CERT_SHA256}" ]]; then
  VLESS_TLS_LINK="vless://${VLESS_UUID}@${SERVER_HOST}:443?encryption=none&security=tls&type=ws&path=${ENCODED_PATH}&sni=${SERVER_HOST}&fp=chrome&pcs=${CERT_SHA256}#ONet-TLS-443"
else
  VLESS_TLS_LINK="vless://${VLESS_UUID}@${SERVER_HOST}:443?encryption=none&security=tls&type=ws&path=${ENCODED_PATH}&sni=${SERVER_HOST}&fp=chrome#ONet-TLS-443"
fi
VLESS_TEST_LINK="vless://${VLESS_UUID}@${SERVER_HOST}:10080?encryption=none&security=none&type=ws&path=${ENCODED_PATH}#ONet-Test-10080"

if [[ "${NO_UP}" == false ]]; then
  if command -v docker >/dev/null 2>&1; then
    echo "[3/4] Construindo imagem e validando config.json no Xray-core..."
    docker compose build
    docker compose run --rm --no-deps --entrypoint /usr/local/bin/xray onet-xray run -test -config /etc/xray/config.json

    echo "[4/4] Subindo container onet-xray..."
    docker compose up -d
    sleep 2
    echo ""
    echo "=== Status & Consumo de RAM ==="
    docker ps --filter "name=onet-xray" --format "table {{.Names}}\t{{.Status}}\t{{.Ports}}"
    docker stats --no-stream --format "table {{.Name}}\t{{.MemUsage}}\t{{.MemPerc}}\t{{.CPUPerc}}" onet-xray || true
  else
    echo "Docker não encontrado. Instale o Docker e execute: docker compose up -d --build" >&2
    exit 1
  fi
else
  echo "[3/4] Flag --no-up ativa: pulando build e startup do Docker."
fi

cat <<EOF

====================================================================
  ONet VPN Backend Pronto!
====================================================================
Servidor: ${SERVER_HOST}
UUID:     ${VLESS_UUID}
WS Path:  ${WS_PATH}

[Principal - VLESS + WS + TLS (Porta 443)]
${VLESS_TLS_LINK}

[Secundário - VLESS + WS sem TLS (Porta 10080 - Teste Rápido)]
${VLESS_TEST_LINK}

Firewall na VPS AcquaCloud (caso use UFW):
  sudo ufw allow 443/tcp
  sudo ufw allow 10080/tcp

Dica TLS:
  Para certificado confiável sem allowInsecure=1, use um domínio
  (--domain vpn.seudominio.com) e substitua ./certs/fullchain.pem
  e ./certs/privkey.pem pelos certificados do Let's Encrypt.
====================================================================
EOF
