# Snoop Blocker — Android

> Bloqueio de anúncios e rastreadores por VPN local (DNS), sem root.

## Release 1.0.0

- APK assinado: `dist/SnoopBlocker-1.0.0.apk`
- Tamanho: `1.536.622` bytes (aprox. 1,47 MB)
- SHA-256: `090EA4D439F827DBB6C61A161FA190220228347F36F63A6911A8C29EB66CDF97`
- Pacote: `com.xsnoopx.snoopblocker`
- Versão: `1.0.0` (versionCode `8`)
- Android mínimo: 8.0 (API 26)
- Alvo: Android 15 (API 35)
- Assinatura: release RSA-4096, certificado `CN=Snoop Apps, OU=Snoop Gallery`
- SHA-256 do certificado: `04:5B:B8:C3:67:6A:3D:27:A2:51:85:12:8D:4D:4B:FE:0D:17:49:87:AC:F4:F2:35:ED:34:8E:1B:81:08:88:4B`

Página do app: <https://snoop-apps.pages.dev/#apps>  
Release no GitHub: <https://github.com/xsnoopx/SnoopBlockerAndroid/releases/tag/v1.0.0>

O APK de debug **não** é publicado. A release usa a mesma keystore do Snoop Gallery para permitir atualização por cima das versões futuras.

## Novidades da 1.0.0

### Controle circular de proteção

- O antigo switch foi substituído por um botão circular grande no card **Status da proteção**.
- Desligado: anel roxo, ícone de power e **LIGAR PROTEÇÃO**.
- Ativo: anel verde, ícone de parar e **DESLIGAR PROTEÇÃO**.
- Iniciando/reiniciando: **CANCELAR**; falha: **TENTAR NOVAMENTE**.
- O status, a descrição e o botão ficam centralizados no card.

### Notificação em cápsula (opção D)

- Notificação persistente com layout `RemoteViews` próprio, no tema escuro do app.
- Mostra estado **Protegido**, texto **VPN local ativa**, contador de bloqueios, total de domínios e um botão circular para parar.
- Tocar no card abre o app; o botão de parar desliga a VPN sem abrir a tela.
- Canal `snoop_blocker_vpn`, importância baixa, sem badge e sem som.

### Atualização automática

- O app consulta `https://snoop-apps.pages.dev/updates.json` ao abrir e a cada 12 horas, quando **Atualização automática** está ligada.
- Compara `versionCode`, baixa o APK do site oficial, confere o SHA-256 e só então abre o instalador do Android.
- O Android **sempre** pede confirmação antes de instalar; não existe instalação silenciosa.
- O download vai para `cache/updates` e é servido por um `ContentProvider` próprio, sem AndroidX/FileProvider.
- A permissão `REQUEST_INSTALL_PACKAGES` é usada apenas para abrir o instalador.

### Base da versão

- Lista principal com **206.327 domínios**, embutida no APK.
- VPN local com TUN `10.111.222.2/32` e DNS `10.111.222.1`; somente consultas DNS passam pelo app.
- Foreground service `specialUse`, notificação persistente, `START_STICKY` e `stopWithTask=false`.
- Reativação após boot/desbloqueio quando `auto_start=true`.
- Exceções e bloqueios personalizados por domínio e subdomínios.
- Seleção de apps que passam pela VPN.
- Histórico da sessão (até 100 domínios) e backup em texto das listas.
- Aviso e card de bateria/segundo plano.

## Como instalar

1. Baixe o APK na página do app ou no release do GitHub.
2. Abra o arquivo e permita a instalação de apps desconhecidos para o navegador/gerenciador de arquivos, se o Android pedir.
3. Abra o **Snoop Blocker**.
4. Aceite ou recuse a permissão de notificações (não é obrigatória para o bloqueio).
5. Na primeira abertura, responda ao aviso **Bateria e segundo plano**. **PERMITIR** evita que o Android encerre a VPN; **AGORA NÃO** deixa a liberação para depois.
6. Toque no botão circular **LIGAR PROTEÇÃO** e aceite a solicitação de conexão VPN do Android.
7. Use **MOSTRAR + OPÇÕES** para exceções, bloqueios personalizados, apps na VPN, histórico, bateria, atualizações e backup.

