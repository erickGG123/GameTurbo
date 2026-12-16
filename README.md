# Game Turbo

App Android (sem root) para melhorar a experiência durante jogos no celular, com botão flutuante estilo assistente gamer.

Projeto pensado para aparelhos como o **Infinix GT 50 Pro (Android 16)**, mas compatível com qualquer Android **8.0+ (minSdk 26)**.

## Download (APK)

- APK assinado (v1.1.0, com modo Hz/Shizuku/Root): [`dist/GameTurbo-v1.1.0.apk`](dist/GameTurbo-v1.1.0.apk)
- APK anterior (v1.0.0): [`dist/GameTurbo-v1.0.0.apk`](dist/GameTurbo-v1.0.0.apk)

> Observação: o APK foi compilado neste ambiente Linux/arm64 com Android SDK 35 e JDK 21. A publicação no GitHub Releases depende de credenciais do GitHub (não disponíveis neste ambiente), por isso o APK também foi incluído na pasta `dist/` do projeto.

## O que o app faz

- **Detecção automática de jogo em primeiro plano** (sem root):
  - considera jogo quando o app pertence à categoria `GAME` do Android (`ApplicationInfo.CATEGORY_GAME`);
  - também permite marcar apps manualmente na lista de jogos dentro do próprio app.
- **Serviço em primeiro plano** com notificação, que monitora o app atual usando `UsageStatsManager`.
- Ao detectar um jogo, exibe um **botão flutuante arrastável**.
- Ao tocar no botão, abre/fecha um **menu flutuante**.
- Ao sair do jogo, o botão/menu desaparecem.

## Funções do menu (somente estas)

- **Não Perturbe (DND)**: liga/desliga o modo Não Perturbe.
- **Liberar memória RAM**: mostra a RAM livre **antes e depois** da ação.
- **Mostrar contador (Hz/FPS)**: contador flutuante no canto.
  - **Hz da tela (sem root/Shizuku)**: padrão, confiável.
  - **FPS do jogo via Shizuku**: melhor esforço usando `dumpsys gfxinfo` (requer Shizuku ativo e permissão).
  - **FPS do jogo via Root**: melhor esforço usando `dumpsys gfxinfo` via `su`.
- **Volume de mídia**: slider horizontal.
- **Brilho da tela**: slider horizontal.

## Tela principal

- Botões para conceder permissões e ver o status de cada uma:
  - Sobreposição (botão flutuante)
  - Acesso ao uso (detectar app em primeiro plano)
  - Alterar configurações do sistema (brilho)
  - Acesso ao Não Perturbe
- Seleção manual de jogos
- Botões **Iniciar** e **Parar**
- Interface em português, visual escuro estilo gamer

## Limitações reais (importante)

### 1) "Liberar memória RAM" NÃO encerra outros apps
No **Android 14+**, um app comum (sem root / sem privilégios especiais de sistema) **não consegue forçar o fechamento de outros apps**.

O que o botão faz de verdade:
- limpa o **cache do próprio Game Turbo**;
- executa `trim`/`GC` do **próprio processo**;
- lê a memória disponível do sistema (`ActivityManager.MemoryInfo`) e mostra o valor **antes/depois**.

Ou seja: o resultado é **honesto e limitado**. O ganho real depende do Android e pode ser pequeno ou inexistente.

### 2) FPS real do jogo (Shizuku/Root) = melhor esforço
Um app comum não tem acesso direto ao FPS interno de outro app/jogo.

Nesta versão o app oferece 3 modos (o usuário escolhe ao abrir o app pela primeira vez, e pode trocar no menu):
- **Hz da tela (sem root/Shizuku)**: mede a taxa de atualização da tela via `Choreographer`. É confiável, mas **não é FPS real do jogo**.
- **FPS do jogo via Shizuku (ADB)**: tenta estimar FPS por `dumpsys gfxinfo <pacote>` (frames renderizados por janela de ~1s). Requer Shizuku ativo e permissão concedida. **Melhor esforço** (pode variar por jogo/ROM).
- **FPS do jogo via Root**: mesma técnica via `su -c dumpsys gfxinfo`. **Melhor esforço**.

#### Como usar Shizuku
1. Instale o [Shizuku](https://shizuku.rikka.app/) (Google Play ou GitHub).
2. Ative as **Opções do desenvolvedor** no Android.
3. Ative a **Depuração sem fio** (Wireless debugging).
4. Abra o Shizuku e inicie o serviço pelo modo de depuração sem fio (pareamento).
5. No Game Turbo, escolha o modo **Shizuku** e conceda a permissão quando solicitado.

## Permissões usadas

| Permissão | Motivo |
|---|---|
| `SYSTEM_ALERT_WINDOW` | Mostrar o botão/menu flutuante sobre o jogo |
| `PACKAGE_USAGE_STATS` | Detectar qual app está em primeiro plano |
| `POST_NOTIFICATIONS` | Exibir notificação do serviço em primeiro plano |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` | Manter o monitor ativo |
| `ACCESS_NOTIFICATION_POLICY` | Controlar o Não Perturbe |
| `WRITE_SETTINGS` | Ajustar brilho da tela |
| `KILL_BACKGROUND_PROCESSES` | Permissão auxiliar (não permite matar outros apps no Android 14+) |

## Como funciona a detecção

1. O usuário inicia o serviço na tela principal.
2. O `GameDetectorService` roda em primeiro plano e consulta o `UsageStatsManager` periodicamente.
3. Ele identifica o pacote em primeiro plano (eventos de uso / fallback por usage stats).
4. Se o pacote for um jogo (categoria GAME) ou estiver na lista manual, o overlay é exibido.
5. Se o app em primeiro plano não for jogo (ou for o próprio Game Turbo), o overlay é ocultado.

## Build (compilação)

### Requisitos
- JDK 17+
- Android SDK (Platform 35 + Build Tools)
- Gradle 8.7+ (ou wrapper)

### Comandos

```bash
# Debug
./gradlew :app:assembleDebug

# Release (não assinado, a menos que configure signing)
./gradlew :app:assembleRelease
```

No ambiente de desenvolvimento usado para este projeto, o APK foi compilado com:
- `compileSdk 35`
- `targetSdk 35`
- `minSdk 26`
- Kotlin / Android Gradle Plugin

## Estrutura do projeto

- `app/src/main/java/com/gameturbo/app/MainActivity.kt` — tela principal e permissões
- `app/src/main/java/com/gameturbo/app/GamePickerActivity.kt` — seleção manual de jogos
- `app/src/main/java/com/gameturbo/app/GameDetectorService.kt` — serviço em primeiro plano e detecção
- `app/src/main/java/com/gameturbo/app/OverlayController.kt` — botão/menu flutuante e medidor de Hz
- `app/src/main/java/com/gameturbo/app/RamUtils.kt` — leitura/limpeza honesta de memória
- `app/src/main/java/com/gameturbo/app/PermissionUtils.kt` — checagem de permissões
- `app/src/main/java/com/gameturbo/app/Prefs.kt` — preferências locais

## Aviso

Este app foi feito para uso pessoal/utilitário. Não promete ganhos irreais de desempenho. Em Android moderno, otimizações "milagrosas" são limitadas pelo próprio sistema por segurança e gerenciamento de recursos.
