# ONet VPN

Cliente Android nativo (**Kotlin + Jetpack Compose + Material 3 + Xray-core**) otimizado para redes móveis (TIM 4G/5G) e backend leve em **Docker (Alpine Linux + Xray-core v26.11.9)**.

## Download Direto do APK (Android)

- **[Baixar ONet-VPN-v1.0.3-debug.apk (50 MB)](https://github.com/zxrafa/onet-vpn/raw/v1.0.3/releases/ONet-VPN-v1.0.3-debug.apk)**
  - ABIs: `arm64-v8a` (Samsung Galaxy A36 5G) e `armeabi-v7a`
  - Núcleo embutido: `AndroidLibXrayLite v26.12.11` (`Xray-core v26.11.9`)
  - Transportes turbo: **VLESS + XHTTP H2** (`/xhttp`) e **VLESS + WS + Early Data `?ed=2048`** (`/ws`) com TLS ClientHello compacto (`fp=ios`, 517 bytes em 1 único pacote TCP)
  - Otimizações TIM 4G/5G: `MTU 1400`, Dual-Stack `IPv4 + IPv6`, DNS hijacking + DoH com cache interno (`1.1.1.1`), `sniffing.routeOnly=true` (compatível com Android Private DNS), bypass LAN, handover sem derrubar TUN e Diagnóstico de Rede integrado.

## Deploy na AcquaCloud (GitHub PaaS)

A raiz deste repositório já possui o `Dockerfile` + `docker-entrypoint.sh` prontos para a AcquaCloud (Nginx com healthcheck em `/` e `/health` + proxy WebSocket `/ws` e XHTTP H2 `/xhttp` para o Xray-core interno):

1. Em **Criar aplicação**, escolha **GitHub** → repositório `zxrafa/onet-vpn` (branch `main`).
2. Tipo: **Web** (com HTTPS automático `*.acq.lat`).
3. Porta: **`8080`** (lê automaticamente a variável `PORT`).
4. Variáveis opcionais:
   - `VLESS_UUID` (padrão: `4ad08bb6-4f7a-4553-a085-a91b19e63a25`)
   - `WS_PATH` (padrão: `/ws`)
   - `XHTTP_PATH` (padrão: `/xhttp`)
   - `PUBLIC_HOST` (ex.: `onet-vpn.acq.lat`)
5. Links prontos (troque o domínio se necessário):

```text
vless://4ad08bb6-4f7a-4553-a085-a91b19e63a25@onet-vpn.acq.lat:443?encryption=none&security=tls&type=xhttp&path=%2Fxhttp&sni=onet-vpn.acq.lat&host=onet-vpn.acq.lat&fp=ios#ONet-AcquaCloud-XHTTP
vless://4ad08bb6-4f7a-4553-a085-a91b19e63a25@onet-vpn.acq.lat:443?encryption=none&security=tls&type=ws&path=%2Fws&sni=onet-vpn.acq.lat&host=onet-vpn.acq.lat&fp=ios#ONet-AcquaCloud-WS
```

## Deploy Alternativo em VPS Linux (Docker Compose)

```bash
git clone https://github.com/zxrafa/onet-vpn.git
cd onet-vpn/server
chmod +x setup-vps.sh
./setup-vps.sh --domain vpn.seudominio.com   # ou apenas ./setup-vps.sh
```

> Para compilar o app a partir do código-fonte, baixe `libv2ray.aar` de `https://github.com/2dust/AndroidLibXrayLite/releases` em `android/app/libs/libv2ray.aar` e execute `./gradlew assembleDebug`.