Para instalar por ADB:

```powershell
adb install -r "E:\Projects\SnoopBlockerAndroid\dist\SnoopBlocker-1.0.0.apk"
```

## Atualização automática: contrato do site

O app lê a chave `blocker-android` em `updates.json`:

```json
"blocker-android": {
  "name": "Snoop Blocker",
  "android": {
    "versionCode": 8,
    "versionName": "1.0.0",
    "url": "https://snoop-apps.pages.dev/downloads/SnoopBlocker-1.0.0.apk",
    "file": "SnoopBlocker-1.0.0.apk",
    "size": 1536622,
    "sha256": "090ea4d439f827dbb6c61a161fa190220228347f36f63a6911a8c29eb66cdf97",
    "notes": "..."
  }
}
```

Para publicar uma versão nova, gere o APK com `versionCode` maior, suba o arquivo para `public/downloads/`, atualize `updates.json` e faça o deploy. O app só aceita o download se o SHA-256 bater.

## Build

Requisitos: JDK 17+ e Android SDK 35. Nesta máquina:

```powershell
$env:JAVA_HOME = "E:\tools\jdk-21"
$env:ANDROID_HOME = "E:\tools\android-sdk"
$env:ANDROID_SDK_ROOT = "E:\tools\android-sdk"
cd "E:\Projects\SnoopBlockerAndroid"
.\gradlew.bat :app:assembleRelease --no-daemon
```

Saída: `app\build\outputs\apk\release\app-release.apk`.

Para compilar a release assinada, crie `keystore.properties` na raiz (fora do Git):

```properties
storePassword=...
keyPassword=...
keyAlias=snoopgallery
storeFile=E:/Projects/SnoopBlockerAndroid/keystore/snoop-release.jks
```

O `.gitignore` já bloqueia `keystore.properties`, `keystore/`, `*.jks`, builds, imagens do emulador e artefatos de teste.

## Testes da 1.0.0

Emulador Android 14 (API 34), `emulator-5556`:

- Instalação da release assinada por cima da build anterior: OK.
- `apksigner verify`: APK Signature Scheme v2 válido, um signatário, RSA-4096: OK.
- Tela desligada: controle roxo centralizado, **LIGAR PROTEÇÃO** e rodapé `VERSÃO 1.0.0 • ATUALIZAÇÃO AUTOMÁTICA`: OK.
- Tela ativa: anel verde, ícone quadrado de parar e **DESLIGAR PROTEÇÃO**: OK.
- Permissão de VPN do Android: OK.
- Notificação em cápsula visível na gaveta, com **Protegido**, **VPN local ativa**, contador, domínios e ação de parar: OK.
- Botão de parar da notificação encerrou a VPN e removeu a notificação: OK.
- Card **Atualizações** com switch **Atualização automática**, status da versão e **VERIFICAR AGORA**: OK.
- Verificação ao vivo contra `https://snoop-apps.pages.dev/updates.json` após o deploy: retornou **Você está na versão mais recente (1.0.0)**: OK.

## Limitações

- Bloqueio por **domínio/DNS**, não por elemento visual.
- Não remove anúncios internos do YouTube nem anúncios servidos pelo mesmo domínio do site.
- Apps com DNS próprio (DoH) ou IP fixo podem escapar.
- DNS via TCP ainda não é tratado; consultas UDP são o foco.
- O Private DNS do Android pode interferir; se necessário, deixe em Automático/Desligado.
- A seleção **Apps na VPN** lista apps com tela inicial.
- O histórico é apenas da sessão e fica em memória.
- A reativação após reiniciar depende do boot e das permissões de bateria do fabricante.
- A atualização é automática na verificação/download, mas a instalação sempre depende da confirmação do Android.
- Não substitui a extensão Snoop Blocker do Chrome; são mecanismos diferentes.

## Estrutura

- `app/src/main/java/com/xsnoopx/snoopblocker/` — atividade, serviço VPN, listas, backup, atualização e provider.
- `app/src/main/res/layout/notification_snoop.xml` — notificação em cápsula.
- `app/src/main/res/drawable/` — ícones, fundos e arte da marca.
- `app/src/main/assets/` — lista DNS embutida.
- `dist/` — APK final e capturas de teste (não versionados).
