# ONet VPN

Cliente Android nativo (**Kotlin + Jetpack Compose + Material 3 + Xray-core**) otimizado para redes móveis (TIM 4G/5G) e backend leve em **Docker (Alpine Linux + Xray-core v26.11.9)**.

## Download Direto do APK (Android)

- **[Baixar ONet-VPN-v1.0.1-debug.apk (50 MB)](https://github.com/zxrafa/onet-vpn/raw/v1.0.1/releases/ONet-VPN-v1.0.1-debug.apk)**
  - ABIs: `arm64-v8a` (Samsung Galaxy A36 5G) e `armeabi-v7a`
  - Núcleo embutido: `AndroidLibXrayLite v26.12.11`
  - Padrões para TIM 4G/5G: `MTU 1400`, Dual-Stack `IPv4 + IPv6`, DNS `1.1.1.1` / `8.8.8.8`, reconexão automática `Wi-Fi ↔ Dados Móveis`.

## Deploy na AcquaCloud (GitHub PaaS)

A raiz deste repositório já possui o `Dockerfile` + `docker-entrypoint.sh` prontos para a AcquaCloud (Nginx com healthcheck em `/` e `/health` + proxy WebSocket em `/ws` para o Xray-core interno):

1. Em **Criar aplicação**, escolha **GitHub** → repositório `zxrafa/onet-vpn` (branch `main`).
2. Tipo: **Web** (com HTTPS automático `*.acq.lat`).
3. Porta: **`8080`** (lê automaticamente a variável `PORT`).
4. Variáveis opcionais:
   - `VLESS_UUID` (padrão: `4ad08bb6-4f7a-4553-a085-a91b19e63a25`)
   - `WS_PATH` (padrão: `/ws`)
   - `PUBLIC_HOST` (ex.: `seu-app.acq.lat`)
5. Após o deploy, copie o link `vless://` exibido nos logs (trocando `SEU-APP.acq.lat` pelo domínio gerado) e importe no app (**Colar vless://** → **Validar e Importar**).

```text
vless://4ad08bb6-4f7a-4553-a085-a91b19e63a25@SEU-APP.acq.lat:443?encryption=none&security=tls&type=ws&path=%2Fws&sni=SEU-APP.acq.lat&host=SEU-APP.acq.lat&fp=chrome#ONet-AcquaCloud
```

## Deploy Alternativo em VPS Linux (Docker Compose)

```bash
git clone https://github.com/zxrafa/onet-vpn.git
cd onet-vpn/server
chmod +x setup-vps.sh
./setup-vps.sh --domain vpn.seudominio.com   # ou apenas ./setup-vps.sh
```

> Para compilar o app a partir do código-fonte, baixe `libv2ray.aar` de `https://github.com/2dust/AndroidLibXrayLite/releases` em `android/app/libs/libv2ray.aar` e execute `./gradlew assembleDebug`.
