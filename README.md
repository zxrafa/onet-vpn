# ONet VPN

Cliente Android nativo (**Kotlin + Jetpack Compose + Material 3 + Xray-core**) otimizado para redes móveis (TIM 4G/5G) e backend leve em **Docker (Alpine Linux + Xray-core v26.11.9)**.

## Download Direto do APK (Android)

- **[Baixar ONet-VPN-v1.0.0-debug.apk (50 MB)](https://github.com/zxrafa/onet-vpn/raw/v1.0.0/releases/ONet-VPN-v1.0.0-debug.apk)**
  - ABIs: `arm64-v8a` (Samsung Galaxy A36 5G) e `armeabi-v7a`
  - Núcleo embutido: `AndroidLibXrayLite v26.12.11`
  - Padrões para TIM 4G/5G: `MTU 1400`, Dual-Stack `IPv4 + IPv6`, DNS `1.1.1.1` / `8.8.8.8`, reconexão automática `Wi-Fi ↔ Dados Móveis`.

## Subir Backend na VPS (AcquaCloud)

```bash
git clone https://github.com/zxrafa/onet-vpn.git
cd onet-vpn/server
chmod +x setup-vps.sh
./setup-vps.sh --domain vpn.seudominio.com   # ou apenas ./setup-vps.sh
```

Copie o link `vless://...#ONet-TLS-443` gerado no terminal e cole no app (**Colar vless://** → **Validar e Importar**).

> Para compilar o app a partir do código-fonte, baixe `libv2ray.aar` de `https://github.com/2dust/AndroidLibXrayLite/releases` em `android/app/libs/libv2ray.aar` e execute `./gradlew assembleDebug`.
