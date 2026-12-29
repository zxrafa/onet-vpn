# ONet VPN

Cliente Android nativo (**Kotlin + Jetpack Compose + Material 3 + Xray-core**) otimizado para redes móveis (TIM 4G/5G) e backend leve em **Docker (Alpine Linux + Xray-core v26.11.9)**.

## Download Direto do APK (Android)

- **[Baixar ONet-VPN-v1.0.3-debug.apk (50 MB)](https://github.com/zxrafa/onet-vpn/raw/v1.0.3/releases/ONet-VPN-v1.0.3-debug.apk)**
  - ABIs: `arm64-v8a` e `armeabi-v7a`
  - Núcleo embutido: `AndroidLibXrayLite v26.12.11` (`Xray-core v26.11.9`)
  - Transportes turbo: **VLESS + XHTTP H2** (`/xhttp`) e **VLESS + WS + Early Data `?ed=2048`** (`/ws`) com TLS ClientHello compacto (`fp=ios`, 517 bytes em 1 único pacote TCP)
  - Otimizações TIM 4G/5G: `MTU 1400`, Dual-Stack `IPv4 + IPv6`, DNS hijacking + DoH com cache interno (`1.1.1.1`), `sniffing.routeOnly=true` (compatível com Android Private DNS), bypass LAN, handover sem derrubar TUN e Diagnóstico de Rede integrado.

> Para compilar o app a partir do código-fonte, baixe `libv2ray.aar` de `https://github.com/2dust/AndroidLibXrayLite/releases` em `android/app/libs/libv2ray.aar` e execute `./gradlew assembleDebug`.
