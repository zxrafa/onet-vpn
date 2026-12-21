# ONet VPN — Backend Docker (Xray-core)

Backend minimalista baseado em **Alpine Linux 3.21** + **Xray-core `v26.11.9`**, sem necessidade de módulos de kernel (`tun`/WireGuard) no host e com limite rígido de RAM (`150 MB` no Docker Compose, `GOMEMLIMIT=100MiB`) para rodar com folga em uma VPS Linux **AcquaCloud (2 GB de RAM)**.

## Portas e Inbounds
- **443/tcp** (`vless-ws-tls`): Inbound principal **VLESS + WebSocket (`/ws`) + TLS 1.2+** (certificado ECDSA P-256 gerado automaticamente ou substituível por Let's Encrypt).
- **10080/tcp** (`vless-ws-test`): Inbound secundário **VLESS + WebSocket (`/ws`) sem TLS** para testes rápidos.

> Sem `geoip.dat`/`geosite.dat` em disco: as regras de bloqueio de redes privadas usam CIDRs explícitos, reduzindo memória e evitando falhas de inicialização.

## Subindo na VPS AcquaCloud

```bash
cd onet-vpn/server
chmod +x setup-vps.sh

# Com IP automático detectado:
./setup-vps.sh

# Ou com domínio/IP específico:
./setup-vps.sh --domain vpn.seudominio.com
# ./setup-vps.sh --ip SEU_IP_PUBLICO
```

Para subir novamente após ajustes manuais no `config.json`:

```bash
docker compose up -d
```

Para conferir logs e consumo de RAM:

```bash
docker compose logs -f onet-xray
docker stats --no-stream onet-xray
```

## Painel Web Opcional (`3x-ui`)
O arquivo `3x-ui-reference/docker-compose.yml` traz a referência pronta usando `ghcr.io/mhsanaei/3x-ui:v3.12.0` caso prefira gerenciar usuários/inbounds via navegador.
